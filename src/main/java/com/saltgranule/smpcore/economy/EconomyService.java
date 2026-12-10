package com.saltgranule.smpcore.economy;

import com.saltgranule.smpcore.core.Database;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The only place balances change. Balances live in memory (fast, main-thread safe);
 * every change is queued to the database together with an audit-log row.
 * All amounts are cents. Methods are synchronized because Vault callers may be on other threads.
 */
public final class EconomyService {

    public record Account(UUID id, String name, long balance) { }

    /** One audit log row; from or to is null for money made or destroyed (sales, shop buys, admin changes). */
    public record Entry(long time, String type, UUID from, UUID to, long amount, String note) { }

    /** One audit-log row, with player names filled in (null when there's no player on that side). */
    public record Transaction(long time, String type, String from, String to, long amount, String note) { }

    // shortcut: every account is kept in memory; fine for thousands of players, move to paged DB queries past ~100k.
    private final Map<UUID, Account> accounts = new HashMap<>();
    private final Map<String, UUID> idsByName = new HashMap<>();
    private final Database db;
    private final long startingBalance;
    private volatile Consumer<Transaction> listener = t -> { };

    public EconomyService(Database db, long startingBalance) throws SQLException {
        this.db = db;
        this.startingBalance = startingBalance;
        db.runNow(conn -> {
            try (var st = conn.createStatement()) {
                st.execute("""
                    CREATE TABLE IF NOT EXISTS accounts (
                        uuid    TEXT PRIMARY KEY,
                        name    TEXT NOT NULL,
                        balance INTEGER NOT NULL)""");
                st.execute("""
                    CREATE TABLE IF NOT EXISTS transactions (
                        id        INTEGER PRIMARY KEY AUTOINCREMENT,
                        time      INTEGER NOT NULL,
                        type      TEXT NOT NULL,
                        from_uuid TEXT,
                        to_uuid   TEXT,
                        amount    INTEGER NOT NULL,
                        note      TEXT)""");
                try (var rs = st.executeQuery("SELECT uuid, name, balance FROM accounts")) {
                    while (rs.next()) cache(new Account(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getLong(3)));
                }
            }
        });
    }

    /** Also hands every audit row to {@code listener}, on whichever thread made the change. */
    public void listen(Consumer<Transaction> listener) {
        this.listener = listener;
    }

    /** Called on join: creates the account with the starting balance, or updates the stored name. */
    public synchronized void join(UUID id, String name) {
        Account existing = accounts.get(id);
        if (existing == null) {
            Account created = new Account(id, name, startingBalance);
            cache(created);
            persist("create", null, id, startingBalance, "starting balance", created);
        } else if (!existing.name().equals(name)) {
            idsByName.remove(existing.name().toLowerCase(Locale.ROOT));
            Account renamed = new Account(id, name, existing.balance());
            cache(renamed);
            persist(null, null, null, 0, null, renamed);
        }
    }

    public synchronized Optional<Account> account(UUID id) {
        return Optional.ofNullable(accounts.get(id));
    }

    public synchronized Optional<Account> find(String name) {
        return Optional.ofNullable(idsByName.get(name.toLowerCase(Locale.ROOT))).map(accounts::get);
    }

    public synchronized long balance(UUID id) {
        Account a = accounts.get(id);
        return a == null ? 0 : a.balance();
    }

    public synchronized boolean deposit(UUID id, long amount, String reason) {
        Account a = accounts.get(id);
        if (a == null || amount <= 0) return false;
        Account updated;
        try {
            updated = withBalance(a, Math.addExact(a.balance(), amount));
        } catch (ArithmeticException overflow) {
            return false;
        }
        persist("deposit", null, id, amount, reason, updated);
        return true;
    }

    public synchronized boolean withdraw(UUID id, long amount, String reason) {
        Account a = accounts.get(id);
        if (a == null || amount <= 0 || a.balance() < amount) return false;
        persist("withdraw", id, null, amount, reason, withBalance(a, a.balance() - amount));
        return true;
    }

    /** Moves money between two accounts in one step: both change, or neither does. */
    public synchronized boolean transfer(UUID from, UUID to, long amount, String reason) {
        Account sender = accounts.get(from);
        Account receiver = accounts.get(to);
        if (sender == null || receiver == null || from.equals(to) || amount <= 0 || sender.balance() < amount) return false;
        long newReceiverBalance;
        try {
            newReceiverBalance = Math.addExact(receiver.balance(), amount);
        } catch (ArithmeticException overflow) {
            return false;
        }
        persist("transfer", from, to, amount, reason,
                withBalance(sender, sender.balance() - amount), withBalance(receiver, newReceiverBalance));
        return true;
    }

