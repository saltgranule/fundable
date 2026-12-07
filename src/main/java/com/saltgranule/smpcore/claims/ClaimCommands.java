package com.saltgranule.smpcore.claims;

import com.saltgranule.smpcore.claims.ClaimStore.Claim;
import com.saltgranule.smpcore.claims.ClaimStore.Pos;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;

/** /claim [unclaim | add <player> | remove <player> | info]. Everything acts on the chunk you're standing in. */
public final class ClaimCommands implements TabExecutor {

    private final ClaimStore store;
    private final int spawnRadius;

    public ClaimCommands(ClaimStore store, int spawnRadius) {
        this.store = store;
        this.spawnRadius = spawnRadius;
    }

    static Pos pos(Chunk chunk) {
        return new Pos(chunk.getWorld().getName(), chunk.getX(), chunk.getZ());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendRichMessage("<color:#ff6e6e>Only players can claim land.");
            return true;
        }
        Pos here = pos(player.getChunk());
        String sub = args.length == 0 ? "" : args[0].toLowerCase();
        switch (sub) {
            case "" -> claim(player, here);
            case "unclaim" -> unclaim(player, here);
            case "add", "remove" -> {
                if (args.length < 2) player.sendRichMessage("<color:#ff6e6e>Usage: /claim " + sub + " <player>");
                else member(player, here, args[1], sub.equals("add"));
            }
            case "info" -> info(player, here);
            default -> player.sendRichMessage("<color:#ff6e6e>Usage: /claim [unclaim | add <player> | remove <player> | info]");
        }
        return true;
    }

    private void claim(Player player, Pos here) {
        var spawn = Bukkit.getWorlds().getFirst().getSpawnLocation();
        if (here.world().equals(spawn.getWorld().getName())
                && Math.max(Math.abs(here.x() - (spawn.getBlockX() >> 4)), Math.abs(here.z() - (spawn.getBlockZ() >> 4))) < spawnRadius) {
            player.sendRichMessage("<color:#ff6e6e>You can't claim this close to spawn.");
            return;
        }
        UUID id = player.getUniqueId();
        String message = switch (store.claim(id, here)) {
            case CLAIMED -> "<color:#6fdc8c>Claimed this chunk as <white>" + store.at(here).name + "</white>.";
            case EXTENDED -> "<color:#6fdc8c>Added this chunk to <white>" + store.at(here).name + "</white>.";
            case TAKEN -> store.at(here).owner.equals(id) ? "<color:#ff6e6e>You already own this chunk." : "<color:#ff6e6e>This chunk is already claimed.";
            case NO_CHUNKS -> "<color:#ff6e6e>You have no chunks left. Unclaim one first.";
            case MAX_CLAIMS -> "<color:#ff6e6e>You already have " + store.claims(id).size()
                    + " claims. New chunks must touch one of them.";
            case TOO_CLOSE -> "<color:#ff6e6e>Too close to someone else's claim.";
            default -> throw new IllegalStateException();
        };
        player.sendRichMessage(message + " <color:#b5b5b5>(" + store.chunksLeft(id) + " chunks left)");
    }

    private void unclaim(Player player, Pos here) {
        UUID id = player.getUniqueId();
        Claim claim = store.at(here);
        String message = switch (store.unclaim(id, here)) {
            case NOT_YOURS -> "<color:#ff6e6e>You don't own this chunk.";
            case SPLITS -> "<color:#ff6e6e>Unclaiming this chunk would split <white>" + claim.name + "</white> in two.";
            case UNCLAIMED -> "<color:#6fdc8c>Unclaimed this chunk.";
            case REMOVED -> "<color:#6fdc8c>Unclaimed this chunk. <white>" + claim.name + "</white> is gone.";
            default -> throw new IllegalStateException();
        };
        player.sendRichMessage(message + " <color:#b5b5b5>(" + store.chunksLeft(id) + " chunks left)");
    }

    private void member(Player player, Pos here, String name, boolean add) {
        Claim claim = store.at(here);
        if (claim == null || !claim.owner.equals(player.getUniqueId())) {
            player.sendRichMessage("<color:#ff6e6e>Stand in one of your claims to " + (add ? "add" : "remove") + " members.");
            return;
        }
        OfflinePlayer target = Bukkit.getOfflinePlayerIfCached(name);
        if (target == null) {
            player.sendRichMessage("<color:#ff6e6e><name> has never joined.", Placeholder.unparsed("name", name));
            return;
        }
        if (!store.setMember(claim, target.getUniqueId(), add)) {
            player.sendRichMessage("<color:#ff6e6e><name> " + (add ? "is already a member" : "isn't a member") + " of " + claim.name + ".",
                    Placeholder.unparsed("name", target.getName()));
            return;
        }
        player.sendRichMessage("<color:#6fdc8c>" + (add ? "Added <white><name></white> to " : "Removed <white><name></white> from ") + claim.name + ".",
                Placeholder.unparsed("name", target.getName()));
        if (target.getPlayer() != null) {
            target.getPlayer().sendRichMessage("<color:#ececec>" + (add ? "You're now a member of " : "You're no longer a member of ")
                    + "<white><owner></white>'s " + claim.name + ".", Placeholder.unparsed("owner", player.getName()));
        }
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
        var mine = store.claims(player.getUniqueId());
        player.sendRichMessage("<color:#ececec>You have <white>" + mine.size() + "</white> claims and <white>"
                + store.chunksLeft(player.getUniqueId()) + "</white> chunks left.");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1) return List.of("unclaim", "add", "remove", "info").stream().filter(s -> s.startsWith(args[0].toLowerCase())).toList();
        return args.length == 2 && (args[0].equalsIgnoreCase("add") || args[0].equalsIgnoreCase("remove")) ? null : List.of();
    }
}
