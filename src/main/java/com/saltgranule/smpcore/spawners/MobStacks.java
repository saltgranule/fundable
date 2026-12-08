package com.saltgranule.smpcore.spawners;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.SpawnerSpawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Mobs from stacked spawners merge into one mob carrying a count, so a x64 spawner doesn't flood the
 * area with entities. They stand still (no AI), have count^health-exponent times the health, and killing one kills the whole stack: drops and XP × count.
 * Every spawner mob, stacked or not, drops only items /sell buys (bones and arrows, not a skeleton's bow).
 */
public final class MobStacks implements Listener {

    private final SpawnerStacks spawners;
    private final NamespacedKey countKey;
    private final NamespacedKey healthKey;
    private final boolean enabled;
    private final double radius;
    private final int maxStack;
    private final double healthExponent;
    private final Predicate<ItemStack> sellable;

    public MobStacks(Plugin plugin, SpawnerStacks spawners, YamlConfiguration cfg, Predicate<ItemStack> sellable) {
        this.spawners = spawners;
        this.sellable = sellable;
        this.countKey = new NamespacedKey(plugin, "mob_stack");
        this.healthKey = new NamespacedKey(plugin, "mob_stack_single_health");
        this.enabled = cfg.getBoolean("mob-stacking.enabled", true);
        this.radius = cfg.getDouble("mob-stacking.radius", 8);
        this.maxStack = Math.max(1, cfg.getInt("mob-stacking.max-stack", 200));
        this.healthExponent = cfg.getDouble("mob-stacking.health-exponent", 0.3);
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

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(EntityDeathEvent event) {
        // gear is out even when undamaged (a plain bow is sellable), so farms give materials, not equipment
        if (event.getEntity().fromMobSpawner()) event.getDrops().removeIf(d -> !sellable.test(d) || d.getType().getMaxDurability() > 0);
        int count = count(event.getEntity());
        if (count <= 1) return;
        List<ItemStack> drops = new ArrayList<>();
        for (ItemStack drop : event.getDrops()) {
            for (int left = drop.getAmount() * count; left > 0; left -= drop.getMaxStackSize()) {
                ItemStack stack = drop.clone();
                stack.setAmount(Math.min(left, drop.getMaxStackSize()));
                drops.add(stack);
            }
        }
        event.getDrops().clear();
        event.getDrops().addAll(drops);
        event.setDroppedExp(event.getDroppedExp() * count);
    }

    /** Mob count of a stacked spawner mob, 0 for anything else. */
    public static int count(Plugin plugin, Entity entity) {
        return entity.getPersistentDataContainer().getOrDefault(new NamespacedKey(plugin, "mob_stack"), PersistentDataType.INTEGER, 0);
    }

    /** One mob's max health for a stacked mob (its own max health is scaled up), or null for anything else. */
    public static Double singleHealth(Plugin plugin, Entity entity) {
        return entity.getPersistentDataContainer().get(new NamespacedKey(plugin, "mob_stack_single_health"), PersistentDataType.DOUBLE);
    }

    private int count(Entity entity) {
        return entity.getPersistentDataContainer().getOrDefault(countKey, PersistentDataType.INTEGER, 0);
    }

    private void setCount(LivingEntity mob, int count) {
        mob.getPersistentDataContainer().set(countKey, PersistentDataType.INTEGER, count);
        mob.customName(Component.translatable(mob.getType()).color(TextColor.color(0xFFA95E)).decorate(TextDecoration.BOLD)
                .append(Component.text(" x" + count, TextColor.color(0xFFFFFF)).decoration(TextDecoration.BOLD, false)));
        mob.setCustomNameVisible(true);
        var health = mob.getAttribute(Attribute.MAX_HEALTH);
        if (health != null) { // one mob's health × count^exponent; 1024 is Paper's default attribute cap
            double before = health.getValue();
            // one mob's health, saved the first time since the base value is scaled after that
            double single = mob.getPersistentDataContainer().getOrDefault(healthKey, PersistentDataType.DOUBLE, health.getBaseValue());
            mob.getPersistentDataContainer().set(healthKey, PersistentDataType.DOUBLE, single);
            health.setBaseValue(Math.min(1024, single * Math.pow(count, healthExponent)));
            mob.setHealth(Math.max(1, Math.min(health.getValue(), mob.getHealth() + health.getValue() - before))); // merged mobs add their health; damage taken stays
        }
        if (mob instanceof Mob m) m.setAware(false); // no pathfinding or attacks, but gravity and water still move it into kill chambers
    }
}
