package com.saltgranule.smpcore.core;

import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

public final class Inventories {

    private Inventories() { }

    /** How many items like {@code probe} fit in the player's main inventory. */
    public static int space(Player player, ItemStack probe) {
        return space(player.getInventory(), probe);
    }

    /** How many items like {@code probe} fit in the inventory's storage slots (a player's armour and offhand don't count). */
    public static int space(Inventory inventory, ItemStack probe) {
        int max = probe.getMaxStackSize();
        int space = 0;
        for (ItemStack slot : inventory.getStorageContents()) {
            if (slot == null || slot.isEmpty()) space += max;
            else if (slot.isSimilar(probe)) space += Math.max(0, slot.getMaxStackSize() - slot.getAmount());
        }
        return space;
    }

    /** How many items like {@code probe} are in the inventory's storage slots. */
    public static int count(Inventory inventory, ItemStack probe) {
        int count = 0;
        for (ItemStack slot : inventory.getStorageContents()) if (slot != null && slot.isSimilar(probe)) count += slot.getAmount();
        return count;
    }

    /** Takes {@code amount} items like {@code probe} from the storage slots; check {@link #count} first. */
    public static void take(Inventory inventory, ItemStack probe, int amount) {
        ItemStack[] slots = inventory.getStorageContents();
        for (int i = 0; i < slots.length && amount > 0; i++) {
            if (slots[i] == null || !slots[i].isSimilar(probe)) continue;
            int taken = Math.min(amount, slots[i].getAmount());
            amount -= taken;
            slots[i] = slots[i].getAmount() == taken ? null : slots[i].asQuantity(slots[i].getAmount() - taken);
        }
        inventory.setStorageContents(slots);
    }

    /** Puts {@code amount} copies of {@code item} in proper stacks; check {@link #space} first. Returns what didn't fit. */
    public static int put(Inventory inventory, ItemStack item, int amount) {
        int left = 0;
        for (int rest = amount; rest > 0; rest -= item.getMaxStackSize()) {
            for (ItemStack over : inventory.addItem(item.asQuantity(Math.min(rest, item.getMaxStackSize()))).values()) left += over.getAmount();
        }
        return left;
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
