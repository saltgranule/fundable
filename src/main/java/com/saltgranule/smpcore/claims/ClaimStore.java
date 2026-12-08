package com.saltgranule.smpcore.claims;

import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.economy.EconomyService;

import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Land claims made of whole chunks. A player owns up to {@code maxClaims} connected claims that all draw from one
 * chunk balance. Everything lives in memory (protection checks run on every block event) and is written through
 * to the database. No Bukkit here, so it's testable.
 */
public final class ClaimStore {

    /** Stored as bits in each claim's role masks, so only ever append new values. */
    public enum Perm { BREAK, PLACE, CONTAINERS, DOORS, REDSTONE, STATIONS, ANIMALS, SPAWNER_MOBS, HOMES }

    /** Claim-wide toggles, all off in a new claim. Stored as bits, so only ever append. */
    public enum Flag { PVP, EXPLOSIONS, FIRE, MOB_GRIEFING }

    public enum Role { OWNER, MEMBER, VISITOR }

    /** Owner of server claims (spawn): no chunk balance, claim limit or buffer, and named "Spawn". */
    public static final UUID SERVER = new UUID(0, 0);

    public enum Result { CLAIMED, EXTENDED, TAKEN, NO_CHUNKS, MAX_CLAIMS, TOO_CLOSE, NOT_YOURS, SPLITS, UNCLAIMED, REMOVED, BOUGHT, NO_MONEY }

    /** An extra chunk costs {@code chunkPrice × priceGrowth^(chunks bought so far)} cents. */
    public record Settings(int freeChunks, int maxClaims, int buffer, long chunkPrice, double priceGrowth,
                           Set<Perm> memberDefaults, Set<Perm> visitorDefaults) { }

    public record Pos(String world, int x, int z) {
        Pos offset(int dx, int dz) { return new Pos(world, x + dx, z + dz); }
    }

    public static final class Claim {
        public final int id;
        public final UUID owner;
        public String name; // set only through rename()
        public int color = -1; // RGB from a dye, -1 for none; set only through setColor()
        int memberPerms, visitorPerms, flags;
        final Set<UUID> members = new HashSet<>();
        final Set<Pos> chunks = new HashSet<>();

        Claim(int id, UUID owner, String name, int memberPerms, int visitorPerms) {
            this.id = id;
            this.owner = owner;
            this.name = name;
            this.memberPerms = memberPerms;
            this.visitorPerms = visitorPerms;
        }
    }

    private final Database db;
    private final EconomyService economy;
    private final Settings settings;
    private final Map<UUID, Integer> bought = new HashMap<>();
    private final Map<Pos, Claim> byChunk = new HashMap<>();
    private final Map<Integer, Claim> byId = new HashMap<>();
    private int nextId = 1;

