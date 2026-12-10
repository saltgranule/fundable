package com.saltgranule.smpcore.skills;

import com.saltgranule.smpcore.spawners.MobStacks;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Fishing, fighting, falls and damage: XP and bonuses. Gathering skills are in {@link GatheringListener}. Numbers from skills.yml. */
public final class SkillListeners implements Listener {

    private final JavaPlugin plugin;
    private final SkillService skills;
    private final Map<UUID, Location> lastFallXp = new HashMap<>();
    private final Map<UUID, Long> lastFallTime = new HashMap<>();
    private final Set<EntityDamageEvent.DamageCause> enduranceIgnored = EnumSet.noneOf(EntityDamageEvent.DamageCause.class);

    public SkillListeners(JavaPlugin plugin, SkillService skills) {
        this.plugin = plugin;
        this.skills = skills;
        var cfg = skills.config();
        var log = plugin.getLogger();
        for (String cause : cfg.getStringList("endurance.ignored-causes")) {
            try {
                enduranceIgnored.add(EntityDamageEvent.DamageCause.valueOf(cause));
            } catch (IllegalArgumentException e) {
                log.warning("skills.yml: unknown damage cause " + cause);
            }
        }
    }

    // ---- Falls and damage: acrobatics, endurance ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFall(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player) || event.getCause() != EntityDamageEvent.DamageCause.FALL) return;
        if (skills.buildUp(player, Skill.ACROBATICS, "max-roll-chance") > 0) {
            event.setCancelled(true);
            player.sendActionBar(net.kyori.adventure.text.Component.text("You rolled! No fall damage.", net.kyori.adventure.text.format.TextColor.color(0xFFA95E)));
            return;
        }
        event.setDamage(event.getDamage() * (1 - skills.scaled(player, Skill.ACROBATICS, "max-reduction")));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamageTaken(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player) || player.getGameMode() != GameMode.SURVIVAL) return;
        double damage = event.getFinalDamage();
        if (damage <= 0 || damage >= player.getHealth()) return; // no XP for deaths
        if (!enduranceIgnored.contains(event.getCause())) {
            skills.give(player, Skill.ENDURANCE, damage * skills.setting(Skill.ENDURANCE, "xp-per-damage"));
        }
        if (event.getCause() == EntityDamageEvent.DamageCause.FALL && damage >= 2 && freshFall(player)) {
            skills.give(player, Skill.ACROBATICS, damage * skills.setting(Skill.ACROBATICS, "xp-per-damage"));
        }
    }

    /** Fall XP needs a cooldown and a new spot, so jumping off the same ledge repeatedly doesn't work. */
    private boolean freshFall(Player player) {
        long now = System.currentTimeMillis();
        Location last = lastFallXp.get(player.getUniqueId());
        boolean cooled = now - lastFallTime.getOrDefault(player.getUniqueId(), 0L) >= skills.setting(Skill.ACROBATICS, "cooldown-seconds") * 1000;
        double minDistance = skills.setting(Skill.ACROBATICS, "min-distance");
        boolean moved = last == null || !last.getWorld().equals(player.getWorld()) || last.distanceSquared(player.getLocation()) >= minDistance * minDistance;
        if (!cooled || !moved) return false;
        lastFallXp.put(player.getUniqueId(), player.getLocation());
        lastFallTime.put(player.getUniqueId(), now);
        return true;
    }

    // ---- Fighting: unarmed, swords, axes, archery ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof LivingEntity target) || target instanceof ArmorStand) return;
        double spawnerFactor = fromSpawner(target) ? skills.config().getDouble("spawner-mob-xp-multiplier", 0.5) : 1;

        if (event.getDamager() instanceof Player player && event.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK) {
            ItemStack hand = player.getInventory().getItemInMainHand();
            if (hand.isEmpty()) {
                event.setDamage(event.getDamage() + skills.scaled(player, Skill.UNARMED, "max-bonus-damage"));
                skills.give(player, Skill.UNARMED, event.getFinalDamage() * skills.setting(Skill.UNARMED, "xp-per-damage") * spawnerFactor);
            } else if (weaponSkill(hand.getType()) != null) {
                event.setDamage(event.getDamage() * (1 + skills.scaled(player, weaponSkill(hand.getType()), "max-bonus-damage")));
            }
        } else if (event.getDamager() instanceof AbstractArrow arrow && arrow.getShooter() instanceof Player player) {
            event.setDamage(event.getDamage() * (1 + skills.scaled(player, Skill.ARCHERY, "max-bonus-damage")));
            skills.give(player, Skill.ARCHERY, event.getFinalDamage() * skills.setting(Skill.ARCHERY, "xp-per-damage") * spawnerFactor);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onKill(EntityDeathEvent event) {
        LivingEntity dead = event.getEntity();
        Player killer = dead.getKiller();
        Skill weapon = killer == null ? null : weaponSkill(killer.getInventory().getItemInMainHand().getType());
        if (weapon == null || dead instanceof Player) return;
        var maxHealth = dead.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
        Double single = MobStacks.singleHealth(plugin, dead); // a stack's health is scaled up; XP scales by stack size below instead
        double xp = (single != null ? single : maxHealth == null ? 10 : maxHealth.getValue()) * skills.setting(weapon, "xp-per-max-health");
        if (fromSpawner(dead)) xp *= skills.config().getDouble("spawner-mob-xp-multiplier", 0.5);
        int stack = MobStacks.count(plugin, dead);
        if (stack > 1) xp *= Math.pow(stack, skills.config().getDouble("stacked-mob-xp-exponent", 0.75)); // bigger stacks give more, but far less than per mob
        skills.give(killer, weapon, xp);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (skills.buildUp(player, Skill.ARCHERY, "max-save-arrow-chance") > 0) {
            event.setConsumeItem(false);
            // The arrow wasn't paid for, so it can't be picked up (otherwise it would duplicate arrows).
            if (event.getProjectile() instanceof AbstractArrow arrow) arrow.setPickupStatus(AbstractArrow.PickupStatus.CREATIVE_ONLY);
        }
    }

    // ---- Fishing ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFish(PlayerFishEvent event) {
        Player player = event.getPlayer();
        switch (event.getState()) {
            case FISHING -> {
                double faster = 1 - skills.scaled(player, Skill.FISHING, "max-faster-bite");
                var hook = event.getHook();
                hook.setWaitTime((int) (hook.getMinWaitTime() * faster), (int) (hook.getMaxWaitTime() * faster));
            }
            case CAUGHT_FISH -> {
                Material caught = event.getCaught() instanceof Item item ? item.getItemStack().getType() : null;
                double xp = caught == null ? 0 : skills.config().getDouble("fishing.xp." + caught.name(), skills.setting(Skill.FISHING, "xp-per-catch"));
                skills.give(player, Skill.FISHING, xp);
                if (event.getCaught() instanceof Item item && skills.buildUp(player, Skill.FISHING, "max-double-chance") > 0) {
                    GatheringListener.grow(item, 1);
                }
            }
            default -> { }
        }
    }

    /** The skill a weapon trains: Swords for blades and stabbing weapons, Axes for heavy ones; null if it isn't a weapon. */
    private static Skill weaponSkill(Material type) {
        String name = type.name();
        if (name.endsWith("_SWORD") || name.endsWith("_SPEAR") || type == Material.TRIDENT) return Skill.SWORDS;
        if (name.endsWith("_AXE") || type == Material.MACE) return Skill.AXES;
        return null;
    }

    private static boolean fromSpawner(LivingEntity entity) {
        return entity.getEntitySpawnReason() == CreatureSpawnEvent.SpawnReason.SPAWNER;
    }
}
