package com.saltgranule.smpcore.tags;

import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.economy.EconomyService;

import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Tags are name tag items that anyone can buy, trade or sell. Wearing one uses up the item; taking it
 * off (or wearing another) gives it back, so every tag is either an item or on exactly one player.
 * No Bukkit here, so it's testable.
 */
public final class TagStore {

    /** icon and gradient are config keys, or null for none. */
    public record Style(String icon, boolean bold, String gradient) { }

    private final Database db;
    private final EconomyService economy;
    private final Map<UUID, Style> worn = new HashMap<>();

    public TagStore(Database db, EconomyService economy) throws SQLException {
        this.db = db;
        this.economy = economy;
        db.runNow(conn -> {
            try (var st = conn.createStatement()) {
                st.execute("CREATE TABLE IF NOT EXISTS worn_tags (owner TEXT PRIMARY KEY, icon TEXT, bold INTEGER NOT NULL, gradient TEXT)");
                try (var rs = st.executeQuery("SELECT owner, icon, bold, gradient FROM worn_tags")) {
                    while (rs.next()) worn.put(UUID.fromString(rs.getString(1)), new Style(rs.getString(2), rs.getBoolean(3), rs.getString(4)));
                }
            }
        });
    }

    /** Charges for one new tag item. Every copy costs the full price, even of a style that already exists. */
    public boolean buy(UUID buyer, Style style, long price) {
        return price <= 0 || economy.withdraw(buyer, price, "/tag buy " + style);
    }

    /** The tag this player wears, or null. */
    public synchronized Style worn(UUID owner) {
        return worn.get(owner);
    }

    /** Puts a tag on (null takes it off). Returns the tag that was on before, which the caller hands back as an item. */
    public synchronized Style wear(UUID owner, Style style) {
        Style before = style == null ? worn.remove(owner) : worn.put(owner, style);
        db.write(conn -> {
            try (var ps = conn.prepareStatement(style == null ? "DELETE FROM worn_tags WHERE owner = ?" : "INSERT OR REPLACE INTO worn_tags VALUES (?, ?, ?, ?)")) {
                ps.setString(1, owner.toString());
                if (style != null) {
                    ps.setString(2, style.icon());
                    ps.setBoolean(3, style.bold());
                    ps.setString(4, style.gradient());
                }
                ps.executeUpdate();
            }
        });
        return before;
    }
}
