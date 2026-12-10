package com.saltgranule.smpcore.core;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Items a menu holds for a player (a trade offer, the /sell menu), saved so a crash gives them back on the next join
 * ({@link EscrowReturns}). No Bukkit here, so it's testable.
 * <p>
 * The player's data file and this table can't be written together, so each change writes both, in the order that can
 * only duplicate, never lose, if the server dies in between: items moving into a menu are saved here first and then in
 * the player file; items going back to the player are saved in the player file first. Either way the gap is
 * milliseconds instead of the minutes between Minecraft's autosaves.
 */
public final class ItemEscrow {

    private final Database db;
    private final Consumer<UUID> savePlayer;
    private final Executor mainThread;
    private final Map<UUID, List<byte[]>> pending = new HashMap<>(); // left over from a crash, returned on join
    private final Map<UUID, Integer> held = new HashMap<>();

    /** @param savePlayer saves an online player's data file; only ever called on {@code mainThread} */
    public ItemEscrow(Database db, Consumer<UUID> savePlayer, Executor mainThread) throws SQLException {
        this.db = db;
        this.savePlayer = savePlayer;
        this.mainThread = mainThread;
        db.runNow(conn -> {
            try (var st = conn.createStatement()) {
                // named from when only /trade used it
                st.execute("CREATE TABLE IF NOT EXISTS trade_escrow (player TEXT NOT NULL, item BLOB NOT NULL)");
                try (var rs = st.executeQuery("SELECT player, item FROM trade_escrow")) {
                    while (rs.next()) pending.computeIfAbsent(UUID.fromString(rs.getString(1)), k -> new ArrayList<>()).add(rs.getBytes(2));
                }
            }
        });
    }

    /**
     * Replaces what this player's open menu holds. Call on the main thread right after the items moved.
     * @param amount the total item count, which tells whether items went into the menu or back to the player
     */
    public void save(UUID player, List<byte[]> items, int amount) {
        boolean toPlayer = amount < held.getOrDefault(player, 0);
        if (amount == 0) held.remove(player);
        else held.put(player, amount);
        if (toPlayer) savePlayer.accept(player);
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
            if (!toPlayer) mainThread.execute(() -> savePlayer.accept(player));
        });
    }

    /**
     * Items from a menu that was cut off by a crash, returned once. They stay in the table until the caller has given
     * them to the player and called {@code save(player, List.of(), 0)}.
     */
    public List<byte[]> takePending(UUID player) {
        List<byte[]> items = pending.remove(player);
        if (items == null) return List.of();
        held.put(player, Integer.MAX_VALUE); // so the save that follows counts as items going back to the player
        return items;
    }
}
