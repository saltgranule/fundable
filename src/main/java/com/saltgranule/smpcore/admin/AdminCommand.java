package com.saltgranule.smpcore.admin;

import com.saltgranule.smpcore.economy.EconomyService;
import com.saltgranule.smpcore.economy.Money;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.plugin.Plugin;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * /admin: every admin tool under one command and one permission (smpcore.admin). Each feature adds its own area
 * ("/admin kit ...") at startup; handlers get the full arguments, so args[0] is the area and args[1] the action.
 */
public final class AdminCommand implements TabExecutor {

    public interface Handler { void run(CommandSender sender, String[] args); }

    /** Suggestions for the last argument; null means online player names. */
    public interface Completer { List<String> complete(String[] args); }

    private record Area(String usage, Handler run, Completer tab) { }

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("MMM d HH:mm", Locale.US).withZone(ZoneId.systemDefault());
    private final Map<String, Area> areas = new TreeMap<>();
    private final Plugin plugin;
    private final EconomyService economy;

    public AdminCommand(Plugin plugin, EconomyService economy) {
        this.plugin = plugin;
        this.economy = economy;
        add("log", "log <player> [count]", this::log, a -> a.length == 2 ? null : List.of());
    }

    public void add(String area, String usage, Handler run, Completer tab) {
        areas.put(area, new Area(usage, run, tab));
    }

    /** A player who has joined before, online or not; tells the sender and returns null if there's none. */
    public UUID player(CommandSender sender, String[] args, int index) {
        var account = args.length > index ? economy.find(args[index]) : java.util.Optional.<EconomyService.Account>empty();
        if (account.isEmpty()) sender.sendRichMessage(args.length > index
                ? "<color:#ff6e6e>No player named <name> has joined this server." : "<color:#ff6e6e>Name a player.",
                Placeholder.unparsed("name", args.length > index ? args[index] : ""));
        return account.map(EconomyService.Account::id).orElse(null);
    }

    public static void usage(CommandSender sender, String usage) {
        sender.sendRichMessage("<color:#ff6e6e>Usage: /admin <usage>", Placeholder.unparsed("usage", usage));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Area area = args.length == 0 ? null : areas.get(args[0].toLowerCase(Locale.ROOT));
        if (area == null) {
            sender.sendRichMessage("<color:#ffa95e><bold>Admin commands");
            areas.values().forEach(a -> sender.sendRichMessage("<color:#ffcf9e>/admin <usage>", Placeholder.unparsed("usage", a.usage())));
            return true;
        }
        area.run().run(sender, args);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        String last = args[args.length - 1].toLowerCase(Locale.ROOT);
        Area area = areas.get(args[0].toLowerCase(Locale.ROOT));
        List<String> options = args.length == 1 ? List.copyOf(areas.keySet()) : area == null ? List.of() : area.tab().complete(args);
        return options == null ? null : options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(last)).toList();
    }

    /** /admin log: a player's latest money movements from the audit log, newest first. */
    private void log(CommandSender sender, String[] args) {
        UUID id = player(sender, args, 1);
        if (id == null) return;
        int count;
        try {
            count = args.length > 2 ? Integer.parseInt(args[2]) : 20;
        } catch (NumberFormatException e) {
            count = 0;
        }
        if (count < 1 || count > 100) {
            sender.sendRichMessage("<color:#ff6e6e>Count must be 1 to 100.");
            return;
        }
        String name = args[1];
        economy.history(id, count, rows -> Bukkit.getScheduler().runTask(plugin, () -> {
            sender.sendRichMessage("<color:#ffa95e><bold>Money log: <name></bold> <color:#b5b5b5>(newest first)", Placeholder.unparsed("name", name));
            if (rows.isEmpty()) sender.sendRichMessage("<color:#b5b5b5>Nothing yet.");
            for (var r : rows) {
                boolean in = id.equals(r.to());
                UUID other = in ? r.from() : r.to();
                String with = other == null ? "" : (in ? "from " : "to ") + java.util.Objects.requireNonNullElse(economy.name(other), "unknown");
                String sign = r.type().equals("set") ? "#ffffff>set to " : in ? "#6fdc8c>+" : "#ff6e6e>-";
                sender.sendRichMessage("<color:#b5b5b5><time></color> <color:" + sign + "<amount></color> <color:#ececec><with></color> <color:#b5b5b5><note>",
                        Placeholder.unparsed("time", TIME.format(Instant.ofEpochMilli(r.time()))),
                        Placeholder.unparsed("amount", Money.format(r.amount())),
                        Placeholder.unparsed("with", with),
                        Placeholder.unparsed("note", r.note() == null ? r.type() : r.note()));
            }
        }));
    }
}
