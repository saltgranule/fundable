package com.saltgranule.smpcore.shop;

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

import java.util.function.Consumer;

/**
 * /sell GUI: players drop items into the top 5 rows and press Sell. Whatever is left is returned on close.
 * shortcut: items sitting in this menu during a server crash are lost; acceptable since it's open for seconds.
 */
public final class SellMenu extends Menu {

    private static final int LAST_ITEM_SLOT = 44;
    private static final int SELL_SLOT = 49;
    private final SellService sell;

    public SellMenu(SellService sell, Player player) {
        super(6, "<color:#9a92b5>Sell items");
        this.sell = sell;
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
            return event.getSlot() == SELL_SLOT ? this::sellAll : null;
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
    }

    private void sellAll(Player player) {
        sell.sell(player, getInventory(), 0, LAST_ITEM_SLOT);
        refresh(player);
    }

    private void refresh(Player player) {
        var preview = sell.preview(player.getUniqueId(), getInventory(), 0, LAST_ITEM_SLOT);
        button(SELL_SLOT, Icons.named(Material.EMERALD, "<color:#a6e8bc><bold>Sell",
                "<color:#cbc3e3>Sellable items: <white>" + preview.items(),
                "<color:#cbc3e3>You get: <color:#ffc8a2>" + Money.format(preview.cents()),
                "",
                "<color:#9a92b5>Unsellable items are returned on close."), null);
    }
}
