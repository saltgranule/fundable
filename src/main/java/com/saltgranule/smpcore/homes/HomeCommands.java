package com.saltgranule.smpcore.homes;

import com.saltgranule.smpcore.gui.Icons;
import com.saltgranule.smpcore.gui.Menu;
import com.saltgranule.smpcore.homes.HomeStore.Home;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.regex.Pattern;

/** /sethome [name], /home [name], /homes, /delhome [name]. */
public final class HomeCommands implements TabExecutor {

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_-]{1,16}");

    private final HomeStore store;
    private final int max;
    private final java.util.function.Predicate<Player> canSetHere;
    private final com.saltgranule.smpcore.teleport.Teleporter teleporter;

    public HomeCommands(HomeStore store, int max, java.util.function.Predicate<Player> canSetHere, com.saltgranule.smpcore.teleport.Teleporter teleporter) {
        this.teleporter = teleporter;
        this.canSetHere = canSetHere;
        this.store = store;
        this.max = max;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendRichMessage("<color:#ff6e6e>Only players have homes.");
            return true;
        }
        String name = args.length > 0 ? args[0] : null;
        switch (command.getName()) {
            case "sethome" -> setHome(player, name == null ? "home" : name);
            case "home" -> home(player, name);
            case "homes" -> openList(player);
            case "delhome" -> delete(player, name == null ? "home" : name);
            default -> { }
        }
        return true;
    }

    private void setHome(Player player, String name) {
        if (!NAME.matcher(name).matches()) {
            player.sendRichMessage("<color:#ff6e6e>Home names are 1-16 letters, numbers, _ or -.");
            return;
        }
        if (!canSetHere.test(player)) {
            player.sendRichMessage("<color:#ff6e6e>You can't set a home in this claim.");
            return;
        }
        Location l = player.getLocation();
        var result = store.set(player.getUniqueId(), new Home(name, l.getWorld().getName(), l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch()), max);
        switch (result) {
            case LIMIT -> player.sendRichMessage("<color:#ff6e6e>You have " + max + " homes already. Delete one with <white>/delhome <name></white>.");
            case MOVED -> player.sendRichMessage("<color:#6fdc8c>Home <white><name></white> moved here.", Placeholder.unparsed("name", name));
            case CREATED -> player.sendRichMessage("<color:#6fdc8c>Home <white><name></white> set.", Placeholder.unparsed("name", name));
        }
    }

    private void home(Player player, String name) {
        List<Home> homes = store.homes(player.getUniqueId());
        if (homes.isEmpty()) {
            player.sendRichMessage("<color:#ff6e6e>You have no homes yet. Set one with <white>/sethome</white>.");
            return;
        }
        Home home = name != null ? store.get(player.getUniqueId(), name)
                : homes.size() == 1 ? homes.getFirst() : store.get(player.getUniqueId(), "home");
        if (home == null) {
            if (name == null) openList(player);
            else player.sendRichMessage("<color:#ff6e6e>No home called <white><name></white>.", Placeholder.unparsed("name", name));
            return;
        }
        teleport(player, home);
    }

    private void delete(Player player, String name) {
        if (store.delete(player.getUniqueId(), name)) {
            player.sendRichMessage("<color:#6fdc8c>Home <white><name></white> deleted.", Placeholder.unparsed("name", name));
        } else {
            player.sendRichMessage("<color:#ff6e6e>No home called <white><name></white>.", Placeholder.unparsed("name", name));
        }
    }

    private void openList(Player player) {
        List<Home> homes = store.homes(player.getUniqueId());
        Menu menu = new Menu(3, "Your homes (" + homes.size() + "/" + max + ")");
        for (int i = 0; i < homes.size() && i < 18; i++) {
            Home h = homes.get(i);
            menu.button(i, Icons.named(Material.RED_BED, "<color:#ffa95e>" + h.name(),
                    "<color:#ececec>" + h.world() + " <white>" + (int) h.x() + ", " + (int) h.y() + ", " + (int) h.z(),
                    "", "<color:#ffcf9e>Click to teleport", "<color:#b5b5b5>Delete: /delhome " + h.name()), p -> teleport(p, h));
        }
        if (homes.isEmpty()) menu.button(13, Icons.named(Material.PAPER, "<color:#ececec>No homes yet", "<color:#b5b5b5>Set one with /sethome [name]"), null);
        menu.open(player);
    }

    private void teleport(Player player, Home home) {
        var world = Bukkit.getWorld(home.world());
        if (world == null) {
            player.sendRichMessage("<color:#ff6e6e>That home's world isn't loaded.");
            return;
        }
        teleporter.teleport(player, () -> new Location(world, home.x(), home.y(), home.z(), home.yaw(), home.pitch()),
                () -> player.sendRichMessage("<color:#ececec>Teleported to <color:#ffa95e><name></color>.", Placeholder.unparsed("name", home.name())));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player) || args.length != 1 || command.getName().equals("homes")) return List.of();
        return store.homes(player.getUniqueId()).stream().map(Home::name)
                .filter(n -> n.toLowerCase().startsWith(args[0].toLowerCase())).toList();
    }
}
