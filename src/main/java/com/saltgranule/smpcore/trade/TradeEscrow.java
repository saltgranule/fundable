package com.saltgranule.smpcore.trade;

import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.economy.EconomyService;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Database side of /trade (no Bukkit, so it's testable):
 * - items currently offered are saved, so a crash mid-trade returns them on next join;
 * - the money swap is all-or-nothing;
 * - every completed trade is logged with both full item lists.
 */
public final class TradeEscrow {

    private final Database db;
    private final Map<UUID, List<byte[]>> pending = new HashMap<>(); // left over from a crash, returned on join

    public TradeEscrow(Database db) throws SQLException {
        this.db = db;
        db.runNow(conn -> {
            try (var st = conn.createStatement()) {
                st.execute("CREATE TABLE IF NOT EXISTS trade_escrow (player TEXT NOT NULL, item BLOB NOT NULL)");
                st.execute("""
                    CREATE TABLE IF NOT EXISTS trade_log (
                        id      INTEGER PRIMARY KEY AUTOINCREMENT,
                        time    INTEGER NOT NULL,
                        a       TEXT NOT NULL,
                        b       TEXT NOT NULL,
                        a_money INTEGER NOT NULL,
                        b_money INTEGER NOT NULL,
                        a_items TEXT NOT NULL,
                        b_items TEXT NOT NULL)""");
                try (var rs = st.executeQuery("SELECT player, item FROM trade_escrow")) {
                    while (rs.next()) pending.computeIfAbsent(UUID.fromString(rs.getString(1)), k -> new ArrayList<>()).add(rs.getBytes(2));
                }
            }
        });
    }

    /** Replaces what's saved as this player's current offer. */
    public void save(UUID player, List<byte[]> items) {
        List<byte[]> copy = List.copyOf(items);
        db.write(conn -> {
            try (var del = conn.prepareStatement("DELETE FROM trade_escrow WHERE player = ?")) {
                del.setString(1, player.toString());
                del.executeUpdate();
            }
            try (var ins = conn.prepareStatement("INSERT INTO trade_escrow (player, item) VALUES (?, ?)")) {
                for (byte[] item : copy) {
                    ins.setString(1, player.toString());
                    ins.setBytes(2, item);
                    ins.executeUpdate();
                }
            }
        });
    }

    /** Items from a trade that was cut off by a crash. Returns them once; the caller gives them to the player. */
    public List<byte[]> takePending(UUID player) {
        List<byte[]> items = pending.remove(player);
        if (items == null) return List.of();
        save(player, List.of());
        return items;
    }

    /**
     * Swaps the offered money in one step. Re-checks both balances; if anything fails, nothing moves.
     * Locks the economy so other plugins (Vault) can't change balances halfway through.
     */
    public static boolean settle(EconomyService economy, UUID a, UUID b, long aMoney, long bMoney) {
        synchronized (economy) {
            if (economy.balance(a) < aMoney || economy.balance(b) < bMoney) return false;
            if (aMoney > 0 && !economy.transfer(a, b, aMoney, "trade")) return false;
            if (bMoney > 0 && !economy.transfer(b, a, bMoney, "trade")) {
                if (aMoney > 0) economy.transfer(b, a, aMoney, "trade rollback");
                return false;
            }
            return true;
        }
    }

    public void log(UUID a, UUID b, long aMoney, long bMoney, List<byte[]> aItems, List<byte[]> bItems) {
        long time = System.currentTimeMillis();
        String aText = encode(aItems);
        String bText = encode(bItems);
        db.write(conn -> {
            try (var ps = conn.prepareStatement(
                    "INSERT INTO trade_log (time, a, b, a_money, b_money, a_items, b_items) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
                ps.setLong(1, time);
                ps.setString(2, a.toString());
                ps.setString(3, b.toString());
                ps.setLong(4, aMoney);
                ps.setLong(5, bMoney);
                ps.setString(6, aText);
                ps.setString(7, bText);
                ps.executeUpdate();
            }
        });
    }

    /** Full serialized items, Base64, comma-separated (decode with ItemStack.deserializeBytes to inspect). */
    private static String encode(List<byte[]> items) {
        return items.stream().map(Base64.getEncoder()::encodeToString).collect(Collectors.joining(","));
    }
}
