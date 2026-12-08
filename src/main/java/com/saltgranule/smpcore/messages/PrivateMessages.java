package com.saltgranule.smpcore.messages;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** /msg and /r. Private, so never relayed to Discord. */
public final class PrivateMessages implements TabExecutor, Listener {

    private final Map<UUID, UUID> replyTo = new HashMap<>();

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendRichMessage("<color:#ff6e6e>Only players can message.");
            return true;
        }
        Player to;
        String text;
        if (command.getName().equals("r")) {
            UUID last = replyTo.get(player.getUniqueId());
            to = last == null ? null : Bukkit.getPlayer(last);
            if (args.length == 0) {
                player.sendRichMessage("<color:#ff6e6e>Usage: /r <message>");
                return true;
            }
            if (to == null) {
                player.sendRichMessage("<color:#ff6e6e>Nobody to reply to.");
                return true;
            }
            text = String.join(" ", args);
        } else {
            if (args.length < 2) {
                player.sendRichMessage("<color:#ff6e6e>Usage: /msg <player> <message>");
                return true;
            }
            to = Bukkit.getPlayerExact(args[0]);
            if (to == null) {
                player.sendRichMessage("<color:#ff6e6e><name> isn't online.", Placeholder.unparsed("name", args[0]));
                return true;
            }
            text = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
        }
        if (to.equals(player)) {
            player.sendRichMessage("<color:#ff6e6e>You can't message yourself.");
            return true;
        }
        player.sendRichMessage("<color:#b5b5b5>To <color:#ffffff><name><color:#b5b5b5>: <color:#ececec><text>",
                Placeholder.unparsed("name", to.getName()), Placeholder.unparsed("text", text));
        to.sendRichMessage("<color:#b5b5b5>From <color:#ffffff><name><color:#b5b5b5>: <color:#ececec><text>",
                Placeholder.unparsed("name", player.getName()), Placeholder.unparsed("text", text));
        to.playSound(to.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.5f, 1.6f);
        replyTo.put(player.getUniqueId(), to.getUniqueId());
        replyTo.put(to.getUniqueId(), player.getUniqueId());
        return true;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        replyTo.remove(event.getPlayer().getUniqueId());
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        return args.length == 1 && command.getName().equals("msg") ? null : List.of(); // null = online player names
    }
}
