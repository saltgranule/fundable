package com.saltgranule.smpcore.shop;

import com.saltgranule.smpcore.core.ItemEscrow;
import com.saltgranule.smpcore.economy.Money;
import com.saltgranule.smpcore.gui.Icons;
import com.saltgranule.smpcore.gui.Menu;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/**
 * /sell GUI: players drop items into the top 5 rows and press Sell. Whatever is left is returned on close,
 * and items sitting in it are held in {@link ItemEscrow}, so a crash returns them on the next join.
 */
public final class SellMenu extends Menu {

    private static final int LAST_ITEM_SLOT = 44;
    private static final int SELL_SLOT = 49;
    private static final int SELL_ALL_SLOT = 51;
    private final SellService sell;
    private final ItemEscrow escrow;
    private List<byte[]> held = List.of();

    public SellMenu(SellService sell, ItemEscrow escrow, Player player) {
        super(6, "<color:#b5b5b5>Sell items");
        this.sell = sell;
        this.escrow = escrow;
        for (int slot = LAST_ITEM_SLOT + 1; slot < 54; slot++) button(slot, Icons.filler(), null);
        refresh(player);
    }

    @Override
    public Consumer<Player> click(InventoryClickEvent event) {
        // Double-click collecting could pull GUI buttons into the cursor.
        if (event.getAction() == InventoryAction.COLLECT_TO_CURSOR) {
            event.setCancelled(true);
            return null;
        }
        if (event.getClickedInventory() == getInventory() && event.getSlot() > LAST_ITEM_SLOT) {
            event.setCancelled(true);
            if (event.getSlot() == SELL_SLOT) return this::sellMenu;
            return event.getSlot() == SELL_ALL_SLOT ? this::sellEverything : null;
        }
        return this::refresh; // let the move happen, then update the preview
    }

    @Override
    public Consumer<Player> drag(InventoryDragEvent event) {
        int topSize = getInventory().getSize();
        boolean touchesButtons = event.getRawSlots().stream().anyMatch(raw -> raw > LAST_ITEM_SLOT && raw < topSize);
        if (touchesButtons) {
            event.setCancelled(true);
            return null;
        }
        return this::refresh;
    }

    @Override
    public void close(Player player) {
        Inventory inv = getInventory();
        for (int slot = 0; slot <= LAST_ITEM_SLOT; slot++) {
            ItemStack item = inv.getItem(slot);
            if (item == null || item.isEmpty()) continue;
            inv.setItem(slot, null); // clear first so the item can never exist twice
            player.getInventory().addItem(item).values()
                    .forEach(overflow -> player.getWorld().dropItemNaturally(player.getLocation(), overflow));
        }
        hold(player);
    }

    /** Saves what the menu holds to the escrow, only when it changed (each save also writes the player's data file). */
    private void hold(Player player) {
        List<byte[]> items = new ArrayList<>();
        int amount = 0;
        for (int slot = 0; slot <= LAST_ITEM_SLOT; slot++) {
            ItemStack item = getInventory().getItem(slot);
            if (item == null || item.isEmpty()) continue;
            items.add(item.serializeAsBytes());
            amount += item.getAmount();
        }
        if (items.size() == held.size() && java.util.stream.IntStream.range(0, items.size()).allMatch(i -> Arrays.equals(items.get(i), held.get(i)))) return;
        held = items;
        escrow.save(player.getUniqueId(), items, amount);
    }

    private void sellMenu(Player player) {
        sell.sell(player, getInventory(), 0, LAST_ITEM_SLOT);
        refresh(player);
    }

    /** Moves every sellable stack from the player's inventory (not armor/offhand) into the menu, then sells it all at once. */
    private void sellEverything(Player player) {
        var inv = player.getInventory();
        for (int slot = 0; slot < 36; slot++) {
            ItemStack item = inv.getItem(slot);
            if (!sell.sellable(item)) continue;
            inv.setItem(slot, null); // take first so the item can never exist twice
            var leftover = getInventory().addItem(item).values().stream().findFirst().orElse(null);
            inv.setItem(slot, leftover); // menu full: the rest stays in the player's slot
        }
        sellMenu(player);
    }

    private void refresh(Player player) {
        hold(player);
        var preview = sell.preview(getInventory(), 0, LAST_ITEM_SLOT);
        List<String> lore = new ArrayList<>(List.of(
                "<color:#ececec>Sellable items: <white>" + preview.items(),
                "<color:#ececec>You get: <color:#ffa95e>" + Money.format(preview.cents())));
        if (!preview.lines().isEmpty()) {
            lore.add("");
            lore.addAll(SellService.describe(preview, 8));
        }
        lore.add("");
        lore.add("<color:#b5b5b5>Prices are shared: selling a lot of one");
        lore.add("<color:#b5b5b5>item lowers it for everyone for a while.");
        lore.add("<color:#b5b5b5>Unsellable items are returned on close.");
        button(SELL_SLOT, Icons.named(Material.EMERALD, "<color:#6fdc8c><bold>Sell", lore.toArray(String[]::new)), null);
        var everything = sell.preview(player.getInventory(), 0, 35);
        List<String> allLore = new ArrayList<>(List.of(
                "<color:#ececec>Sells the items above and every",
                "<color:#ececec>sellable item in your inventory.",
                "<color:#ececec>Inventory: <white>" + everything.items() + " items <color:#ffa95e>" + Money.format(everything.cents())));
        if (!everything.lines().isEmpty()) {
            allLore.add("");
            allLore.addAll(SellService.describe(everything, 8));
        }
        allLore.add("");
        allLore.add("<color:#b5b5b5>Armor and offhand are never sold.");
        button(SELL_ALL_SLOT, Icons.named(Material.HOPPER, "<color:#ffa95e><bold>Sell all", allLore.toArray(String[]::new)), null);
    }
}
