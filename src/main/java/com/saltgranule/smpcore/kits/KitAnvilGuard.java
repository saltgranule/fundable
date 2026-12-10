package com.saltgranule.smpcore.kits;

import org.bukkit.NamespacedKey;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.inventory.ItemStack;

/**
 * Keeps kit power on kit gear: a kit piece can't be the anvil's second item, which would move its over-cap
 * enchantments onto normal gear. Enchanting a kit piece with books, Mending included, is allowed.
 */
public final class KitAnvilGuard implements Listener {

    private final NamespacedKey kitKey;

    public KitAnvilGuard(NamespacedKey kitKey) {
        this.kitKey = kitKey;
    }

    @EventHandler
    public void onPrepare(PrepareAnvilEvent event) {
        if (isKit(event.getInventory().getSecondItem())) event.setResult(null);
    }

    private boolean isKit(ItemStack item) {
        return item != null && !item.isEmpty() && item.getPersistentDataContainer().has(kitKey);
    }
}
