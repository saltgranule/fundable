package com.saltgranule.smpcore.coinflip;

import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.economy.EconomyService;
import com.saltgranule.smpcore.economy.Money;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.random.RandomGenerator;

/**
 * Coinflips (no Bukkit, so it's testable). A bet's money is taken when the flip is created and held until
 * someone matches it (winner paid at once), it's cancelled, or it expires (both refunded).
 * Flips still open after a crash are refunded on the next startup. Call from the main thread only.
 */
public final class CoinflipTable {

    public record Flip(long id, UUID creator, String creatorName, long amount, long created) { }

    public record Result(Flip flip, UUID joiner, String joinerName, UUID winner, long payout) {
        public boolean creatorWon() { return winner.equals(flip.creator()); }
    }

    public record Stats(int wins, int losses, long wagered, long net) {
        static final Stats NONE = new Stats(0, 0, 0, 0);
    }

    public record Settings(long minBet, long maxBet, double taxRate, long expireMs, int maxOpen) { }

    public static final class CoinflipException extends RuntimeException {
        public CoinflipException(String message) { super(message); }
    }

    private final Map<Long, Flip> open = new LinkedHashMap<>();
    private final Map<UUID, Stats> stats = new HashMap<>();
    private final Database db;
    private final EconomyService economy;
    private final Settings settings;
    private final RandomGenerator random;
    private long nextId;

    public CoinflipTable(Database db, EconomyService economy, Settings settings, RandomGenerator random) throws SQLException {
        this.db = db;
        this.economy = economy;
        this.settings = settings;
        this.random = random;
        List<Flip> leftover = new ArrayList<>();
        db.runNow(conn -> {
            try (var st = conn.createStatement()) {
                st.execute("""
                    CREATE TABLE IF NOT EXISTS coinflips (
                        id           INTEGER PRIMARY KEY,
                        creator      TEXT NOT NULL,
                        creator_name TEXT NOT NULL,
                        amount       INTEGER NOT NULL,
                        created      INTEGER NOT NULL,
                        status       TEXT NOT NULL,
                        joiner       TEXT,
                        winner       TEXT)""");
                st.execute("""
                    CREATE TABLE IF NOT EXISTS coinflip_stats (
                        player  TEXT PRIMARY KEY,
                        wins    INTEGER NOT NULL,
                        losses  INTEGER NOT NULL,
                        wagered INTEGER NOT NULL,
                        net     INTEGER NOT NULL)""");
                try (var rs = st.executeQuery("SELECT COALESCE(MAX(id), 0) FROM coinflips")) {
                    nextId = rs.getLong(1) + 1;
                }
                try (var rs = st.executeQuery("SELECT id, creator, creator_name, amount, created FROM coinflips WHERE status = 'OPEN'")) {
                    while (rs.next()) leftover.add(new Flip(rs.getLong(1), UUID.fromString(rs.getString(2)), rs.getString(3), rs.getLong(4), rs.getLong(5)));
                }
                try (var rs = st.executeQuery("SELECT player, wins, losses, wagered, net FROM coinflip_stats")) {
                    while (rs.next()) stats.put(UUID.fromString(rs.getString(1)), new Stats(rs.getInt(2), rs.getInt(3), rs.getLong(4), rs.getLong(5)));
                }
            }
        });
        for (Flip f : leftover) refund(f, "REFUNDED", "coinflip refund #" + f.id() + " (restart)");
    }

    public Flip create(UUID creator, String name, long amount, long now) {
        if (amount < settings.minBet()) throw new CoinflipException("The minimum bet is " + Money.format(settings.minBet()) + ".");
        if (amount > settings.maxBet()) throw new CoinflipException("The maximum bet is " + Money.format(settings.maxBet()) + ".");
        long mine = open.values().stream().filter(f -> f.creator().equals(creator)).count();
        if (mine >= settings.maxOpen()) throw new CoinflipException("You already have " + mine + " open coinflips.");
        if (!economy.withdraw(creator, amount, "coinflip bet #" + nextId)) throw new CoinflipException("You don't have " + Money.format(amount) + ".");
        Flip flip = new Flip(nextId++, creator, name, amount, now);
        open.put(flip.id(), flip);
        db.write(conn -> {
            try (var ps = conn.prepareStatement("INSERT INTO coinflips (id, creator, creator_name, amount, created, status) VALUES (?, ?, ?, ?, ?, 'OPEN')")) {
                ps.setLong(1, flip.id());
                ps.setString(2, creator.toString());
                ps.setString(3, name);
                ps.setLong(4, amount);
                ps.setLong(5, now);
                ps.executeUpdate();
            }
        });
        return flip;
    }

