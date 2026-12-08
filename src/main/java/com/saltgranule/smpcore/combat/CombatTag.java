package com.saltgranule.smpcore.combat;

import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Hitting or being hit by a player tags both for a while: no teleporting, and logging out kills you. */
public final class CombatTag implements Listener {

    private final long tagMs;
    private final Map<UUID, Long> until = new HashMap<>();

    public CombatTag(JavaPlugin plugin) {
        this.tagMs = plugin.getConfig().getLong("combat.tag-seconds", 15) * 1000;
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20, 20);
    }

    /** Seconds of combat left, or 0 when not tagged. */
    public long secondsLeft(Player player) {
        long left = until.getOrDefault(player.getUniqueId(), 0L) - System.currentTimeMillis();
        return left > 0 ? left / 1000 + 1 : 0;
    }

    private void tick() {
        long now = System.currentTimeMillis();
        until.entrySet().removeIf(e -> {
            Player p = Bukkit.getPlayer(e.getKey());
            if (p == null) return true;
            if (e.getValue() <= now) {
                p.sendActionBar(MiniMessage.miniMessage().deserialize("<color:#6fdc8c>Out of combat"));
                return true;
            }
            p.sendActionBar(MiniMessage.miniMessage().deserialize("<color:#ff6e6e>In combat <white>" + ((e.getValue() - now) / 1000 + 1) + "s"));
            return false;
        });
    }

    private void tag(Player player) {
        if (until.put(player.getUniqueId(), System.currentTimeMillis() + tagMs) == null) {
            player.sendRichMessage("<color:#ff6e6e>You're in combat. Logging out now kills you, and you can't teleport.");
        }
    }

    // MONITOR + ignoreCancelled: hits blocked by a claim's PvP flag don't tag anyone.
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;
        Entity damager = event.getDamager();
        if (damager instanceof Projectile p && p.getShooter() instanceof Entity shooter) damager = shooter;
        if (!(damager instanceof Player attacker) || attacker.equals(victim)) return;
        tag(victim);
        tag(attacker);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        until.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        boolean tagged = secondsLeft(player) > 0;
        until.remove(player.getUniqueId());
        // Kicks (including server shutdown) aren't the player's choice, so only leaving and timing out count.
        if (!tagged || event.getReason() == PlayerQuitEvent.QuitReason.KICKED || player.isDead()) return;
        player.setHealth(0); // drops their items where they stood
        Bukkit.broadcast(MiniMessage.miniMessage().deserialize("<color:#ff6e6e><name> logged out in combat.", Placeholder.unparsed("name", player.getName())));
    }
}
