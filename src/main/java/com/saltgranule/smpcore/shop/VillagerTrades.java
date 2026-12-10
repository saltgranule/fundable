package com.saltgranule.smpcore.shop;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Container;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.entity.VillagerAcquireTradeEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Merchant;
import org.bukkit.inventory.MerchantInventory;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.Arrays;
import java.util.List;

/**
 * Marks gear that villagers and wandering traders sell, so /sell refuses it (a marked item isn't plain): cured
 * villagers sell iron armour worth ~$30 for 1 emerald. Emeralds and other materials stay sellable, since restocks
 * cap them (30 villagers: ~720 emeralds, ~$9K a day). Crafting with marked gear (repairing two pieces) marks the result.
 * shortcut: smelting marked gear into nuggets isn't marked; that's worth a dollar or two.
 */
public final class VillagerTrades implements Listener {

    private final NamespacedKey key;

    public VillagerTrades(Plugin plugin) {
        this.key = new NamespacedKey(plugin, "villager_trade");
    }

    @EventHandler(ignoreCancelled = true)
    public void onAcquire(VillagerAcquireTradeEvent event) {
        event.setRecipe(marked(event.getRecipe()));
    }

    // Trades a villager had before this plugin, or before it was installed, get marked when someone opens it.
    @EventHandler(ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        if (!(event.getInventory() instanceof MerchantInventory inventory)) return;
        Merchant merchant = inventory.getMerchant();
        List<MerchantRecipe> recipes = merchant.getRecipes();
        for (int i = 0; i < recipes.size(); i++) {
            MerchantRecipe recipe = recipes.get(i);
            if (marked(recipe) != recipe) merchant.setRecipe(i, marked(recipe));
        }
    }

    @EventHandler
    public void onCraft(PrepareItemCraftEvent event) {
        ItemStack result = event.getInventory().getResult();
        if (result != null && Arrays.stream(event.getInventory().getMatrix()).anyMatch(this::isMarked)) {
            event.getInventory().setResult(mark(result));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onCrafter(CrafterCraftEvent event) {
        if (event.getBlock().getState() instanceof Container crafter
                && Arrays.stream(crafter.getInventory().getContents()).anyMatch(this::isMarked)) {
            event.setResult(mark(event.getResult()));
        }
    }

    private MerchantRecipe marked(MerchantRecipe recipe) {
        if (recipe.getResult().getType().getMaxDurability() == 0 || isMarked(recipe.getResult())) return recipe;
        MerchantRecipe copy = new MerchantRecipe(mark(recipe.getResult()), recipe.getUses(), recipe.getMaxUses(),
                recipe.hasExperienceReward(), recipe.getVillagerExperience(), recipe.getPriceMultiplier(),
                recipe.getDemand(), recipe.getSpecialPrice(), recipe.shouldIgnoreDiscounts());
        copy.setIngredients(recipe.getIngredients());
        return copy;
    }

    private ItemStack mark(ItemStack item) {
        ItemStack copy = item.clone();
        copy.editMeta(meta -> {
            meta.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
            List<Component> lore = meta.hasLore() ? new java.util.ArrayList<>(meta.lore()) : new java.util.ArrayList<>();
            lore.add(Component.text("Villager gear: can't be sold in /sell", TextColor.color(0xB5B5B5)).decoration(TextDecoration.ITALIC, false));
            meta.lore(lore);
        });
        return copy;
    }

    private boolean isMarked(ItemStack item) {
        return item != null && item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer().has(key);
    }
}
