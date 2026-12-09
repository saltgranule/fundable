package com.saltgranule.smpcore.tokens;

import com.saltgranule.smpcore.gui.Icons;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.inventory.FurnaceBurnEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Fly vouchers and wands. The item data, not the name, marks them, so a renamed stick is still just a stick.
 * They're made from ordinary items (feathers, sticks, rods), so they're kept out of crafting and furnaces.
 */
public final class TokenItems implements Listener {

    public static final String FLY = "fly";
    /** Wand id → item and what it does, shown in its lore. */
    static final Map<String, Material> WAND_ITEMS = Map.of("sell", Material.STICK, "condense", Material.BREEZE_ROD, "smelt", Material.BLAZE_ROD);
    static final Map<String, String> WAND_NAMES = Map.of("sell", "Sell Wand", "condense", "Condense Wand", "smelt", "Smelt Wand");
    static final Map<String, String> WAND_TEXT = Map.of(
            "sell", "Sells everything sellable in a chest",
            "condense", "Crafts a chest's ingots, gems and more into blocks",
            "smelt", "Smelts everything smeltable in a chest");

    private final NamespacedKey tokenKey, secondsKey, usesKey;

    public TokenItems(Plugin plugin) {
        tokenKey = new NamespacedKey(plugin, "token");
        secondsKey = new NamespacedKey(plugin, "fly_seconds");
        usesKey = new NamespacedKey(plugin, "wand_uses");
    }

    public ItemStack voucher(int hours) {
        ItemStack item = Icons.named(Material.FEATHER, "<color:#ffa95e><bold>Fly Voucher (" + hours + "h)",
                "<color:#ececec>Adds <white>" + hours + "h</white> of fly time.",
                "<color:#ececec>Fly time only runs while you fly.",
                "",
                "<color:#ffcf9e>Right-click to use, then /fly");
        item.editMeta(meta -> {
            meta.setEnchantmentGlintOverride(true);
            meta.getPersistentDataContainer().set(tokenKey, PersistentDataType.STRING, FLY);
            meta.getPersistentDataContainer().set(secondsKey, PersistentDataType.LONG, hours * 3600L);
        });
        return item;
    }

    public ItemStack wand(String id, int uses) {
        ItemStack item = Icons.named(WAND_ITEMS.get(id), "<color:#ffa95e><bold>" + WAND_NAMES.get(id), lore(id, uses));
        item.editMeta(meta -> {
            meta.setEnchantmentGlintOverride(true);
            meta.setMaxStackSize(1);
            meta.getPersistentDataContainer().set(tokenKey, PersistentDataType.STRING, id);
            meta.getPersistentDataContainer().set(usesKey, PersistentDataType.INTEGER, uses);
        });
        return item;
    }

    private static String[] lore(String id, int uses) {
        return new String[]{"<color:#ececec>" + WAND_TEXT.get(id) + ".", "<color:#ececec>Uses left: <white>" + uses, "",
                "<color:#ffcf9e>Right-click a chest, barrel or shulker box"};
    }

    /** "fly", a wand id, or null for anything else. */
    public String type(ItemStack item) {
        return item == null || item.isEmpty() ? null : item.getPersistentDataContainer().get(tokenKey, PersistentDataType.STRING);
    }

    public long seconds(ItemStack voucher) {
        return voucher.getPersistentDataContainer().getOrDefault(secondsKey, PersistentDataType.LONG, 0L);
    }

    public int uses(ItemStack wand) {
        return wand.getPersistentDataContainer().getOrDefault(usesKey, PersistentDataType.INTEGER, 0);
    }

    /** Uses one charge; returns false when the wand is now empty (the caller removes it). */
    public boolean useOnce(ItemStack wand) {
        int left = uses(wand) - 1;
        if (left <= 0) return false;
        String id = type(wand);
        wand.editMeta(meta -> {
            meta.getPersistentDataContainer().set(usesKey, PersistentDataType.INTEGER, left);
            meta.lore(Arrays.stream(lore(id, left)).map(Icons::text).toList());
        });
        return true;
    }

    @EventHandler
    public void onCraft(PrepareItemCraftEvent event) {
        if (Arrays.stream(event.getInventory().getMatrix()).anyMatch(i -> type(i) != null)) event.getInventory().setResult(null);
    }

    @EventHandler
    public void onCrafter(CrafterCraftEvent event) {
        var crafter = event.getBlock().getState();
        if (crafter instanceof org.bukkit.block.Crafter c && Arrays.stream(c.getInventory().getContents()).anyMatch(i -> type(i) != null)) event.setCancelled(true);
    }

    @EventHandler
    public void onFuel(FurnaceBurnEvent event) {
        if (type(event.getFuel()) != null) event.setCancelled(true);
    }

    static List<String> wandIds() {
        return List.of("sell", "condense", "smelt");
    }
}
