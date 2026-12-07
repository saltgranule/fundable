package com.saltgranule.smpcore.claims;

import com.saltgranule.smpcore.claims.ClaimStore.Claim;
import com.saltgranule.smpcore.claims.ClaimStore.Pos;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;

/** /claim opens the chunk map; the subcommands are shortcuts that act on the chunk you're standing in. */
public final class ClaimCommands implements TabExecutor {

    private static final List<String> SUBCOMMANDS = List.of("here", "unclaim", "add", "remove", "info", "show");

    private final ClaimStore store;
    private final ClaimMenus menus;
    private final ClaimBorders borders;

    public ClaimCommands(ClaimStore store, ClaimMenus menus, ClaimBorders borders) {
        this.store = store;
        this.menus = menus;
        this.borders = borders;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendRichMessage("<color:#ff6e6e>Only players can claim land.");
            return true;
        }
        var chunk = player.getChunk();
        Pos here = new Pos(chunk.getWorld().getName(), chunk.getX(), chunk.getZ());
        String sub = args.length == 0 ? "" : args[0].toLowerCase();
        switch (sub) {
            case "" -> menus.map(player);
            case "here" -> menus.claim(player, here);
            case "unclaim" -> menus.unclaim(player, here);
            case "add", "remove" -> {
                Claim claim = store.at(here);
                if (args.length < 2) {
                    player.sendRichMessage("<color:#ff6e6e>Usage: /claim " + sub + " <player>");
                } else if (claim == null || !claim.owner.equals(player.getUniqueId())) {
                    player.sendRichMessage("<color:#ff6e6e>Stand in one of your claims, or use the Members button in /claim.");
                } else {
                    OfflinePlayer target = Bukkit.getOfflinePlayerIfCached(args[1]);
                    if (target == null) player.sendRichMessage("<color:#ff6e6e><name> has never joined.", Placeholder.unparsed("name", args[1]));
                    else menus.member(player, claim, target, sub.equals("add"));
                }
            }
            case "info" -> info(player, here);
            case "show" -> borders.show(player);
            default -> player.sendRichMessage("<color:#ff6e6e>Usage: /claim [here | unclaim | add <player> | remove <player> | info | show]");
        }
        return true;
    }

    private void info(Player player, Pos here) {
        Claim claim = store.at(here);
        if (claim == null) {
            player.sendRichMessage("<color:#ececec>This chunk is <white>wild</white>.");
        } else {
            String owner = Bukkit.getOfflinePlayer(claim.owner).getName();
            var members = store.members(claim).stream().map(m -> Bukkit.getOfflinePlayer(m).getName()).toList();
            player.sendRichMessage("<color:#ffa95e><bold>" + claim.name + "</bold> <color:#ececec>owned by <white><owner></white>, "
                            + store.size(claim) + " chunks. Your role: <white>" + store.role(claim, player.getUniqueId()).name().toLowerCase() + "</white>",
                    Placeholder.unparsed("owner", owner == null ? "?" : owner));
            if (!members.isEmpty()) {
                player.sendRichMessage("<color:#ececec>Members: <white><list>", Placeholder.unparsed("list", String.join(", ", members)));
            }
        }
        player.sendRichMessage("<color:#ececec>You have <white>" + store.claims(player.getUniqueId()).size() + "</white> claims and <white>"
                + store.chunksLeft(player.getUniqueId()) + "</white> chunks left.");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1) return SUBCOMMANDS.stream().filter(s -> s.startsWith(args[0].toLowerCase())).toList();
        return args.length == 2 && (args[0].equalsIgnoreCase("add") || args[0].equalsIgnoreCase("remove")) ? null : List.of();
    }
}
