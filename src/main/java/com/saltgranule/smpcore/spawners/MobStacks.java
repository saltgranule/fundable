package com.saltgranule.smpcore.spawners;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.SpawnerSpawnEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/**
 * Mobs from stacked spawners merge into one mob carrying a count, so a x64 spawner doesn't flood the
 * area with entities. Killing a stacked mob spawns a fresh one with count - 1 in its place.
 */
public final class MobStacks implements Listener {

    private final SpawnerStacks spawners;
    private final NamespacedKey countKey;
    private final boolean enabled;
    private final double radius;
    private final int maxStack;

    public MobStacks(Plugin plugin, SpawnerStacks spawners, YamlConfiguration cfg) {
        this.spawners = spawners;
        this.countKey = new NamespacedKey(plugin, "mob_stack"); // SkillListeners reads this key too
        this.enabled = cfg.getBoolean("mob-stacking.enabled", true);
        this.radius = cfg.getDouble("mob-stacking.radius", 8);
        this.maxStack = Math.max(1, cfg.getInt("mob-stacking.max-stack", 200));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpawn(SpawnerSpawnEvent event) {
        if (!enabled || event.getSpawner() == null || !(event.getEntity() instanceof LivingEntity mob)) return;
        int size = spawners.size(event.getSpawner());
        if (size == 0) return; // natural spawners behave like vanilla

        for (LivingEntity other : mob.getLocation().getNearbyLivingEntities(radius)) {
            if (other.getType() != mob.getType() || other.isDead()) continue;
            int count = count(other);
            if (count == 0 || count + size > maxStack) continue;
            setCount(other, count + size);
            event.setCancelled(true);
            return;
        }
        setCount(mob, Math.min(size, maxStack));
    }

    @EventHandler
    public void onDeath(EntityDeathEvent event) {
        LivingEntity dead = event.getEntity();
        int count = count(dead);
        if (count <= 1) return;
        Class<? extends Entity> type = dead.getType().getEntityClass();
        if (type == null) return;
        dead.getWorld().spawn(dead.getLocation(), type, e -> {
            if (e instanceof LivingEntity next) setCount(next, count - 1);
        });
    }

    private int count(Entity entity) {
        return entity.getPersistentDataContainer().getOrDefault(countKey, PersistentDataType.INTEGER, 0);
    }

    private void setCount(LivingEntity mob, int count) {
        mob.getPersistentDataContainer().set(countKey, PersistentDataType.INTEGER, count);
        mob.customName(Component.translatable(mob.getType()).color(NamedTextColor.YELLOW)
                .append(Component.text(" x" + count, NamedTextColor.WHITE)));
        mob.setCustomNameVisible(true);
    }
}
