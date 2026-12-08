package com.saltgranule.smpcore.teleport;

import com.saltgranule.smpcore.combat.CombatTag;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Every player teleport (/home, /spawn, /rtp, /pwarp, /tpa, /back) goes through here: blocked while in combat,
 * then a warmup that moving or taking damage cancels. Also /back, to the last death point once.
 */
public final class Teleporter implements Listener, CommandExecutor {

    private record Pending(BukkitTask task, Location start) { }

    private final JavaPlugin plugin;
    private final CombatTag combat;
    private final int warmupSeconds;
    private final Map<UUID, Pending> pending = new HashMap<>();
    // shortcut: death points live in memory, so /back is lost on restart; store them if players ask.
    private final Map<UUID, Location> deaths = new HashMap<>();

    public Teleporter(JavaPlugin plugin, CombatTag combat) {
        this.plugin = plugin;
        this.combat = combat;
        this.warmupSeconds = plugin.getConfig().getInt("teleport.warmup-seconds", 3);
    }

    /** Teleports after the warmup. dest is read at the end (null cancels), then done runs on arrival. */
    public void teleport(Player player, Supplier<Location> dest, Runnable done) {
        long fighting = combat.secondsLeft(player);
        if (fighting > 0) {
            player.sendRichMessage("<color:#ff6e6e>You can't teleport in combat (<white>" + fighting + "s</white> left).");
            return;
        }
        cancel(player, null);
        if (warmupSeconds <= 0) {
            arrive(player, dest, done);
            return;
        }
        player.sendRichMessage("<color:#ececec>Teleporting in <white>" + warmupSeconds + "s</white>. Don't move.");
        int[] left = {warmupSeconds};
        BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            Pending p = pending.get(player.getUniqueId());
            if (p == null) return;
            Location now = player.getLocation();
            if (!now.getWorld().equals(p.start().getWorld()) || now.distanceSquared(p.start()) > 0.25) {
                cancel(player, "you moved");
                return;
            }
            if (--left[0] > 0) {
                player.sendActionBar(MiniMessage.miniMessage().deserialize("<color:#ececec>Teleporting in <white>" + left[0]));
                return;
            }
            pending.remove(player.getUniqueId()).task().cancel();
            arrive(player, dest, done);
        }, 20, 20);
        pending.put(player.getUniqueId(), new Pending(task, player.getLocation()));
    }

    private static void arrive(Player player, Supplier<Location> dest, Runnable done) {
        Location to = dest.get();
        if (to == null) {
            player.sendRichMessage("<color:#ff6e6e>Teleport cancelled.");
            return;
        }
        player.teleportAsync(to);
        done.run();
    }

    /** Stops a warmup; reason null means quietly (a new teleport replaced it). */
    private void cancel(Player player, String reason) {
        Pending p = pending.remove(player.getUniqueId());
        if (p == null) return;
        p.task().cancel();
        if (reason != null) player.sendRichMessage("<color:#ff6e6e>Teleport cancelled: " + reason + ".");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendRichMessage("<color:#ff6e6e>Only players can teleport.");
            return true;
        }
        Location death = deaths.get(player.getUniqueId());
        if (death == null) {
            player.sendRichMessage("<color:#ff6e6e>Nowhere to go back to. /back takes you to where you last died, once.");
            return true;
        }
        teleport(player, () -> death, () -> {
            deaths.remove(player.getUniqueId());
            player.sendRichMessage("<color:#6fdc8c>Teleported to where you died.");
        });
        return true;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player) cancel(player, "you took damage");
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        deaths.put(event.getPlayer().getUniqueId(), event.getPlayer().getLocation());
        cancel(event.getPlayer(), null);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        cancel(event.getPlayer(), null);
    }
}