    /**
     * The sender pays {@code amount}; the receiver gets {@code amount - tax} and the tax leaves the economy.
     * One step: everything changes, or nothing does. Logged as a transfer and a withdraw ("... tax").
     */
    public synchronized boolean transfer(UUID from, UUID to, long amount, long tax, String reason) {
        if (tax == 0) return transfer(from, to, amount, reason);
        Account sender = accounts.get(from);
        Account receiver = accounts.get(to);
        if (sender == null || receiver == null || from.equals(to) || tax < 0 || tax >= amount || sender.balance() < amount) return false;
        long newReceiverBalance;
        try {
            newReceiverBalance = Math.addExact(receiver.balance(), amount - tax);
        } catch (ArithmeticException overflow) {
            return false;
        }
        persist(List.of(new Row("transfer", from, to, amount - tax, reason), new Row("withdraw", from, null, tax, reason + " tax")),
                withBalance(sender, sender.balance() - amount), withBalance(receiver, newReceiverBalance));
        return true;
    }

    public synchronized boolean set(UUID id, long amount, String reason) {
        Account a = accounts.get(id);
        if (a == null || amount < 0) return false;
        persist("set", null, id, amount, reason, withBalance(a, amount));
        return true;
    }

    /** Sums the audit log since {@code since} on the DB thread (after queued writes), then hands the result to {@code done} there. */
    public void stats(long since, Consumer<EconomyStats> done) {
        db.write(conn -> {
            var stats = new EconomyStats();
            try (var ps = conn.prepareStatement("SELECT type, amount, note FROM transactions WHERE time >= ?")) {
                ps.setLong(1, since);
                try (var rs = ps.executeQuery()) {
                    while (rs.next()) stats.add(rs.getString(1), rs.getLong(2), rs.getString(3));
                }
            }
            done.accept(stats);
        });
    }

    /** A player's latest {@code limit} audit rows, newest first, read on the DB thread and handed to {@code done} there. */
    public void history(UUID player, int limit, Consumer<List<Entry>> done) {
        db.write(conn -> {
            var rows = new java.util.ArrayList<Entry>();
            try (var ps = conn.prepareStatement("SELECT time, type, from_uuid, to_uuid, amount, note FROM transactions"
                    + " WHERE from_uuid = ? OR to_uuid = ? ORDER BY id DESC LIMIT ?")) {
                ps.setString(1, player.toString());
                ps.setString(2, player.toString());
                ps.setInt(3, limit);
                try (var rs = ps.executeQuery()) {
                    while (rs.next()) rows.add(new Entry(rs.getLong(1), rs.getString(2), uuid(rs.getString(3)), uuid(rs.getString(4)), rs.getLong(5), rs.getString(6)));
                }
            }
            done.accept(rows);
        });
    }

    private static UUID uuid(String s) {
        return s == null ? null : UUID.fromString(s);
    }

    /** Total of every balance. */
    public synchronized long circulating() {
        return accounts.values().stream().mapToLong(Account::balance).sum();
    }

    /** Richest first. */
    public synchronized List<Account> top() {
        return accounts.values().stream()
                .sorted(Comparator.comparingLong(Account::balance).reversed())
                .toList();
    }

    private Account withBalance(Account a, long balance) {
        Account updated = new Account(a.id(), a.name(), balance);
        cache(updated);
        return updated;
    }

    private void cache(Account a) {
        accounts.put(a.id(), a);
        idsByName.put(a.name().toLowerCase(Locale.ROOT), a.id());
    }

    private record Row(String type, UUID from, UUID to, long amount, String note) { }

    /** Saves the changed accounts and (if type != null) an audit row, in one DB transaction. */
    private void persist(String type, UUID from, UUID to, long amount, String note, Account... changed) {
        persist(type == null ? List.of() : List.of(new Row(type, from, to, amount, note)), changed);
    }

    /** Saves the changed accounts and every audit row, in one DB transaction. */
    private void persist(List<Row> rows, Account... changed) {
        long time = System.currentTimeMillis();
        db.write(conn -> {
            for (Account a : changed) upsert(conn, a);
            try (var ps = conn.prepareStatement(
                    "INSERT INTO transactions (time, type, from_uuid, to_uuid, amount, note) VALUES (?, ?, ?, ?, ?, ?)")) {
                for (Row r : rows) {
                    ps.setLong(1, time);
                    ps.setString(2, r.type());
                    ps.setString(3, r.from() == null ? null : r.from().toString());
                    ps.setString(4, r.to() == null ? null : r.to().toString());
                    ps.setLong(5, r.amount());
                    ps.setString(6, r.note());
                    ps.executeUpdate();
                }
            }
        });
        for (Row r : rows) listener.accept(new Transaction(time, r.type(), name(r.from()), name(r.to()), r.amount(), r.note()));
    }

    /** The name a player last joined with, or null if there's no such account. */
    public synchronized String name(UUID id) {
        Account a = id == null ? null : accounts.get(id);
        return a == null ? null : a.name();
    }

    private static void upsert(Connection conn, Account a) throws SQLException {
        try (var ps = conn.prepareStatement("""
                INSERT INTO accounts (uuid, name, balance) VALUES (?, ?, ?)
                ON CONFLICT(uuid) DO UPDATE SET name = excluded.name, balance = excluded.balance""")) {
            ps.setString(1, a.id().toString());
            ps.setString(2, a.name());
            ps.setLong(3, a.balance());
            ps.executeUpdate();
        }
    }
}
