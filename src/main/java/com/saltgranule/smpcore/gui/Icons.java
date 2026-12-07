package com.saltgranule.smpcore.gui;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** Builds GUI icons from MiniMessage strings (italics off, which Minecraft adds to custom names by default). */
public final class Icons {

    private Icons() { }

    /** An icon with a bold custom name and lore. */
    public static ItemStack named(Material material, String name, String... lore) {
        ItemStack item = ItemStack.of(material);
        item.editMeta(meta -> {
            meta.displayName(text(name).decoration(TextDecoration.BOLD, true));
            meta.lore(lore(lore));
        });
        return item;
    }

    /** An icon that keeps the item's normal (translated) name and only adds lore. */
    public static ItemStack withLore(Material material, int amount, String... lore) {
        ItemStack item = ItemStack.of(material, Math.max(1, Math.min(amount, material.getMaxStackSize())));
        item.editMeta(meta -> meta.lore(lore(lore)));
        return item;
    }

    public static ItemStack filler() {
        return named(Material.GRAY_STAINED_GLASS_PANE, " ");
    }

    private static List<Component> lore(String... lines) {
        return java.util.Arrays.stream(lines).map(Icons::text).toList();
    }

    public static Component text(String miniMessage) {
        return MiniMessage.miniMessage().deserialize(miniMessage).decoration(TextDecoration.ITALIC, false);
    }
}
