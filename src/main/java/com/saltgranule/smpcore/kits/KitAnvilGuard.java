package com.saltgranule.smpcore.kits;

import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.inventory.ItemStack;

/**
 * Keeps kit power on kit gear: a kit piece can't be the anvil's second item (that would move its over-cap
 * enchantments onto normal gear), and Mending can't be added to one, so kit gear still wears out.
 */
public final class KitAnvilGuard implements Listener {

    private final NamespacedKey kitKey;

    public KitAnvilGuard(NamespacedKey kitKey) {
        this.kitKey = kitKey;
    }

    @EventHandler
    public void onPrepare(PrepareAnvilEvent event) {
        ItemStack first = event.getInventory().getFirstItem();
        ItemStack second = event.getInventory().getSecondItem();
        ItemStack result = event.getResult();
        if (isKit(second) || isKit(first) && result != null && result.containsEnchantment(Enchantment.MENDING)) event.setResult(null);
    }

    private boolean isKit(ItemStack item) {
        return item != null && !item.isEmpty() && item.getPersistentDataContainer().has(kitKey);
    }
}
