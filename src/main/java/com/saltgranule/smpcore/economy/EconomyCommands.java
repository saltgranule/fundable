package com.saltgranule.smpcore.economy;

import com.saltgranule.smpcore.economy.EconomyService.Account;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** /balance, /pay, /baltop and /eco. */
public final class EconomyCommands implements TabExecutor {

    private static final int PAGE_SIZE = 10;
    private static final List<String> PERIODS = List.of("day", "week", "month", "all");
    private final Plugin plugin;
    private final EconomyService economy;
    private final com.saltgranule.smpcore.events.ServerEvent event;

    public EconomyCommands(Plugin plugin, EconomyService economy, com.saltgranule.smpcore.events.ServerEvent event) {
        this.event = event;
        this.plugin = plugin;
        this.economy = economy;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (command.getName()) {
            case "balance" -> balance(sender, args);
            case "pay" -> pay(sender, args);
            case "baltop" -> baltop(sender, args);
            case "eco" -> eco(sender, args);
            default -> { return false; }
        }
        return true;
    }

    private void balance(CommandSender sender, String[] args) {
        if (args.length == 0) {
            if (!(sender instanceof Player player)) {
                sender.sendRichMessage("<color:#ff6e6e>Usage: /balance <player>");
                return;
            }
            sender.sendRichMessage("<color:#ececec>Balance: <color:#ffa95e><amount>",
                    Placeholder.unparsed("amount", Money.format(economy.balance(player.getUniqueId()))));
            return;
        }
        account(sender, args[0]).ifPresent(a -> sender.sendRichMessage("<color:#ececec><name>'s balance: <color:#ffa95e><amount>",
                Placeholder.unparsed("name", a.name()), Placeholder.unparsed("amount", Money.format(a.balance()))));
    }

