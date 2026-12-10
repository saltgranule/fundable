package com.saltgranule.smpcore.skills;

import com.saltgranule.smpcore.core.Materials;
import com.saltgranule.smpcore.spawners.MobStacks;
import org.bukkit.Material;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Swords, Axes, Unarmed and Archery (plus Acrobatics' Dodge): XP, bonuses, sub-skills and abilities. Numbers from skills.yml.
 * Effects on players only land where the hit itself was allowed: claims cancel a forbidden PvP hit at LOW priority,
 * and extra hits (area, bleeding, counters) go through the same damage events.
 */
public final class CombatListener implements Listener {

    private static final List<EquipmentSlot> ARMOUR = List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET);

    private final JavaPlugin plugin;
    private final SkillService skills;
    private final AbilityListener abilities;
    private final Set<Material> berserkBlocks = EnumSet.noneOf(Material.class);
    private final Set<UUID> bleeding = new HashSet<>();
    private boolean extraHit; // damage we deal ourselves (area, bleed, counter) gets no skill bonuses, so nothing chains

    public CombatListener(JavaPlugin plugin, SkillService skills, AbilityListener abilities) {
        this.plugin = plugin;
        this.skills = skills;
        this.abilities = abilities;
        for (String pattern : skills.config().getStringList("unarmed.berserk-blocks")) berserkBlocks.addAll(Materials.blocks(pattern, plugin.getLogger()));
    }

    // ---- Hitting ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        if (extraHit || !(event.getEntity() instanceof LivingEntity target) || target instanceof ArmorStand) return;
        double spawnerFactor = fromSpawner(target) ? skills.config().getDouble("spawner-mob-xp-multiplier", 0.5) : 1;

        if (event.getDamager() instanceof Player player && event.getCause() == DamageCause.ENTITY_ATTACK) {
            ItemStack hand = player.getInventory().getItemInMainHand();
            if (hand.isEmpty()) {
                if (abilities.start(player, Skill.UNARMED) > 0 || abilities.active(player, Skill.UNARMED)) {
                    event.setDamage(event.getDamage() * (1 + skills.setting(Skill.UNARMED, "berserk-damage")));
                }
                event.setDamage(event.getDamage() + skills.scaled(player, Skill.UNARMED, "max-bonus-damage"));
                if (target instanceof Player victim) disarm(player, victim);
                skills.give(player, Skill.UNARMED, event.getFinalDamage() * skills.setting(Skill.UNARMED, "xp-per-damage") * spawnerFactor);
                return;
            }
            Skill weapon = weaponSkill(hand.getType());
            if (weapon == null) return;
            abilities.start(player, weapon);
            event.setDamage(event.getDamage() * (1 + skills.scaled(player, weapon, "max-bonus-damage")));
            if (weapon == Skill.SWORDS) swordHit(event, player, target);
            else axeHit(event, player, target, hand.getType());
            if (abilities.active(player, weapon)) area(player, target, event.getDamage() * skills.setting(weapon, "area-damage"), weapon);
        } else if (event.getDamager() instanceof AbstractArrow arrow && arrow.getShooter() instanceof Player player) {
            event.setDamage(event.getDamage() * (1 + skills.scaled(player, Skill.ARCHERY, "max-bonus-damage")));
            if (target instanceof Player victim) daze(event, player, victim);
            double distance = player.getWorld().equals(target.getWorld()) ? player.getLocation().distance(target.getLocation()) : 0;
            double longShot = 1 + Math.min(skills.setting(Skill.ARCHERY, "max-distance-bonus"), distance * skills.setting(Skill.ARCHERY, "xp-per-block"));
            skills.give(player, Skill.ARCHERY, event.getFinalDamage() * skills.setting(Skill.ARCHERY, "xp-per-damage") * spawnerFactor * longShot);
        }
    }

    private void swordHit(EntityDamageByEntityEvent event, Player player, LivingEntity target) {
        if (skills.level(player, Skill.SWORDS) >= skills.setting(Skill.SWORDS, "stab-level")) {
            event.setDamage(event.getDamage() + skills.setting(Skill.SWORDS, "stab-damage"));
        }
        if (skills.buildUp(player, Skill.SWORDS, "max-rupture-chance") > 0) bleed(target, player);
    }

    private void axeHit(EntityDamageByEntityEvent event, Player player, LivingEntity target, Material weapon) {
        // maces already hit hard with a smash; doubling one would one-shot anyone
        if (weapon != Material.MACE && skills.buildUp(player, Skill.AXES, "max-crit-chance") > 0) {
            event.setDamage(event.getDamage() * skills.setting(Skill.AXES, target instanceof Player ? "crit-multiplier-players" : "crit-multiplier"));
            player.sendActionBar(SkillService.text("<color:#ffa95e>Critical strike!"));
        }
        int level = skills.level(player, Skill.AXES);
        if (level >= skills.setting(Skill.AXES, "armor-impact-level") && skills.buildUp(player, Skill.AXES, "max-armor-impact-chance") > 0) {
            int wear = (int) skills.setting(Skill.AXES, "armor-impact-wear");
            var equipment = target.getEquipment();
            if (equipment != null) for (EquipmentSlot slot : ARMOUR) if (!equipment.getItem(slot).isEmpty()) target.damageItemStack(slot, wear);
        }
        if (level >= skills.setting(Skill.AXES, "greater-impact-level") && skills.buildUp(player, Skill.AXES, "max-greater-impact-chance") > 0) {
            event.setDamage(event.getDamage() + skills.setting(Skill.AXES, "greater-impact-damage"));
            var push = target.getLocation().toVector().subtract(player.getLocation().toVector()).setY(0);
            if (push.lengthSquared() > 0) target.setVelocity(push.normalize().multiply(1.5).setY(0.4));
        }
    }

    /** Serrated Strikes / Skull Splitter: hostile mobs and players near the target take part of the hit (players only where PvP is allowed). */
    private void area(Player player, LivingEntity target, double damage, Skill skill) {
        double r = skills.setting(skill, "area-radius");
        for (Entity e : target.getNearbyEntities(r, r, r)) {
            if (!(e instanceof LivingEntity other) || other.equals(player) || !(other instanceof Enemy || other instanceof Player)) continue;
            double before = other.getHealth();
            hitAsExtra(other, damage, player);
            if (skill == Skill.SWORDS && other.getHealth() < before) bleed(other, player);
        }
    }

    /** Rupture: the target loses health every second for a few seconds. Doesn't stack; stops if they die or leave. */
    private void bleed(LivingEntity target, Player by) {
        if (!bleeding.add(target.getUniqueId())) return;
        if (target instanceof Player victim) victim.sendActionBar(SkillService.text("<color:#ff6e6e>You're bleeding!"));
        int ticks = (int) skills.setting(Skill.SWORDS, "rupture-ticks");
        double damage = skills.setting(Skill.SWORDS, "rupture-damage");
        UUID byId = by.getUniqueId();
        int[] done = {0};
        plugin.getServer().getScheduler().runTaskTimer(plugin, task -> {
            Player source = plugin.getServer().getPlayer(byId);
            if (target.isDead() || !target.isValid() || source == null || done[0]++ >= ticks) {
                bleeding.remove(target.getUniqueId());
                task.cancel();
                return;
            }
            target.setNoDamageTicks(0); // bleeding mustn't be swallowed by the hit-immunity window
            hitAsExtra(target, damage, source);
        }, 20, 20);
    }

    /** Damage from the player that claims still check (it's a normal damage event), but that our bonuses ignore. */
    private void hitAsExtra(LivingEntity target, double damage, Player source) {
        extraHit = true;
        try {
            target.damage(damage, source);
        } finally {
            extraHit = false;
        }
    }

    private void disarm(Player player, Player victim) {
        var inv = victim.getInventory();
        if (inv.getItemInMainHand().isEmpty() || skills.level(player, Skill.UNARMED) < skills.setting(Skill.UNARMED, "disarm-level")) return;
        if (skills.buildUp(player, Skill.UNARMED, "max-disarm-chance") == 0) return;
        if (skills.level(victim, Skill.UNARMED) >= skills.setting(Skill.UNARMED, "iron-grip-level")
                && skills.buildUp(victim, Skill.UNARMED, "max-iron-grip-chance") > 0) {
            victim.sendActionBar(SkillService.text("<color:#6fdc8c>Iron Grip: you held on to your weapon."));
            return;
        }
        for (int slot = 9; slot < 36; slot++) { // into the backpack, never onto the floor: disarming isn't looting
            if (inv.getItem(slot) != null && !inv.getItem(slot).isEmpty()) continue;
            inv.setItem(slot, inv.getItemInMainHand());
            inv.setItemInMainHand(null);
            victim.sendActionBar(SkillService.text("<color:#ff6e6e>You were disarmed!"));
            player.sendActionBar(SkillService.text("<color:#ffa95e>Disarmed " + victim.getName() + "!"));
            return;
        }
    }

    private void daze(EntityDamageByEntityEvent event, Player player, Player victim) {
        if (skills.level(player, Skill.ARCHERY) < skills.setting(Skill.ARCHERY, "daze-level")) return;
        if (skills.buildUp(player, Skill.ARCHERY, "max-daze-chance") == 0) return;
        int ticks = (int) (skills.setting(Skill.ARCHERY, "daze-seconds") * 20);
        victim.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, ticks, 0));
        victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ticks, 1));
        event.setDamage(event.getDamage() + skills.setting(Skill.ARCHERY, "daze-damage"));
        victim.sendActionBar(SkillService.text("<color:#ff6e6e>You were dazed!"));
        player.sendActionBar(SkillService.text("<color:#ffa95e>Dazed " + victim.getName() + "!"));
    }

    // ---- Being hit ----

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true) // before Dodge: a deflected arrow does nothing at all
    public void onArrowDeflect(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim) || !(event.getDamager() instanceof AbstractArrow)) return;
        if (!victim.getInventory().getItemInMainHand().isEmpty()) return;
        if (skills.level(victim, Skill.UNARMED) < skills.setting(Skill.UNARMED, "arrow-deflect-level")) return;
        if (skills.buildUp(victim, Skill.UNARMED, "max-deflect-chance") == 0) return;
        event.setCancelled(true);
        victim.sendActionBar(SkillService.text("<color:#ffa95e>Arrow deflected!"));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDefend(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;
        boolean melee = event.getCause() == DamageCause.ENTITY_ATTACK && event.getDamager() instanceof LivingEntity;
        if (!melee && !(event.getDamager() instanceof Projectile)) return;
        if (skills.level(victim, Skill.ACROBATICS) >= skills.setting(Skill.ACROBATICS, "dodge-level")
                && skills.buildUp(victim, Skill.ACROBATICS, "max-dodge-chance") > 0) {
            event.setDamage(event.getDamage() / 2);
            victim.sendActionBar(SkillService.text("<color:#ffa95e>Dodged! Half damage."));
            skills.give(victim, Skill.ACROBATICS, skills.setting(Skill.ACROBATICS, "dodge-xp"));
        }
        if (extraHit || !melee || weaponSkill(victim.getInventory().getItemInMainHand().getType()) != Skill.SWORDS) return;
        if (skills.level(victim, Skill.SWORDS) >= skills.setting(Skill.SWORDS, "counter-level")
                && skills.buildUp(victim, Skill.SWORDS, "max-counter-chance") > 0) {
            hitAsExtra((LivingEntity) event.getDamager(), event.getDamage() * skills.setting(Skill.SWORDS, "counter-share"), victim);
            victim.sendActionBar(SkillService.text("<color:#ffa95e>Counter attack!"));
        }
    }

    // ---- Berserk on blocks, kills, shooting ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPunchBlock(BlockDamageEvent event) {
        if (!event.getItemInHand().isEmpty() || !berserkBlocks.contains(event.getBlock().getType())) return;
        Player player = event.getPlayer();
        if (abilities.active(player, Skill.UNARMED) || abilities.start(player, Skill.UNARMED) > 0) event.setInstaBreak(true);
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

    /** The skill a weapon trains: Swords for blades and stabbing weapons, Axes for heavy ones; null if it isn't a weapon. */
    static Skill weaponSkill(Material type) {
        String name = type.name();
        if (name.endsWith("_SWORD") || name.endsWith("_SPEAR") || type == Material.TRIDENT) return Skill.SWORDS;
        if (name.endsWith("_AXE") || type == Material.MACE) return Skill.AXES;
        return null;
    }

    private static boolean fromSpawner(LivingEntity entity) {
        return entity.getEntitySpawnReason() == CreatureSpawnEvent.SpawnReason.SPAWNER;
    }
}