    /** Matches a flip: the joiner pays the same amount, a winner is picked, and they get both bets minus tax. */
    public Result join(UUID joiner, String joinerName, long id) {
        Flip flip = open.get(id);
        if (flip == null) throw new CoinflipException("That coinflip is gone.");
        if (flip.creator().equals(joiner)) throw new CoinflipException("You can't join your own coinflip.");
        if (!economy.withdraw(joiner, flip.amount(), "coinflip join #" + id)) throw new CoinflipException("You don't have " + Money.format(flip.amount()) + ".");
        UUID winner = random.nextBoolean() ? flip.creator() : joiner;
        long pot = flip.amount() * 2;
        long payout = pot - (long) Math.floor(pot * settings.taxRate());
        if (!economy.deposit(winner, payout, "coinflip won #" + id)) {
            economy.deposit(joiner, flip.amount(), "coinflip refund #" + id); // winner's balance would overflow; undo
            throw new CoinflipException("The coinflip could not be completed.");
        }
        open.remove(id);
        UUID loser = winner.equals(joiner) ? flip.creator() : joiner;
        record(winner, true, flip.amount(), payout - flip.amount());
        record(loser, false, flip.amount(), -flip.amount());
        db.write(conn -> {
            try (var ps = conn.prepareStatement("UPDATE coinflips SET status = 'DONE', joiner = ?, winner = ? WHERE id = ?")) {
                ps.setString(1, joiner.toString());
                ps.setString(2, winner.toString());
                ps.setLong(3, id);
                ps.executeUpdate();
            }
        });
        return new Result(flip, joiner, joinerName, winner, payout);
    }

    public Flip cancel(UUID creator, long id) {
        Flip flip = open.get(id);
        if (flip == null || !flip.creator().equals(creator)) throw new CoinflipException("That isn't your open coinflip.");
        refund(flip, "CANCELLED", "coinflip cancelled #" + id);
        return flip;
    }

    /** Refunds flips nobody joined in time. */
    public List<Flip> expire(long now) {
        List<Flip> expired = open.values().stream().filter(f -> now - f.created() >= settings.expireMs()).toList();
        for (Flip f : expired) refund(f, "REFUNDED", "coinflip expired #" + f.id());
        return expired;
    }

    /** Refunds every open flip (server shutdown). */
    public void refundAll() {
        for (Flip f : List.copyOf(open.values())) refund(f, "REFUNDED", "coinflip refund #" + f.id() + " (shutdown)");
    }

    /** Open flips, biggest first. */
    public List<Flip> open() {
        return open.values().stream().sorted((x, y) -> Long.compare(y.amount(), x.amount())).toList();
    }

    public Stats stats(UUID player) {
        return stats.getOrDefault(player, Stats.NONE);
    }

    private void refund(Flip flip, String status, String reason) {
        open.remove(flip.id());
        economy.deposit(flip.creator(), flip.amount(), reason);
        db.write(conn -> {
            try (var ps = conn.prepareStatement("UPDATE coinflips SET status = ? WHERE id = ?")) {
                ps.setString(1, status);
                ps.setLong(2, flip.id());
                ps.executeUpdate();
            }
        });
    }

    private void record(UUID player, boolean won, long wagered, long net) {
        Stats s = stats(player);
        Stats updated = new Stats(s.wins() + (won ? 1 : 0), s.losses() + (won ? 0 : 1), s.wagered() + wagered, s.net() + net);
        stats.put(player, updated);
        db.write(conn -> {
            try (var ps = conn.prepareStatement("""
                    INSERT INTO coinflip_stats (player, wins, losses, wagered, net) VALUES (?, ?, ?, ?, ?)
                    ON CONFLICT(player) DO UPDATE SET wins = excluded.wins, losses = excluded.losses,
                        wagered = excluded.wagered, net = excluded.net""")) {
                ps.setString(1, player.toString());
                ps.setInt(2, updated.wins());
                ps.setInt(3, updated.losses());
                ps.setLong(4, updated.wagered());
                ps.setLong(5, updated.net());
                ps.executeUpdate();
            }
        });
    }
}