    public ClaimStore(Database db, EconomyService economy, Settings settings) throws SQLException {
        this.db = db;
        this.economy = economy;
        this.settings = settings;
        db.runNow(conn -> {
            try (var st = conn.createStatement()) {
                st.execute("CREATE TABLE IF NOT EXISTS claims (id INTEGER PRIMARY KEY, owner TEXT NOT NULL, name TEXT NOT NULL,"
                        + " member_perms INTEGER NOT NULL, visitor_perms INTEGER NOT NULL)");
                st.execute("CREATE TABLE IF NOT EXISTS claim_chunks (world TEXT NOT NULL, x INTEGER NOT NULL, z INTEGER NOT NULL,"
                        + " claim INTEGER NOT NULL REFERENCES claims(id) ON DELETE CASCADE, PRIMARY KEY (world, x, z))");
                st.execute("CREATE TABLE IF NOT EXISTS claim_members (claim INTEGER NOT NULL REFERENCES claims(id) ON DELETE CASCADE,"
                        + " player TEXT NOT NULL, PRIMARY KEY (claim, player))");
                st.execute("CREATE TABLE IF NOT EXISTS claim_balance (owner TEXT PRIMARY KEY, bought INTEGER NOT NULL)");
                var columns = new HashSet<String>();
                try (var rs = st.executeQuery("PRAGMA table_info(claims)")) {
                    while (rs.next()) columns.add(rs.getString("name"));
                }
                if (!columns.contains("flags")) st.execute("ALTER TABLE claims ADD COLUMN flags INTEGER NOT NULL DEFAULT 0");
                if (!columns.contains("color")) st.execute("ALTER TABLE claims ADD COLUMN color INTEGER NOT NULL DEFAULT -1");
                try (var rs = st.executeQuery("SELECT owner, bought FROM claim_balance")) {
                    while (rs.next()) bought.put(UUID.fromString(rs.getString(1)), rs.getInt(2));
                }
                try (var rs = st.executeQuery("SELECT id, owner, name, member_perms, visitor_perms, flags, color FROM claims")) {
                    while (rs.next()) {
                        var c = new Claim(rs.getInt(1), UUID.fromString(rs.getString(2)), rs.getString(3), rs.getInt(4), rs.getInt(5));
                        c.flags = rs.getInt(6);
                        c.color = rs.getInt(7);
                        byId.put(c.id, c);
                        nextId = Math.max(nextId, c.id + 1);
                    }
                }
                try (var rs = st.executeQuery("SELECT world, x, z, claim FROM claim_chunks")) {
                    while (rs.next()) {
                        Claim c = byId.get(rs.getInt(4));
                        Pos p = new Pos(rs.getString(1), rs.getInt(2), rs.getInt(3));
                        c.chunks.add(p);
                        byChunk.put(p, c);
                    }
                }
                try (var rs = st.executeQuery("SELECT claim, player FROM claim_members")) {
                    while (rs.next()) byId.get(rs.getInt(1)).members.add(UUID.fromString(rs.getString(2)));
                }
            }
        });
    }

    public synchronized Claim at(Pos pos) {
        return byChunk.get(pos);
    }

    public synchronized List<Claim> claims(UUID owner) {
        return byId.values().stream().filter(c -> c.owner.equals(owner)).sorted((a, b) -> a.id - b.id).toList();
    }

    public synchronized int chunksLeft(UUID owner) {
        return settings.freeChunks() + bought.getOrDefault(owner, 0) - claims(owner).stream().mapToInt(c -> c.chunks.size()).sum();
    }

    /** Price of the owner's next extra chunk, in cents. */
    public synchronized long price(UUID owner) {
        return Math.round(settings.chunkPrice() * Math.pow(settings.priceGrowth(), bought.getOrDefault(owner, 0)));
    }

    /** Buys one extra chunk for the balance: the money is taken first, or nothing changes. */
    public synchronized Result buy(UUID owner) {
        long price = price(owner);
        if (!economy.withdraw(owner, price, "claim chunk")) return Result.NO_MONEY;
        int now = bought.merge(owner, 1, Integer::sum);
        db.write(conn -> {
            try (var ps = conn.prepareStatement("INSERT OR REPLACE INTO claim_balance VALUES (?, ?)")) {
                ps.setString(1, owner.toString());
                ps.setInt(2, now);
                ps.executeUpdate();
            }
        });
        return Result.BOUGHT;
    }

    /** False once the claim has been removed, so a menu left open can't edit it. */
    public synchronized boolean exists(Claim claim) {
        return byId.get(claim.id) == claim;
    }

    public synchronized Set<Pos> chunks(Claim claim) {
        return Set.copyOf(claim.chunks);
    }

    public synchronized boolean has(Claim claim, Role role, Perm perm) {
        return role == Role.OWNER || ((role == Role.MEMBER ? claim.memberPerms : claim.visitorPerms) & 1 << perm.ordinal()) != 0;
    }

    public synchronized void rename(Claim claim, String name) {
        claim.name = name;
        db.write(conn -> {
            try (var ps = conn.prepareStatement("UPDATE claims SET name = ? WHERE id = ?")) {
                ps.setString(1, name);
                ps.setInt(2, claim.id);
                ps.executeUpdate();
            }
        });
    }

    public synchronized void setColor(Claim claim, int color) {
        claim.color = color;
        db.write(conn -> {
            try (var ps = conn.prepareStatement("UPDATE claims SET color = ? WHERE id = ?")) {
                ps.setInt(1, color);
                ps.setInt(2, claim.id);
                ps.executeUpdate();
            }
        });
    }

