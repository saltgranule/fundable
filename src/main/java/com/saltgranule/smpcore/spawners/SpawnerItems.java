package com.saltgranule.smpcore.spawners;

import com.saltgranule.smpcore.gui.Icons;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.EntityType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/**
 * Spawner items carry their mob type in our own item data. (Vanilla only lets ops place spawners
 * with a mob type set, so we apply the type ourselves when the block is placed.)
 */
public final class SpawnerItems {

    private final NamespacedKey typeKey;

    public SpawnerItems(Plugin plugin) {
        this.typeKey = new NamespacedKey(plugin, "spawner_type");
    }

    public ItemStack create(EntityType type) {
        ItemStack item = Icons.named(Material.SPAWNER, "", "<color:#cbc3e3>Place next to a spawner of the", "<color:#cbc3e3>same type to stack them.");
        item.editMeta(meta -> {
            meta.displayName(name(type).decoration(TextDecoration.ITALIC, false));
            meta.getPersistentDataContainer().set(typeKey, PersistentDataType.STRING, type.name());
        });
        return item;
    }

    /** The mob type of one of our spawner items, or null for anything else. */
    public EntityType type(ItemStack item) {
        if (item == null || item.getType() != Material.SPAWNER || !item.hasItemMeta()) return null;
        String name = item.getItemMeta().getPersistentDataContainer().get(typeKey, PersistentDataType.STRING);
        try {
            return name == null ? null : EntityType.valueOf(name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public static Component name(EntityType type) {
        return Component.translatable(type).append(Component.text(" Spawner")).color(TextColor.color(0xFFE6A0)).decorate(TextDecoration.BOLD);
    }
}
