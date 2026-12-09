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
    private final double lootingPerLevel;
    private final java.util.Map<org.bukkit.entity.EntityType, java.util.Map<org.bukkit.Material, Double>> extraDrops = new java.util.EnumMap<>(org.bukkit.entity.EntityType.class);

    public MobStacks(Plugin plugin, SpawnerStacks spawners, YamlConfiguration cfg, Predicate<ItemStack> sellable) {
        this.spawners = spawners;
        this.sellable = sellable;
        this.countKey = new NamespacedKey(plugin, "mob_stack");
        this.healthKey = new NamespacedKey(plugin, "mob_stack_single_health");
        this.enabled = cfg.getBoolean("mob-stacking.enabled", true);
        this.radius = cfg.getDouble("mob-stacking.radius", 8);
        this.maxStack = Math.max(1, cfg.getInt("mob-stacking.max-stack", 200));
        this.healthExponent = cfg.getDouble("mob-stacking.health-exponent", 0.3);
        this.lootingPerLevel = cfg.getDouble("looting-chance-per-level", 0.05);
        var drops = cfg.getConfigurationSection("drops");
        if (drops != null) for (String mob : drops.getKeys(false)) {
            var items = drops.getConfigurationSection(mob);
            var type = java.util.Arrays.stream(org.bukkit.entity.EntityType.values()).filter(t -> t.name().equalsIgnoreCase(mob)).findFirst().orElse(null);
            if (items == null || type == null) {
                plugin.getLogger().warning("spawners.yml: drops." + mob + " isn't a mob, skipped");
                continue;
            }
            for (String item : items.getKeys(false)) {
                var material = org.bukkit.Material.matchMaterial(item);
                if (material == null) plugin.getLogger().warning("spawners.yml: drops." + mob + "." + item + " isn't an item, skipped");
                else extraDrops.computeIfAbsent(type, t -> new java.util.EnumMap<>(org.bukkit.Material.class)).put(material, items.getDouble(item));
            }
        }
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
        if (count > 1) multiply(event, count);
        // Rolled once per mob in the stack, so a x25 villager drops about 25 × chance emeralds rather than 0 or 25.
        if (event.getEntity().fromMobSpawner()) {
            var rnd = java.util.concurrent.ThreadLocalRandom.current();
            var killer = event.getEntity().getKiller();
            double looting = killer == null ? 0 : lootingPerLevel * killer.getInventory().getItemInMainHand().getEnchantmentLevel(org.bukkit.enchantments.Enchantment.LOOTING);
            extraDrops.getOrDefault(event.getEntityType(), java.util.Map.of()).forEach((material, chance) -> {
                int got = 0;
                for (int i = 0; i < Math.max(1, count); i++) if (rnd.nextDouble() < chance + looting) got++;
                for (; got > 0; got -= material.getMaxStackSize()) event.getDrops().add(new ItemStack(material, Math.min(got, material.getMaxStackSize())));
            });
        }
    }

    // Spawner villagers would be a cheap source of trades and cures.
    @EventHandler(ignoreCancelled = true)
    public void onTrade(org.bukkit.event.player.PlayerInteractEntityEvent event) {
        if (event.getRightClicked() instanceof org.bukkit.entity.AbstractVillager && count(event.getRightClicked()) > 0) event.setCancelled(true);
    }

    private static void multiply(EntityDeathEvent event, int count) {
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