    public synchronized void togglePerm(Claim claim, Role role, Perm perm) {
        if (role == Role.MEMBER) claim.memberPerms ^= 1 << perm.ordinal();
        else if (role == Role.VISITOR) claim.visitorPerms ^= 1 << perm.ordinal();
        saveSettings(claim);
    }

    /** Whether the flag is on for this chunk. The wild allows everything. */
    public synchronized boolean flag(Pos pos, Flag flag) {
        Claim c = byChunk.get(pos);
        return c == null || has(c, flag);
    }

    public synchronized boolean has(Claim claim, Flag flag) {
        return (claim.flags & 1 << flag.ordinal()) != 0;
    }

    public synchronized void toggleFlag(Claim claim, Flag flag) {
        claim.flags ^= 1 << flag.ordinal();
        saveSettings(claim);
    }

    private void saveSettings(Claim claim) {
        int member = claim.memberPerms, visitor = claim.visitorPerms, flags = claim.flags;
        db.write(conn -> {
            try (var ps = conn.prepareStatement("UPDATE claims SET member_perms = ?, visitor_perms = ?, flags = ? WHERE id = ?")) {
                ps.setInt(1, member);
                ps.setInt(2, visitor);
                ps.setInt(3, flags);
                ps.setInt(4, claim.id);
                ps.executeUpdate();
            }
        });
    }

    public synchronized int size(Claim claim) {
        return claim.chunks.size();
    }

    public synchronized Set<UUID> members(Claim claim) {
        return Set.copyOf(claim.members);
    }

    public synchronized Role role(Claim claim, UUID player) {
        if (claim.owner.equals(player)) return Role.OWNER;
        return claim.members.contains(player) ? Role.MEMBER : Role.VISITOR;
    }

    /** Whether {@code player} may do {@code perm} in this chunk. The wild allows everything. */
    public synchronized boolean allowed(UUID player, Pos pos, Perm perm) {
        Claim c = byChunk.get(pos);
        if (c == null) return true;
        return has(c, role(c, player), perm);
    }

    /** Claims a chunk: added to a touching claim of the owner's, or starts a new claim. */
    public synchronized Result claim(UUID owner, Pos pos) {
        if (byChunk.containsKey(pos)) return Result.TAKEN;
        boolean server = owner.equals(SERVER);
        if (!server && chunksLeft(owner) <= 0) return Result.NO_CHUNKS;
        for (int dx = -settings.buffer(); dx <= settings.buffer(); dx++) {
            for (int dz = -settings.buffer(); dz <= settings.buffer(); dz++) {
                Claim near = byChunk.get(pos.offset(dx, dz));
                if (!server && near != null && role(near, owner) == Role.VISITOR) return Result.TOO_CLOSE;
            }
        }
        Claim target = null;
        for (Pos n : List.of(pos.offset(1, 0), pos.offset(-1, 0), pos.offset(0, 1), pos.offset(0, -1))) {
            Claim c = byChunk.get(n);
            if (c != null && c.owner.equals(owner)) {
                target = c;
                break;
            }
        }
        Result result = Result.EXTENDED;
        if (target == null) {
            List<Claim> mine = claims(owner);
            if (!server && mine.size() >= settings.maxClaims()) return Result.MAX_CLAIMS;
            int number = 1;
            while (true) {
                String n = "Claim " + number;
                if (mine.stream().noneMatch(c -> c.name.equals(n))) break;
                number++;
            }
            target = new Claim(nextId++, owner, server ? "Spawn" : "Claim " + number, mask(settings.memberDefaults()), mask(settings.visitorDefaults()));
            byId.put(target.id, target);
            Claim created = target;
            db.write(conn -> {
                try (var ps = conn.prepareStatement("INSERT INTO claims (id, owner, name, member_perms, visitor_perms) VALUES (?, ?, ?, ?, ?)")) {
                    ps.setInt(1, created.id);
                    ps.setString(2, owner.toString());
                    ps.setString(3, created.name);
                    ps.setInt(4, created.memberPerms);
                    ps.setInt(5, created.visitorPerms);
                    ps.executeUpdate();
                }
            });
            result = Result.CLAIMED;
        }
        target.chunks.add(pos);
        byChunk.put(pos, target);
        int id = target.id;
        db.write(conn -> {
            try (var ps = conn.prepareStatement("INSERT INTO claim_chunks VALUES (?, ?, ?, ?)")) {
                ps.setString(1, pos.world());
                ps.setInt(2, pos.x());
                ps.setInt(3, pos.z());
                ps.setInt(4, id);
                ps.executeUpdate();
            }
        });
        return result;
    }

