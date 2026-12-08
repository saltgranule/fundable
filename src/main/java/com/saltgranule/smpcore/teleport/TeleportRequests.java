package com.saltgranule.smpcore.teleport;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** /tpa, /tpahere, /tpaccept, /tpdeny, /tptoggle. Requests use the same clickable [Accept] [Deny] as /trade. */
public final class TeleportRequests implements TabExecutor, Listener {

    /** here = the requester wants the target to come to them (/tpahere). */
    private record Request(boolean here, long expiry) { }

    private final NamespacedKey blockedKey;
    private final Teleporter teleporter;
    private final long timeoutMs;
    private final Map<UUID, LinkedHashMap<UUID, Request>> requests = new HashMap<>(); // target → (requester → request), oldest first

    public TeleportRequests(JavaPlugin plugin, Teleporter teleporter) {
        this.teleporter = teleporter;
        this.blockedKey = new NamespacedKey(plugin, "tpa_blocked");
        this.timeoutMs = plugin.getConfig().getLong("teleport.request-timeout-seconds", 60) * 1000;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendRichMessage("<color:#ff6e6e>Only players can teleport.");
            return true;
        }
        String name = args.length > 0 ? args[0] : null;
        switch (command.getName()) {
            case "tpa", "tpahere" -> {
                if (name == null) player.sendRichMessage("<color:#ff6e6e>Usage: /" + command.getName() + " <player>");
                else request(player, name, command.getName().equals("tpahere"));
            }
            case "tpaccept" -> accept(player, name);
            case "tpdeny" -> deny(player, name);
            case "tptoggle" -> toggle(player);
        }
        return true;
    }

    private void request(Player from, String targetName, boolean here) {
        Player to = Bukkit.getPlayerExact(targetName);
        if (to == null) {
            from.sendRichMessage("<color:#ff6e6e><name> isn't online.", Placeholder.unparsed("name", targetName));
            return;
        }
        if (to.equals(from)) {
            from.sendRichMessage("<color:#ff6e6e>You can't teleport to yourself.");
            return;
        }
        if (to.getPersistentDataContainer().has(blockedKey)) {
            from.sendRichMessage("<color:#ff6e6e><name> isn't accepting teleport requests.", Placeholder.unparsed("name", to.getName()));
            return;
        }
        var pending = requests.computeIfAbsent(to.getUniqueId(), k -> new LinkedHashMap<>());
        pending.remove(from.getUniqueId()); // a repeat request moves to the end, so a bare /tpaccept picks it
        pending.put(from.getUniqueId(), new Request(here, System.currentTimeMillis() + timeoutMs));
        from.sendRichMessage("<color:#ececec>Teleport request sent to <white><name></white>.", Placeholder.unparsed("name", to.getName()));
        // Placeholders aren't filled inside click commands, so the name goes in directly (player names can't contain ' or <).
        to.sendRichMessage("<color:#ffcf9e><name> " + (here ? "wants you to teleport to them. " : "wants to teleport to you. ")
                        + "<color:#6fdc8c><bold><click:run_command:'/tpaccept " + from.getName() + "'><hover:show_text:'Accept'>[Accept]</hover></click></bold></color> "
                        + "<color:#ff6e6e><bold><click:run_command:'/tpdeny " + from.getName() + "'><hover:show_text:'Deny'>[Deny]</hover></click></bold></color>",
                Placeholder.unparsed("name", from.getName()));
    }

    /** The named requester, or the newest request when no name is given. Expired requests are dropped. */
    private Player requester(Player to, String fromName) {
        var pending = requests.get(to.getUniqueId());
        if (pending == null) return null;
        long now = System.currentTimeMillis();
        pending.values().removeIf(r -> r.expiry() < now);
        if (fromName != null) {
            Player from = Bukkit.getPlayerExact(fromName);
            return from != null && pending.containsKey(from.getUniqueId()) ? from : null;
        }
        return pending.isEmpty() ? null : Bukkit.getPlayer(pending.sequencedKeySet().getLast());
    }

    private void accept(Player to, String fromName) {
        Player from = requester(to, fromName);
        if (from == null) {
            to.sendRichMessage("<color:#ff6e6e>No teleport request" + (fromName == null ? "" : " from that player") + " (they expire after " + timeoutMs / 1000 + "s).");
            return;
        }
        Request r = requests.get(to.getUniqueId()).remove(from.getUniqueId());
        Player mover = r.here() ? to : from;
        Player dest = r.here() ? from : to;
        dest.sendRichMessage("<color:#6fdc8c><white><name></white> is teleporting to you.", Placeholder.unparsed("name", mover.getName()));
        // The destination is read when the warmup ends, so the mover lands where dest is by then.
        teleporter.teleport(mover, () -> dest.isOnline() ? dest.getLocation() : null,
                () -> mover.sendRichMessage("<color:#6fdc8c>Teleported to <white><name></white>.", Placeholder.unparsed("name", dest.getName())));
    }

    private void deny(Player to, String fromName) {
        Player from = requester(to, fromName);
        if (from == null) {
            to.sendRichMessage("<color:#ff6e6e>No teleport request" + (fromName == null ? "" : " from that player") + ".");
            return;
        }
        requests.get(to.getUniqueId()).remove(from.getUniqueId());
        to.sendRichMessage("<color:#ececec>Teleport request denied.");
        from.sendRichMessage("<color:#ff6e6e><name> denied your teleport request.", Placeholder.unparsed("name", to.getName()));
    }

    private void toggle(Player player) {
        var data = player.getPersistentDataContainer();
        if (data.has(blockedKey)) {
            data.remove(blockedKey);
            player.sendRichMessage("<color:#ececec>Teleport requests <color:#6fdc8c>enabled");
        } else {
            data.set(blockedKey, PersistentDataType.BOOLEAN, true);
            player.sendRichMessage("<color:#ececec>Teleport requests <color:#ff6e6e>disabled");
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        requests.remove(id);
        requests.values().forEach(m -> m.remove(id));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        return args.length == 1 && !command.getName().equals("tptoggle") ? null : List.of(); // null = online player names
    }
}
