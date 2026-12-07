package com.saltgranule.smpcore.claims;

import com.saltgranule.smpcore.core.Database;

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

    public enum Role { OWNER, MEMBER, VISITOR }

    public enum Result { CLAIMED, EXTENDED, TAKEN, NO_CHUNKS, MAX_CLAIMS, TOO_CLOSE, NOT_YOURS, SPLITS, UNCLAIMED, REMOVED }

    public record Settings(int freeChunks, int maxClaims, int buffer, Set<Perm> memberDefaults, Set<Perm> visitorDefaults) { }

    public record Pos(String world, int x, int z) {
        Pos offset(int dx, int dz) { return new Pos(world, x + dx, z + dz); }
    }

    public static final class Claim {
        public final int id;
        public final UUID owner;
        public final String name;
        int memberPerms, visitorPerms;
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
    private final Settings settings;
    private final Map<Pos, Claim> byChunk = new HashMap<>();
    private final Map<Integer, Claim> byId = new HashMap<>();
    private int nextId = 1;

    public ClaimStore(Database db, Settings settings) throws SQLException {
        this.db = db;
        this.settings = settings;
        db.runNow(conn -> {
            try (var st = conn.createStatement()) {
                st.execute("CREATE TABLE IF NOT EXISTS claims (id INTEGER PRIMARY KEY, owner TEXT NOT NULL, name TEXT NOT NULL,"
                        + " member_perms INTEGER NOT NULL, visitor_perms INTEGER NOT NULL)");
                st.execute("CREATE TABLE IF NOT EXISTS claim_chunks (world TEXT NOT NULL, x INTEGER NOT NULL, z INTEGER NOT NULL,"
                        + " claim INTEGER NOT NULL REFERENCES claims(id) ON DELETE CASCADE, PRIMARY KEY (world, x, z))");
                st.execute("CREATE TABLE IF NOT EXISTS claim_members (claim INTEGER NOT NULL REFERENCES claims(id) ON DELETE CASCADE,"
                        + " player TEXT NOT NULL, PRIMARY KEY (claim, player))");
                try (var rs = st.executeQuery("SELECT id, owner, name, member_perms, visitor_perms FROM claims")) {
                    while (rs.next()) {
                        var c = new Claim(rs.getInt(1), UUID.fromString(rs.getString(2)), rs.getString(3), rs.getInt(4), rs.getInt(5));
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
        return settings.freeChunks() - claims(owner).stream().mapToInt(c -> c.chunks.size()).sum();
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
        int mask = switch (role(c, player)) {
            case OWNER -> -1;
            case MEMBER -> c.memberPerms;
            case VISITOR -> c.visitorPerms;
        };
        return (mask & 1 << perm.ordinal()) != 0;
    }

    /** Claims a chunk: added to a touching claim of the owner's, or starts a new claim. */
    public synchronized Result claim(UUID owner, Pos pos) {
        if (byChunk.containsKey(pos)) return Result.TAKEN;
        if (chunksLeft(owner) <= 0) return Result.NO_CHUNKS;
        for (int dx = -settings.buffer(); dx <= settings.buffer(); dx++) {
            for (int dz = -settings.buffer(); dz <= settings.buffer(); dz++) {
                Claim near = byChunk.get(pos.offset(dx, dz));
                if (near != null && role(near, owner) == Role.VISITOR) return Result.TOO_CLOSE;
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
            if (mine.size() >= settings.maxClaims()) return Result.MAX_CLAIMS;
            int number = 1;
            while (true) {
                String n = "Claim " + number;
                if (mine.stream().noneMatch(c -> c.name.equals(n))) break;
                number++;
            }
            target = new Claim(nextId++, owner, "Claim " + number, mask(settings.memberDefaults()), mask(settings.visitorDefaults()));
            byId.put(target.id, target);
            Claim created = target;
            db.write(conn -> {
                try (var ps = conn.prepareStatement("INSERT INTO claims VALUES (?, ?, ?, ?, ?)")) {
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
