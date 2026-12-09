package com.saltgranule.smpcore.tokens;

import com.saltgranule.smpcore.core.Inventories;
import com.saltgranule.smpcore.economy.Money;
import com.saltgranule.smpcore.core.Period;
import com.saltgranule.smpcore.economy.EconomyService;
import com.saltgranule.smpcore.gui.Icons;
import com.saltgranule.smpcore.gui.Menu;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/** The Tokens part of /shop: fly vouchers (always in stock) and wands (daily stock), plus /tokens admin give | restock | fly. */
public final class TokenMenu implements TabExecutor {

    private final JavaPlugin plugin;
    private final TokenStore store;
    private final TokenItems items;
    private final FlyService fly;
    private final EconomyService economy;
    private final Map<Integer, Long> vouchers; // hours → price in cents
    private final Consumer<Player> back;
    private final Period day = Period.hours(24);

    public TokenMenu(JavaPlugin plugin, TokenStore store, TokenItems items, FlyService fly, EconomyService economy,
                     Map<Integer, Long> vouchers, Consumer<Player> back) {
        this.plugin = plugin;
        this.store = store;
        this.items = items;
        this.fly = fly;
        this.economy = economy;
        this.vouchers = new LinkedHashMap<>(vouchers);
        this.back = back;
    }

    public void open(Player player) {
        long today = day.current();
        Menu menu = new Menu(4, "Tokens");
        menu.button(4, Icons.named(Material.FEATHER, "<color:#ffa95e><bold>Your fly time",
                "<color:#ececec>You have <white>" + FlyService.format(store.flyLeft(player.getUniqueId())) + "</white>.",
                "<color:#ececec>It only runs while you fly. Turn flight on with <color:#ffcf9e>/fly</color>."), null);
        int slot = 10;
        for (var v : vouchers.entrySet()) {
            int hours = v.getKey();
            ItemStack icon = items.voucher(hours);
            icon.editMeta(meta -> meta.lore(List.of(Icons.text("<color:#ececec>Adds <white>" + hours + "h</white> of fly time."),
                    Icons.text("<color:#ececec>Price: <color:#ffa95e>" + Money.format(v.getValue())), Icons.text(""), Icons.text("<color:#ffcf9e>Click to buy"))));
            menu.button(slot++, icon, p -> buyVoucher(p, hours, v.getValue()));
        }
        slot = 14;
        for (TokenStore.Wand w : store.wands()) {
            int left = store.left(w.id(), today);
            List<String> lore = new ArrayList<>(List.of("<color:#ececec>" + TokenItems.WAND_TEXT.get(w.id()) + ".",
                    "<color:#ececec>Uses: <white>" + w.uses(),
                    "<color:#ececec>Price: <color:#ffa95e>" + Money.format(store.price(w.id(), today)),
                    "<color:#ececec>Left today: <white>" + left, ""));
            if (store.bought(player.getUniqueId(), w.id(), today)) lore.add("<color:#6fdc8c>You bought one today");
            else if (left <= 0) lore.add("<color:#ff6e6e>Sold out");
            else lore.add("<color:#ffcf9e>Click to buy");
            ItemStack icon = Icons.named(TokenItems.WAND_ITEMS.get(w.id()), "<color:#ffa95e>" + TokenItems.WAND_NAMES.get(w.id()), lore.toArray(String[]::new));
            icon.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
            menu.button(slot++, icon, p -> buyWand(p, w));
        }
        menu.button(22, Icons.named(Material.CLOCK, "<color:#ececec>Wands restock in <white>" + day.timeLeft(),
                "<color:#b5b5b5>One of each wand per player per day."), null);
        menu.button(27, Icons.named(Material.ARROW, "<color:#ffcf9e>Back to categories"), back);
        menu.button(31, Icons.named(Material.GOLD_INGOT, "<color:#ffa95e>Balance: " + Money.format(economy.balance(player.getUniqueId()))), null);
        menu.open(player);
    }

    private void buyVoucher(Player player, int hours, long price) {
        ItemStack voucher = items.voucher(hours);
        if (Inventories.space(player, voucher) < 1) {
            player.sendRichMessage("<color:#ff6e6e>Not enough inventory space.");
        } else if (!economy.withdraw(player.getUniqueId(), price, "/shop buy fly voucher " + hours + "h")) {
            player.sendRichMessage("<color:#ff6e6e>You need <amount>.", Placeholder.unparsed("amount", Money.format(price)));
        } else {
            Inventories.give(player, voucher, 1);
            player.sendRichMessage("<color:#ececec>Bought a <white>" + hours + "h fly voucher</white> for <color:#ffa95e>" + Money.format(price));
        }
        open(player);
    }

