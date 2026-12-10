package com.saltgranule.smpcore.skills;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Fishing, falls and damage taken (Acrobatics, Endurance): XP and bonuses. Gathering and combat have their own listeners. Numbers from skills.yml. */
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
        boolean graceful = player.isSneaking() && skills.level(player, Skill.ACROBATICS) >= skills.setting(Skill.ACROBATICS, "graceful-roll-level");
        if (skills.buildUp(player, Skill.ACROBATICS, "max-roll-chance") > 0
                || graceful && skills.buildUp(player, Skill.ACROBATICS, "max-roll-chance") > 0) { // Graceful Roll: sneaking fills the meter twice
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

}
