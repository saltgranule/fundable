package com.saltgranule.smpcore.warps;

import com.saltgranule.smpcore.economy.Money;
import com.saltgranule.smpcore.gui.Icons;
import com.saltgranule.smpcore.gui.Menu;
import com.saltgranule.smpcore.warps.WarpStore.Warp;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** /pwarp: browse, create (held item = icon), delete, feature, or teleport by name. */
public final class WarpCommands implements TabExecutor {

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_-]{1,20}");
    private static final int PAGE_SIZE = 36; // rows 2-5; the top row is for featured warps

    private final WarpStore store;
    private final java.util.function.Predicate<Player> canSetHere;
    private final com.saltgranule.smpcore.teleport.Teleporter teleporter;

    public WarpCommands(WarpStore store, java.util.function.Predicate<Player> canSetHere, com.saltgranule.smpcore.teleport.Teleporter teleporter) {
        this.teleporter = teleporter;
        this.canSetHere = canSetHere;
        this.store = store;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendRichMessage("<color:#ff6e6e>Only players can use warps.");
            return true;
        }
        if (args.length == 0) {
            openList(player, 0);
            return true;
        }
        switch (args[0].toLowerCase()) {
            case "create" -> {
                if (args.length != 2) usage(player);
                else create(player, args[1]);
            }
            case "delete" -> {
                if (args.length != 2) usage(player);
                else if (store.delete(args[1], player.getUniqueId(), player.hasPermission("smpcore.admin")) == WarpStore.Result.OK)
                    player.sendRichMessage("<color:#6fdc8c>Warp deleted.");
                else player.sendRichMessage("<color:#ff6e6e>You don't own a warp with that name.");
            }
            case "feature" -> {
                if (args.length != 2) usage(player);
                else feature(player, args[1]);
            }
            default -> {
                Warp w = store.get(args[0]);
                if (w == null) player.sendRichMessage("<color:#ff6e6e>No warp called <white><name></white>.", Placeholder.unparsed("name", args[0]));
                else teleport(player, w);
            }
        }
        return true;
    }

    private void usage(Player player) {
        player.sendRichMessage("<color:#ff6e6e>Usage: /pwarp [name] | create <name> | delete <name> | feature <name>");
    }

    private void create(Player player, String name) {
        if (!NAME.matcher(name).matches() || List.of("create", "delete", "feature").contains(name.toLowerCase())) {
            player.sendRichMessage("<color:#ff6e6e>Warp names are 1-20 letters, numbers, _ or -.");
            return;
        }
        if (!canSetHere.test(player)) {
            player.sendRichMessage("<color:#ff6e6e>You can't make a warp in this claim.");
            return;
        }
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand.isEmpty() || !hand.getType().isItem()) {
            player.sendRichMessage("<color:#ff6e6e>Hold the item you want as the warp's icon.");
            return;
        }
        Location l = player.getLocation();
        var warp = new Warp(name, player.getUniqueId(), player.getName(), hand.getType().name(), l.getWorld().getName(),
                l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch(), System.currentTimeMillis(), 0, 0);
        var s = store.settings();
        switch (store.create(warp)) {
            case OK -> player.sendRichMessage("<color:#6fdc8c>Warp <white><name></white> created for <color:#ffa95e>" + Money.format(s.createFee())
                    + "</color>. Feature it at the top of /pwarp with <white>/pwarp feature <name></white>.", Placeholder.unparsed("name", name));
            case TAKEN -> player.sendRichMessage("<color:#ff6e6e>That name is taken.");
            case LIMIT -> player.sendRichMessage("<color:#ff6e6e>You can own " + s.maxPerPlayer() + " warps. Delete one first.");
            case NO_MONEY -> player.sendRichMessage("<color:#ff6e6e>Creating a warp costs " + Money.format(s.createFee()) + ".");
            default -> { }
        }
    }

    private void feature(Player player, String name) {
        var s = store.settings();
        switch (store.feature(name, player.getUniqueId(), System.currentTimeMillis())) {
            case OK -> player.sendRichMessage("<color:#6fdc8c>Your warp is featured for " + days(s.featuredMs()) + " more days.");
            case NOT_FOUND -> player.sendRichMessage("<color:#ff6e6e>You don't own a warp with that name.");
            case FULL -> player.sendRichMessage("<color:#ff6e6e>All featured spots are taken. Try again when one runs out.");
            case NO_MONEY -> player.sendRichMessage("<color:#ff6e6e>A featured spot costs " + Money.format(s.featuredPrice()) + ".");
            default -> { }
        }
    }

    private void openList(Player player, int page) {
        long now = System.currentTimeMillis();
        var s = store.settings();
        List<Warp> all = store.list(now);
        List<Warp> featured = all.stream().filter(w -> w.featured(now)).limit(9).toList();
        List<Warp> normal = all.stream().filter(w -> !w.featured(now)).toList();
        int pages = Math.max(1, (normal.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        Menu menu = new Menu(6, "Player warps (" + (page + 1) + "/" + pages + ")");

        for (int i = 0; i < Math.min(9, s.featuredSlots()); i++) {
            if (i < featured.size()) {
                Warp w = featured.get(i);
                menu.button(i, icon(w, true), p -> teleport(p, w));
            }
            else menu.button(i, Icons.named(Material.LIGHT_GRAY_STAINED_GLASS_PANE, "<color:#ffcf9e>Featured spot free",
                    "<color:#ececec>Put your warp up here for", "<color:#ffa95e>" + Money.format(s.featuredPrice()) + " <color:#ececec>/ " + days(s.featuredMs()) + " days",
                    "", "<color:#b5b5b5>/pwarp feature <name>"), null);
        }
        for (int i = 0; i < PAGE_SIZE && page * PAGE_SIZE + i < normal.size(); i++) {
            Warp w = normal.get(page * PAGE_SIZE + i);
            menu.button(9 + i, icon(w, false), p -> teleport(p, w));
        }
        for (int slot = 45; slot < 54; slot++) menu.button(slot, Icons.filler(), null);
        if (page > 0) menu.button(48, Icons.named(Material.PAPER, "<color:#ffcf9e>Previous page"), p -> openList(p, page - 1));
        menu.button(49, Icons.named(Material.OAK_SIGN, "<color:#ffa95e>Make your own warp",
                "<color:#ececec>Hold the item you want as its icon:",
                "<white>/pwarp create <name>",
                "<color:#ececec>Costs <color:#ffa95e>" + Money.format(s.createFee()) + "<color:#ececec>, up to " + s.maxPerPlayer() + " per player"), null);
        if (page + 1 < pages) menu.button(50, Icons.named(Material.PAPER, "<color:#ffcf9e>Next page"), p -> openList(p, page + 1));
        menu.open(player);
    }

    private ItemStack icon(Warp w, boolean featured) {
        Material material = Material.matchMaterial(w.icon());
        ItemStack icon = Icons.named(material == null || !material.isItem() ? Material.ENDER_PEARL : material,
                "<color:#ffa95e>" + w.name(),
                "<color:#ececec>By <white>" + w.ownerName(),
                "<color:#ececec>Visits: <white>" + w.visits(),
                "",
                "<color:#ffcf9e>Click to teleport");
        if (featured) icon.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
        return icon;
    }

    private void teleport(Player player, Warp w) {
        var world = Bukkit.getWorld(w.world());
        if (world == null) {
            player.sendRichMessage("<color:#ff6e6e>That warp's world isn't loaded.");
            return;
        }
        teleporter.teleport(player, () -> new Location(world, w.x(), w.y(), w.z(), w.yaw(), w.pitch()), () -> {
            store.visit(w.name(), player.getUniqueId());
            player.sendRichMessage("<color:#ececec>Warped to <color:#ffa95e><name></color>.", Placeholder.unparsed("name", w.name()));
            Player owner = Bukkit.getPlayer(w.owner());
            if (owner != null && owner != player) owner.playSound(owner.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.8f, 1.4f); // a doorbell: someone visited your warp
        });
    }

    private static long days(long ms) {
        return Math.max(1, ms / 86_400_000L);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) return List.of();
        if (args.length == 1) {
            return Stream.concat(Stream.of("create", "delete", "feature"), store.list(System.currentTimeMillis()).stream().map(Warp::name))
                    .filter(n -> n.toLowerCase().startsWith(args[0].toLowerCase())).toList();
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("delete") || args[0].equalsIgnoreCase("feature"))) {
            return store.owned(player.getUniqueId()).stream().map(Warp::name).toList();
        }
        return List.of();
    }
}
