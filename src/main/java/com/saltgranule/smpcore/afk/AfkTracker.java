package com.saltgranule.smpcore.afk;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Marks idle players AFK in chat and the tab list, and /afk does it by hand.
 * Events only stamp the time (chat is async); a once-a-second check flips the state on the main thread.
 */
public final class AfkTracker implements Listener, CommandExecutor {

    private final long idleMs;
    private final Map<UUID, Long> lastActive = new ConcurrentHashMap<>();
    private final Set<UUID> afk = new HashSet<>();

    public AfkTracker(JavaPlugin plugin) {
        this.idleMs = plugin.getConfig().getLong("afk.minutes", 5) * 60_000;
        Bukkit.getScheduler().runTaskTimer(plugin, this::check, 20, 20);
    }

    private void check() {
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            boolean idle = now - lastActive.getOrDefault(p.getUniqueId(), now) >= idleMs;
            if (idle != afk.contains(p.getUniqueId())) set(p, idle);
        }
    }

    private void set(Player player, boolean away) {
        if (away) afk.add(player.getUniqueId());
        else afk.remove(player.getUniqueId());
        player.playerListName(away ? player.displayName().append(Component.text(" AFK", TextColor.color(0xb5b5b5))) : player.displayName());
        Bukkit.broadcast(MiniMessage.miniMessage().deserialize("<color:#b5b5b5><name> is " + (away ? "now" : "no longer") + " AFK.",
                Placeholder.unparsed("name", player.getName())));
    }

    private void active(Player player) {
        lastActive.put(player.getUniqueId(), System.currentTimeMillis());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendRichMessage("<color:#ff6e6e>Only players can go AFK.");
            return true;
        }
        if (afk.contains(player.getUniqueId())) return true; // running /afk already counted as activity, so the check un-AFKs them
        lastActive.put(player.getUniqueId(), 0L);
        set(player, true);
        return true;
    }

    // Only turning your head counts as moving, so water streams and minecart loops don't keep someone active.
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        var from = event.getFrom();
        var to = event.getTo();
        if (from.getYaw() != to.getYaw() || from.getPitch() != to.getPitch()) active(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChat(AsyncChatEvent event) {
        active(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        active(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != org.bukkit.event.block.Action.PHYSICAL) active(event.getPlayer()); // pressure plates can be stepped on by a machine
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        active(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastActive.remove(event.getPlayer().getUniqueId());
        afk.remove(event.getPlayer().getUniqueId());
    }
}