    private void pay(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendRichMessage("<color:#ff6e6e>Only players can pay.");
            return;
        }
        if (args.length != 2) {
            sender.sendRichMessage("<color:#ff6e6e>Usage: /pay <player> <amount>");
            return;
        }
        Optional<Account> target = account(sender, args[0]);
        Long amount = amount(sender, args[1]);
        if (target.isEmpty() || amount == null) return;
        if (amount == 0) {
            sender.sendRichMessage("<color:#ff6e6e>Amount must be more than 0.");
            return;
        }
        if (target.get().id().equals(player.getUniqueId())) {
            sender.sendRichMessage("<color:#ff6e6e>You can't pay yourself.");
            return;
        }
        if (!economy.transfer(player.getUniqueId(), target.get().id(), amount, "/pay")) {
            sender.sendRichMessage("<color:#ff6e6e>You don't have enough money.");
            return;
        }
        String formatted = Money.format(amount);
        sender.sendRichMessage("<color:#ececec>Sent <color:#ffa95e><amount></color> to <name>.",
                Placeholder.unparsed("amount", formatted), Placeholder.unparsed("name", target.get().name()));
        Player receiver = Bukkit.getPlayer(target.get().id());
        if (receiver != null) receiver.sendRichMessage("<color:#ececec>Received <color:#ffa95e><amount></color> from <name>.",
                Placeholder.unparsed("amount", formatted), Placeholder.unparsed("name", player.getName()));
    }

    private void baltop(CommandSender sender, String[] args) {
        int page;
        try {
            page = args.length == 0 ? 1 : Math.max(1, Integer.parseInt(args[0]));
        } catch (NumberFormatException e) {
            sender.sendRichMessage("<color:#ff6e6e>Usage: /baltop [page]");
            return;
        }
        List<Account> top = economy.top();
        int pages = Math.max(1, (top.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        page = Math.min(page, pages);
        sender.sendRichMessage("<color:#ffa95e><bold>Richest players</bold> <color:#ececec>(page <page>/<pages>)",
                Placeholder.unparsed("page", String.valueOf(page)), Placeholder.unparsed("pages", String.valueOf(pages)));
        int start = (page - 1) * PAGE_SIZE;
        for (int i = start; i < Math.min(start + PAGE_SIZE, top.size()); i++) {
            sender.sendRichMessage("<color:#ffcf9e>#<rank></color> <white><name></white> <color:#ececec>- <color:#ffa95e><amount>",
                    Placeholder.unparsed("rank", String.valueOf(i + 1)),
                    Placeholder.unparsed("name", top.get(i).name()),
                    Placeholder.unparsed("amount", Money.format(top.get(i).balance())));
        }
    }

    private void eco(CommandSender sender, String[] args) {
        if (args.length >= 2 && args[0].equalsIgnoreCase("admin") && args[1].equalsIgnoreCase("event")) {
            event(sender, java.util.Arrays.copyOfRange(args, 2, args.length));
            return;
        }
        if (args.length >= 1 && args[0].equalsIgnoreCase("stats")) {
            stats(sender, args.length == 2 ? args[1].toLowerCase() : "day");
            return;
        }
        String action = args.length == 3 ? args[0].toLowerCase() : "";
        if (!List.of("give", "take", "set").contains(action)) {
            sender.sendRichMessage("<color:#ff6e6e>Usage: /eco <give|take|set> <player> <amount>, /eco stats [day|week|month|all], or /eco admin event");
            return;
        }
        Optional<Account> target = account(sender, args[1]);
        Long amount = amount(sender, args[2]);
        if (target.isEmpty() || amount == null) return;
        UUID id = target.get().id();
        String reason = "/eco by " + sender.getName();
        boolean ok = switch (action) {
            case "give" -> economy.deposit(id, amount, reason);
            case "take" -> economy.withdraw(id, amount, reason);
            default -> economy.set(id, amount, reason);
        };
        if (!ok) {
            sender.sendRichMessage("<color:#ff6e6e>Failed: they don't have that much, or the amount is invalid.");
            return;
        }
        sender.sendRichMessage("<color:#ececec><name> now has <color:#ffa95e><amount>",
                Placeholder.unparsed("name", target.get().name()),
                Placeholder.unparsed("amount", Money.format(economy.balance(target.get().id()))));
    }

    private void stats(CommandSender sender, String period) {
        long day = 86_400_000L;
        Long length = switch (period) {
            case "day" -> day;
            case "week" -> 7 * day;
            case "month" -> 30 * day;
            case "all" -> 0L;
            default -> null;
        };
        if (length == null) {
            sender.sendRichMessage("<color:#ff6e6e>Usage: /eco stats [day|week|month|all]");
            return;
        }
        long circulating = economy.circulating();
        int players = economy.top().size();
        economy.stats(length == 0 ? 0 : System.currentTimeMillis() - length, s -> Bukkit.getScheduler().runTask(plugin, () -> {
            String title = switch (period) {
                case "all" -> "all time";
                case "day" -> "last 24 hours";
                default -> "last " + period;
            };
            long net = s.in - s.out;
            sender.sendRichMessage("<color:#ffa95e><bold>Economy, <title></bold>", Placeholder.unparsed("title", title));
            sender.sendRichMessage("<color:#ececec>In circulation: <color:#ffa95e><total></color> across <white><players></white> players",
                    Placeholder.unparsed("total", Money.format(circulating)), Placeholder.unparsed("players", String.valueOf(players)));
            sender.sendRichMessage("<color:#ececec>Money in: <color:#6fdc8c><in></color>  Money out: <color:#ff6e6e><out></color>  Net: <color:" + (net >= 0 ? "#6fdc8c>+" : "#ff6e6e>-") + "<net>",
                    Placeholder.unparsed("in", Money.format(s.in)), Placeholder.unparsed("out", Money.format(s.out)), Placeholder.unparsed("net", Money.format(Math.abs(net))));
            sender.sendRichMessage("<color:#ececec>Between players: <color:#ffa95e><moved></color> in <white><count></white> payments and trades",
                    Placeholder.unparsed("moved", Money.format(s.transferred)), Placeholder.unparsed("count", String.valueOf(s.transfers)));
            breakdown(sender, "Where money comes from", s.sources, s.in);
            breakdown(sender, "Where money goes", s.sinks, s.out);
        }));
    }

    private static void breakdown(CommandSender sender, String heading, Map<String, Long> map, long total) {
        if (map.isEmpty()) return;
        sender.sendRichMessage("<color:#ffcf9e><bold><heading></bold>", Placeholder.unparsed("heading", heading));
        for (var e : EconomyStats.top(map, 6)) {
            sender.sendRichMessage("<color:#ececec>  <name>: <color:#ffa95e><amount></color> <color:#b5b5b5>(<share>%)",
                    Placeholder.unparsed("name", e.getKey()), Placeholder.unparsed("amount", Money.format(e.getValue())),
                    Placeholder.unparsed("share", String.valueOf(Math.round(100.0 * e.getValue() / total))));
        }
    }

    private Optional<Account> account(CommandSender sender, String name) {
        Optional<Account> a = economy.find(name);
        if (a.isEmpty()) sender.sendRichMessage("<color:#ff6e6e>No player named <name> has joined this server.", Placeholder.unparsed("name", name));
        return a;
    }

    /** Parses a positive amount, or tells the sender why not and returns null. ("set 0" is allowed via /eco only.) */
    private static Long amount(CommandSender sender, String input) {
        try {
            long cents = Money.parse(input);
            if (cents >= 0) return cents;
        } catch (IllegalArgumentException ignored) { }
        sender.sendRichMessage("<color:#ff6e6e>Not a valid amount: <input>", Placeholder.unparsed("input", input));
        return null;
    }

    /** /eco admin event: shows the running event; "stop" ends it; "<name...> <sell-mult> <xp-mult>" starts one. */
    private void event(CommandSender sender, String[] args) {
        String usage = "<color:#ff6e6e>Usage: /eco admin event <name> <sell multiplier> <xp multiplier>, or /eco admin event stop";
        if (args.length == 0) {
            String now = event.describe();
            sender.sendRichMessage(now.isEmpty() ? "<color:#ececec>No event is running. " + usage
                    : "<color:#ececec>Running: <white><event>", Placeholder.unparsed("event", now));
            return;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("stop")) {
            var was = event.stop();
            if (was == null) {
                sender.sendRichMessage("<color:#ff6e6e>No event is running.");
                return;
            }
            plugin.getLogger().info(sender.getName() + " ended the event " + was.name());
            plugin.getServer().sendRichMessage("<color:#ffa95e><bold>Event</bold></color> <color:#ffffff><name></color> <color:#ececec>has ended. Thanks for playing!",
                    Placeholder.unparsed("name", was.name()));
            return;
        }
        double money, xp;
        try {
            if (args.length < 3) throw new NumberFormatException();
            money = Double.parseDouble(args[args.length - 2]);
            xp = Double.parseDouble(args[args.length - 1]);
        } catch (NumberFormatException e) {
            sender.sendRichMessage(usage);
            return;
        }
        // above 0 and at most 10x: a typo like 20 instead of 2.0 would flood the economy
        if (!(money > 0 && money <= 10 && xp > 0 && xp <= 10)) {
            sender.sendRichMessage("<color:#ff6e6e>Multipliers must be above 0 and at most 10.");
            return;
        }
        String name = String.join(" ", java.util.Arrays.copyOfRange(args, 0, args.length - 2));
        event.start(name, money, xp);
        plugin.getLogger().info(sender.getName() + " started the event " + event.describe());
        plugin.getServer().sendRichMessage("<color:#ffa95e><bold>Event</bold></color> <color:#ffffff><event></color> <color:#ececec>has started!",
                Placeholder.unparsed("event", event.describe()));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        boolean playerArg = switch (command.getName()) {
            case "balance", "pay" -> args.length == 1;
            case "eco" -> args.length == 2 && !args[0].equalsIgnoreCase("stats");
            default -> false;
        };
        if (command.getName().equals("eco") && args.length == 1) return List.of("give", "take", "set", "stats", "admin");
        if (command.getName().equals("eco") && args[0].equalsIgnoreCase("admin")) {
            return args.length == 2 ? List.of("event") : args.length == 3 ? List.of("stop", "<name>") : List.of();
        }
        if (command.getName().equals("eco") && args.length == 2 && args[0].equalsIgnoreCase("stats")) return PERIODS;
        return playerArg ? null : List.of(); // null = Bukkit suggests online player names
    }
}
