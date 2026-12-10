package com.saltgranule.smpcore.trade;

import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.core.ItemEscrow;
import com.saltgranule.smpcore.economy.EconomyService;

import java.sql.SQLException;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Database side of /trade (no Bukkit, so it's testable):
 * - items currently offered are held in {@link ItemEscrow}, so a crash mid-trade returns them on next join;
 * - the money swap is all-or-nothing;
 * - every completed trade is logged with both full item lists.
 */
public final class TradeEscrow {

    private final Database db;
    private final ItemEscrow items;

    public TradeEscrow(Database db, ItemEscrow items) throws SQLException {
        this.db = db;
        this.items = items;
        db.runNow(conn -> {
            try (var st = conn.createStatement()) {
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
            }
        });
    }

    /** Replaces what's saved as this player's current offer; amount is its total item count. */
    public void save(UUID player, List<byte[]> offer, int amount) {
        items.save(player, offer, amount);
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
