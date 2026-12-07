package com.saltgranule.smpcore.trade;

import com.saltgranule.smpcore.economy.EconomyService;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** /trade requests and running sessions. */
public final class TradeService implements TabExecutor, Listener {

    private final JavaPlugin plugin;
    private final EconomyService economy;
    private final TradeEscrow escrow;
    private final NamespacedKey blockedKey;
    private final double maxDistance;
    private final long requestTimeoutMs;
    private final int countdownSeconds;
    private final Map<UUID, Map<UUID, Long>> requests = new HashMap<>(); // target → (requester → expiry time)
    private final Map<UUID, TradeSession> sessions = new HashMap<>();   // both players → their session

    public TradeService(JavaPlugin plugin, EconomyService economy, TradeEscrow escrow) {
        this.plugin = plugin;
        this.economy = economy;
        this.escrow = escrow;
        this.blockedKey = new NamespacedKey(plugin, "trade_blocked");
        var cfg = plugin.getConfig();
        this.maxDistance = cfg.getDouble("trade.max-distance", 15);
        this.requestTimeoutMs = cfg.getLong("trade.request-timeout-seconds", 30) * 1000;
        this.countdownSeconds = Math.max(1, cfg.getInt("trade.countdown-seconds", 5));
    }

    /** Cancels trades whose players walked or teleported too far apart. */
    public void start() {
        plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            for (TradeSession s : List.copyOf(sessions.values())) {
                if (!near(s.a.player, s.b.player)) s.cancel("you moved too far apart.");
            }
        }, 20, 20);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendRichMessage("<color:#ff9eb1>Only players can trade.");
            return true;
        }
        if (args.length == 0) {
            player.sendRichMessage("<color:#ff9eb1>Usage: /trade <player> | accept <player> | deny <player> | toggle");
            return true;
        }
        switch (args[0].toLowerCase()) {
            case "accept" -> accept(player, args.length > 1 ? args[1] : null);
            case "deny" -> deny(player, args.length > 1 ? args[1] : null);
            case "toggle" -> toggle(player);
            default -> request(player, args[0]);
        }
        return true;
    }

    private void request(Player from, String targetName) {
        Player to = Bukkit.getPlayerExact(targetName);
        if (to == null) {
            from.sendRichMessage("<color:#ff9eb1><name> isn't online.", Placeholder.unparsed("name", targetName));
            return;
        }
        if (!canTrade(from, to)) return;
        if (to.getPersistentDataContainer().has(blockedKey)) {
            from.sendRichMessage("<color:#ff9eb1><name> isn't accepting trade requests.", Placeholder.unparsed("name", to.getName()));
            return;
        }
        requests.computeIfAbsent(to.getUniqueId(), k -> new HashMap<>()).put(from.getUniqueId(), System.currentTimeMillis() + requestTimeoutMs);
        from.sendRichMessage("<color:#cbc3e3>Trade request sent to <white><name></white>.", Placeholder.unparsed("name", to.getName()));
        // Placeholders aren't filled inside click commands, so the name goes in directly (player names can't contain ' or <).
        to.sendRichMessage("<color:#ffe6a0><name> wants to trade. "
                        + "<color:#a6e8bc><bold><click:run_command:'/trade accept " + from.getName() + "'><hover:show_text:'Accept'>[Accept]</hover></click></bold></color> "
                        + "<color:#ff9eb1><bold><click:run_command:'/trade deny " + from.getName() + "'><hover:show_text:'Deny'>[Deny]</hover></click></bold></color>",
                Placeholder.unparsed("name", from.getName()));
    }

    private void accept(Player to, String fromName) {
        Player from = fromName == null ? null : Bukkit.getPlayerExact(fromName);
        Long expiry = from == null ? null : requests.getOrDefault(to.getUniqueId(), Map.of()).get(from.getUniqueId());
        if (expiry == null || expiry < System.currentTimeMillis()) {
            to.sendRichMessage("<color:#ff9eb1>No trade request from that player (they expire after " + requestTimeoutMs / 1000 + "s).");
            return;
        }
        requests.get(to.getUniqueId()).remove(from.getUniqueId());
        if (!canTrade(to, from)) return;
        var session = new TradeSession(plugin, economy, escrow, from, to, countdownSeconds, () -> {
            sessions.remove(from.getUniqueId());
            sessions.remove(to.getUniqueId());
        });
        sessions.put(from.getUniqueId(), session);
        sessions.put(to.getUniqueId(), session);
        session.open();
    }

    private void deny(Player to, String fromName) {
        Player from = fromName == null ? null : Bukkit.getPlayerExact(fromName);
        if (from == null || requests.getOrDefault(to.getUniqueId(), Map.of()).remove(from.getUniqueId()) == null) {
            to.sendRichMessage("<color:#ff9eb1>No trade request from that player.");
            return;
        }
        to.sendRichMessage("<color:#cbc3e3>Trade request denied.");
        from.sendRichMessage("<color:#ff9eb1><name> denied your trade request.", Placeholder.unparsed("name", to.getName()));
    }

    private void toggle(Player player) {
        var data = player.getPersistentDataContainer();
        if (data.has(blockedKey)) {
            data.remove(blockedKey);
            player.sendRichMessage("<color:#cbc3e3>Trade requests <color:#a6e8bc>enabled");
        } else {
            data.set(blockedKey, PersistentDataType.BOOLEAN, true);
            player.sendRichMessage("<color:#cbc3e3>Trade requests <color:#ff9eb1>disabled");
        }
    }

    private boolean canTrade(Player self, Player other) {
        if (self.equals(other)) {
            self.sendRichMessage("<color:#ff9eb1>You can't trade with yourself.");
        } else if (sessions.containsKey(self.getUniqueId()) || sessions.containsKey(other.getUniqueId())) {
            self.sendRichMessage("<color:#ff9eb1>One of you is already trading.");
        } else if (!near(self, other)) {
            self.sendRichMessage("<color:#ff9eb1>You need to be within " + (int) maxDistance + " blocks of each other.");
        } else {
            return true;
        }
        return false;
    }

    private boolean near(Player a, Player b) {
        if (maxDistance <= 0) return true;
        return a.getWorld().equals(b.getWorld()) && a.getLocation().distanceSquared(b.getLocation()) <= maxDistance * maxDistance;
    }

    /** Hands back items from a trade that was interrupted by a crash. */
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        List<byte[]> items = escrow.takePending(player.getUniqueId());
        if (items.isEmpty()) return;
        for (byte[] bytes : items) {
            player.getInventory().addItem(ItemStack.deserializeBytes(bytes)).values()
                    .forEach(left -> player.getWorld().dropItemNaturally(player.getLocation(), left));
        }
        player.sendRichMessage("<color:#ffe6a0>Your items from an interrupted trade were returned.");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1) {
            List<String> options = new java.util.ArrayList<>(List.of("accept", "deny", "toggle"));
            Bukkit.getOnlinePlayers().forEach(p -> options.add(p.getName()));
            return options.stream().filter(o -> o.toLowerCase().startsWith(args[0].toLowerCase())).toList();
        }
        return args.length == 2 ? null : List.of(); // null = online player names
    }
}