    /** Gives a chunk back to the owner's balance. The last chunk removes the whole claim. */
    public synchronized Result unclaim(UUID owner, Pos pos) {
        Claim c = byChunk.get(pos);
        if (c == null || !c.owner.equals(owner)) return Result.NOT_YOURS;
        if (c.chunks.size() > 1 && !connectedWithout(c, pos)) return Result.SPLITS;
        return remove(c, pos);
    }

    /** Admin removal of one chunk, even if it splits the claim. Returns null if the chunk was wild. */
    public synchronized Result forceUnclaim(Pos pos) {
        Claim c = byChunk.get(pos);
        return c == null ? null : remove(c, pos);
    }

    /** Removes a whole claim; its chunks go back to the owner's balance. */
    public synchronized void delete(Claim claim) {
        for (Pos p : Set.copyOf(claim.chunks)) remove(claim, p);
    }

    /** Removes every claim the owner has (expiry). Returns how many. */
    public synchronized int deleteAll(UUID owner) {
        List<Claim> mine = claims(owner);
        mine.forEach(this::delete);
        return mine.size();
    }

    /** Owners of at least one claim, apart from the server. */
    public synchronized Set<UUID> owners() {
        var set = new HashSet<UUID>();
        for (Claim c : byId.values()) if (!c.owner.equals(SERVER)) set.add(c.owner);
        return set;
    }

    private Result remove(Claim c, Pos pos) {
        c.chunks.remove(pos);
        byChunk.remove(pos);
        boolean last = c.chunks.isEmpty();
        if (last) byId.remove(c.id);
        db.write(conn -> {
            try (var ps = conn.prepareStatement(last ? "DELETE FROM claims WHERE id = ?" : "DELETE FROM claim_chunks WHERE world = ? AND x = ? AND z = ?")) {
                if (last) {
                    ps.setInt(1, c.id);
                } else {
                    ps.setString(1, pos.world());
                    ps.setInt(2, pos.x());
                    ps.setInt(3, pos.z());
                }
                ps.executeUpdate();
            }
        });
        return last ? Result.REMOVED : Result.UNCLAIMED;
    }

    /** Adds or removes a member. Returns false if nothing changed. */
    public synchronized boolean setMember(Claim claim, UUID player, boolean member) {
        if (claim.owner.equals(player) || !byId.containsKey(claim.id)) return false;
        if (member ? !claim.members.add(player) : !claim.members.remove(player)) return false;
        db.write(conn -> {
            try (var ps = conn.prepareStatement(member ? "INSERT INTO claim_members VALUES (?, ?)" : "DELETE FROM claim_members WHERE claim = ? AND player = ?")) {
                ps.setInt(1, claim.id);
                ps.setString(2, player.toString());
                ps.executeUpdate();
            }
        });
        return true;
    }

    /** Whether the claim stays one connected area once {@code removed} is gone. */
    private static boolean connectedWithout(Claim c, Pos removed) {
        Set<Pos> left = new HashSet<>(c.chunks);
        left.remove(removed);
        var queue = new ArrayDeque<Pos>();
        Pos start = left.iterator().next();
        queue.add(start);
        Set<Pos> seen = new HashSet<>(Set.of(start));
        while (!queue.isEmpty()) {
            Pos p = queue.poll();
            for (Pos n : List.of(p.offset(1, 0), p.offset(-1, 0), p.offset(0, 1), p.offset(0, -1))) {
                if (left.contains(n) && seen.add(n)) queue.add(n);
            }
        }
        return seen.size() == left.size();
    }

    static int mask(Set<Perm> perms) {
        int m = 0;
        for (Perm p : perms) m |= 1 << p.ordinal();
        return m;
    }
}
