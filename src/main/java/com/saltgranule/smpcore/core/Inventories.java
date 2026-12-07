package com.saltgranule.smpcore.core;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class Inventories {

    private Inventories() { }

    /** How many items like {@code probe} fit in the player's main inventory. */
    public static int space(Player player, ItemStack probe) {
        int max = probe.getMaxStackSize();
        int space = 0;
        for (ItemStack slot : player.getInventory().getStorageContents()) {
            if (slot == null || slot.isEmpty()) space += max;
            else if (slot.isSimilar(probe)) space += Math.max(0, slot.getMaxStackSize() - slot.getAmount());
        }
        return space;
    }

    /** Gives {@code amount} copies of {@code item} in proper stacks; anything that doesn't fit drops at the player's feet. */
    public static void give(Player player, ItemStack item, int amount) {
        int max = item.getMaxStackSize();
        for (int left = amount; left > 0; left -= max) {
            ItemStack stack = item.clone();
            stack.setAmount(Math.min(left, max));
            player.getInventory().addItem(stack).values()
                    .forEach(overflow -> player.getWorld().dropItemNaturally(player.getLocation(), overflow));
        }
    }
}