    private void buyWand(Player player, TokenStore.Wand w) {
        ItemStack wand = items.wand(w.id(), w.uses());
        if (Inventories.space(player, wand) < 1) {
            player.sendRichMessage("<color:#ff6e6e>Not enough inventory space.");
            open(player);
            return;
        }
        var purchase = store.buy(player.getUniqueId(), w.id(), day.current(), System.currentTimeMillis());
        switch (purchase.result()) {
            case OK -> {
                Inventories.give(player, wand, 1);
                player.sendRichMessage("<color:#ececec>Bought a <white>" + TokenItems.WAND_NAMES.get(w.id()) + "</white> for <color:#ffa95e>" + Money.format(purchase.price()));
            }
            case NO_MONEY -> player.sendRichMessage("<color:#ff6e6e>You need <amount>.", Placeholder.unparsed("amount", Money.format(purchase.price())));
            case SOLD_OUT -> player.sendRichMessage("<color:#ff6e6e>Sold out today. Wands restock in " + day.timeLeft() + ".");
            case ALREADY_BOUGHT -> player.sendRichMessage("<color:#ff6e6e>You already bought one today.");
            case UNKNOWN -> { }
        }
        open(player);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0 || !args[0].equalsIgnoreCase("admin")) {
            if (sender instanceof Player p) open(p);
            else sender.sendRichMessage("<color:#ff6e6e>Only players can open the token shop.");
            return true;
        }
        if (!sender.hasPermission("smpcore.tokens.admin")) {
            sender.sendRichMessage("<color:#ff6e6e>You don't have permission.");
            return true;
        }
        String sub = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        switch (sub) {
            case "give" -> {
                // /tokens admin give <player> <fly <hours> | wand> [amount]
                Player target = args.length > 2 ? Bukkit.getPlayerExact(args[2]) : null;
                String what = args.length > 3 ? args[3].toLowerCase(Locale.ROOT) : "";
                boolean isFly = what.equals("fly");
                int amountArg = isFly ? 5 : 4;
                int amount = args.length > amountArg ? parse(args[amountArg]) : 1;
                ItemStack item = null;
                if (isFly && args.length > 4 && parse(args[4]) > 0) item = items.voucher(parse(args[4]));
                else if (store.wand(what) != null) item = items.wand(what, store.wand(what).uses());
                if (target == null || item == null || amount <= 0) {
                    sender.sendRichMessage("<color:#ff6e6e>Usage: /tokens admin give <player> <fly <hours> | sell | condense | smelt> [amount]");
                    return true;
                }
                Inventories.give(target, item, amount);
                plugin.getLogger().info(sender.getName() + " gave " + target.getName() + " " + amount + "x " + what + (isFly ? " " + args[4] + "h" : ""));
                sender.sendRichMessage("<color:#6fdc8c>Gave <white>" + target.getName() + "</white> " + amount + "x " + what + (isFly ? " " + args[4] + "h voucher" : " wand") + ".");
            }
            case "restock" -> {
                // /tokens admin restock <wand> <amount>: extra copies for today only
                String wand = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "";
                int amount = args.length > 3 ? parse(args[3]) : 0;
                if (store.wand(wand) == null || amount <= 0) {
                    sender.sendRichMessage("<color:#ff6e6e>Usage: /tokens admin restock <sell | condense | smelt> <amount>");
                    return true;
                }
                int left = store.restock(wand, day.current(), amount);
                plugin.getLogger().info(sender.getName() + " restocked wand " + wand + " by " + amount);
                sender.sendRichMessage("<color:#6fdc8c>" + TokenItems.WAND_NAMES.get(wand) + ": <white>" + left + "</white> left today.");
            }
            case "fly" -> {
                // /tokens admin fly <player> <add | set> <minutes>
                Player target = args.length > 2 ? Bukkit.getPlayerExact(args[2]) : null;
                String mode = args.length > 3 ? args[3].toLowerCase(Locale.ROOT) : "";
                int minutes = args.length > 4 ? parseSigned(args[4]) : Integer.MIN_VALUE;
                if (target == null || !(mode.equals("add") || mode.equals("set")) || minutes == Integer.MIN_VALUE) {
                    sender.sendRichMessage("<color:#ff6e6e>Usage: /tokens admin fly <player> <add | set> <minutes>");
                    return true;
                }
                long total = mode.equals("add") ? store.addFly(target.getUniqueId(), minutes * 60L) : store.setFly(target.getUniqueId(), minutes * 60L);
                store.flush();
                fly.changed(target);
                plugin.getLogger().info(sender.getName() + " " + mode + " fly time of " + target.getName() + " " + minutes + "m, now " + total + "s");
                sender.sendRichMessage("<color:#6fdc8c>" + target.getName() + " now has <white>" + FlyService.format(total) + "</white> of fly time.");
            }
            default -> sender.sendRichMessage("<color:#ff6e6e>Usage: /tokens admin <give | restock | fly>");
        }
        return true;
    }

    private static int parse(String s) {
        int n = parseSigned(s);
        return n == Integer.MIN_VALUE ? -1 : n;
    }

    private static int parseSigned(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return Integer.MIN_VALUE;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("smpcore.tokens.admin")) return List.of();
        List<String> wands = store.wands().stream().map(TokenStore.Wand::id).toList();
        List<String> options = switch (args.length) {
            case 1 -> List.of("admin");
            case 2 -> args[0].equalsIgnoreCase("admin") ? List.of("give", "restock", "fly") : List.of();
            case 3 -> args[1].equalsIgnoreCase("restock") ? wands : null; // null = online player names
            case 4 -> args[1].equalsIgnoreCase("give") ? concat(wands, "fly") : args[1].equalsIgnoreCase("fly") ? List.of("add", "set") : List.of();
            case 5 -> args[1].equalsIgnoreCase("give") && args[3].equalsIgnoreCase("fly") ? vouchers.keySet().stream().map(String::valueOf).toList() : List.of();
            default -> List.of();
        };
        return options == null ? null : options.stream().filter(o -> o.startsWith(args[args.length - 1].toLowerCase(Locale.ROOT))).toList();
    }

    private static List<String> concat(List<String> list, String extra) {
        List<String> out = new ArrayList<>(list);
        out.add(extra);
        return out;
    }
}
