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

    private static final List<String> SUBCOMMANDS = List.of("here", "unclaim", "add", "remove", "rename", "info", "show");

    private final ClaimStore store;
    private final ClaimMenus menus;
    private final ClaimBorders borders;
    private final long expiryMs;

    public ClaimCommands(ClaimStore store, ClaimMenus menus, ClaimBorders borders, long expiryMs) {
        this.expiryMs = expiryMs;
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
            case "rename" -> {
                Claim claim = store.at(here);
                if (args.length < 2) player.sendRichMessage("<color:#ff6e6e>Usage: /claim rename <name>");
                else if (claim == null || !claim.owner.equals(player.getUniqueId())) player.sendRichMessage("<color:#ff6e6e>Stand in one of your claims to rename it.");
                else menus.rename(player, claim, String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)));
            }
            case "info" -> info(player, here);
            case "show" -> borders.show(player);
            case "admin" -> {
                if (player.hasPermission("smpcore.claims.admin")) admin(player, here, args.length > 1 ? args[1].toLowerCase() : "", args.length > 2 ? args[2] : "0");
                else player.sendRichMessage("<color:#ff6e6e>You don't have permission.");
            }
            default -> player.sendRichMessage("<color:#ff6e6e>Usage: /claim [here | unclaim | add <player> | remove <player> | rename <name> | info | show]");
        }
        return true;
    }

    private void admin(Player player, Pos here, String action, String radiusArg) {
        Claim claim = store.at(here);
        switch (action) {
            case "spawn" -> {
                int radius;
                try {
                    radius = Integer.parseInt(radiusArg);
                } catch (NumberFormatException e) {
                    radius = -1;
                }
                if (radius < 0 || radius > 32) {
                    player.sendRichMessage("<color:#ff6e6e>Usage: /claim admin spawn [radius in chunks, 0-32]");
                    return;
                }
                int added = 0;
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (store.claim(ClaimStore.SERVER, new Pos(here.world(), here.x() + dx, here.z() + dz)) != ClaimStore.Result.TAKEN) added++;
                    }
                }
                player.sendRichMessage("<color:#6fdc8c>Added <white>" + added + "</white> chunks to the server's spawn claim.");
            }
            case "unclaim" -> player.sendRichMessage(store.forceUnclaim(here) == null ? "<color:#ff6e6e>This chunk is wild."
                    : "<color:#6fdc8c>Unclaimed this chunk from " + claim.name + ".");
            case "delete" -> {
                if (claim == null) {
                    player.sendRichMessage("<color:#ff6e6e>This chunk is wild.");
                    return;
                }
                store.delete(claim);
                player.sendRichMessage("<color:#6fdc8c>Deleted <white><owner></white>'s " + claim.name + ".", Placeholder.unparsed("owner", ClaimMenus.ownerName(claim)));
            }
            case "settings" -> {
                if (claim == null) player.sendRichMessage("<color:#ff6e6e>This chunk is wild.");
                else menus.settings(player, claim);
            }
            case "info" -> {
                info(player, here);
                if (claim != null && !claim.owner.equals(ClaimStore.SERVER)) {
                    var owner = Bukkit.getOfflinePlayer(claim.owner);
                    long left = owner.isOnline() ? expiryMs : owner.getLastSeen() + expiryMs - System.currentTimeMillis();
                    player.sendRichMessage("<color:#ececec>Expires in <white>" + Math.max(0, left / 86_400_000) + " days</white> unless the owner logs in.");
                }
            }
            default -> player.sendRichMessage("<color:#ff6e6e>Usage: /claim admin <spawn [radius] | unclaim | delete | settings | info>");
        }
    }

    private void info(Player player, Pos here) {
        Claim claim = store.at(here);
        if (claim == null) {
            player.sendRichMessage("<color:#ececec>This chunk is <white>wild</white>.");
        } else {
            String owner = ClaimMenus.ownerName(claim);
            var members = store.members(claim).stream().map(m -> Bukkit.getOfflinePlayer(m).getName()).toList();
            player.sendRichMessage("<color:#ffa95e><bold>" + claim.name + "</bold> <color:#ececec>owned by <white><owner></white>, "
                            + store.size(claim) + " chunks. Your role: <white>" + store.role(claim, player.getUniqueId()).name().toLowerCase() + "</white>",
                    Placeholder.unparsed("owner", owner));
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
        if (args.length == 2 && args[0].equalsIgnoreCase("admin") && sender.hasPermission("smpcore.claims.admin")) {
            return List.of("spawn", "unclaim", "delete", "settings", "info").stream().filter(s -> s.startsWith(args[1].toLowerCase())).toList();
        }
        return args.length == 2 && (args[0].equalsIgnoreCase("add") || args[0].equalsIgnoreCase("remove")) ? null : List.of();
    }
}
