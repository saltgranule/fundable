package com.saltgranule.smpcore.kits;

import com.saltgranule.smpcore.core.Period;
import com.saltgranule.smpcore.economy.EconomyService;
import com.saltgranule.smpcore.economy.Money;
import com.saltgranule.smpcore.gui.Icons;
import com.saltgranule.smpcore.gui.Menu;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** /kits: today's kits, a preview of each, buying with confirmation, and /kits admin give | restock | clear | reroll. */
public final class KitCommands implements TabExecutor {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private final JavaPlugin plugin;
    private final KitStore store;
    private final KitCatalog catalog;
    private final EconomyService economy;
    private final NamespacedKey serialKey;
    private final Period day = Period.hours(24);
    private long lastDay = day.current();

    public KitCommands(JavaPlugin plugin, KitStore store, KitCatalog catalog, EconomyService economy) {
        this.plugin = plugin;
        this.store = store;
        this.catalog = catalog;
        this.economy = economy;
        this.serialKey = new NamespacedKey(plugin, "kit_serial");
    }

    /** Announces the new kits when the day rolls over. */
    public void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            long today = day.current();
            if (today == lastDay) return;
            lastDay = today;
            announce(today);
        }, 20 * 30, 20 * 30);
    }

    private void announce(long today) {
        var kits = store.today(today).stream().map(catalog.entries::get).toList();
        if (kits.isEmpty()) return;
        String names = String.join("<color:#ececec>, ", kits.stream().map(KitCommands::name).toList());
        Bukkit.getServer().sendRichMessage("<color:#ffa95e><bold>Kits</bold></color> <color:#ececec>Today's kits: " + names
                + "<color:#ececec>. <color:#ffcf9e><click:run_command:'/kits'>[Open]</click>");
        for (var e : kits) {
            if (e.kit().tier() == KitStore.Tier.LEGENDARY) {
                Bukkit.getServer().sendRichMessage("<color:#ffa95e><bold>Kits</bold></color> <color:#ececec>A Legendary kit is on sale today: "
                        + name(e) + "<color:#ececec>. Only " + store.left(e.kit().id(), today) + " left.");
            }
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("admin")) {
            if (!sender.hasPermission("smpcore.kits.admin")) sender.sendRichMessage("<color:#ff6e6e>You can't use kit admin commands.");
            else admin(sender, args);
            return true;
        }
        if (sender instanceof Player player) open(player);
        else sender.sendRichMessage("<color:#ff6e6e>Only players can open /kits.");
        return true;
    }

    private void open(Player player) {
        long today = day.current();
        var ids = store.today(today);
        int kitRows = Math.max(1, (ids.size() + 6) / 7);
        var menu = new Menu(kitRows + 2, "Kits");
        int size = (kitRows + 2) * 9;
        for (int s = 0; s < size; s++) menu.button(s, Icons.filler(), null);
        for (int row = 0; row < kitRows; row++) {
            var rowIds = ids.subList(row * 7, Math.min(ids.size(), row * 7 + 7));
            int[] cols = columns(rowIds.size());
            for (int i = 0; i < rowIds.size(); i++) {
                String id = rowIds.get(i);
                menu.button((row + 1) * 9 + cols[i], kitIcon(player, catalog.entries.get(id), today, "<color:#ffcf9e>Click to preview"),
                        p -> preview(p, id));
            }
        }
        if (ids.isEmpty()) menu.button(13, Icons.named(Material.BARRIER, "<color:#ececec>No kits today"), null);
        menu.button(size - 5, Icons.named(Material.CLOCK, "<color:#ffa95e>New kits in " + day.timeLeft(),
                "<color:#ececec>Each day brings a different few kits.", "<color:#ececec>Legendary kits are rare and few."), null);
        menu.button(size - 1, Icons.named(Material.GOLD_INGOT, "<color:#ffa95e>Balance: " + Money.format(economy.balance(player.getUniqueId()))), null);
        menu.open(player);
    }

    /** Spread few items out (every other slot), pack many together, centred either way. */
    private static int[] columns(int n) {
        int[] cols = new int[n];
        boolean spaced = n <= 4;
        int start = spaced ? 4 - (n - 1) : (9 - n) / 2;
        for (int i = 0; i < n; i++) cols[i] = start + i * (spaced ? 2 : 1);
        return cols;
    }

    private ItemStack kitIcon(Player player, KitCatalog.Entry e, long today, String action) {
        String id = e.kit().id();
        var lore = new ArrayList<String>();
        lore.add("<color:#b5b5b5>" + tier(e.kit().tier()) + " kit");
        lore.add("");
        for (ItemStack piece : e.pieces()) {
            lore.add("<color:#ececec>" + (piece.getAmount() > 1 ? piece.getAmount() + " " : "") + plain(piece.getItemMeta().customName()));
        }
        lore.add("");
        lore.add("<color:#ececec>Price: <color:#ffa95e>" + Money.format(store.price(id, today)));
        int left = store.left(id, today);
        lore.add("<color:#ececec>Left: <white>" + left);
        lore.add("");
        if (store.bought(player.getUniqueId(), id, today)) lore.add("<color:#6fdc8c>You bought this today");
        else if (left <= 0) lore.add("<color:#ff6e6e>Sold out");
        lore.add(action);
        // the chestplate shows what the kit is made of at a glance
        Material icon = e.pieces().stream().map(ItemStack::getType).filter(m -> m.name().endsWith("_CHESTPLATE"))
                .findFirst().orElse(e.pieces().getFirst().getType());
        return Icons.named(icon, e.name(), lore.toArray(String[]::new));
    }

    private void preview(Player player, String id) {
        var e = catalog.entries.get(id);
        long today = day.current();
        var pieces = e.pieces();
        int pieceRows = Math.max(1, (pieces.size() + 8) / 9);
        var menu = new Menu(pieceRows + 2, plain(Icons.text(e.name())) + " kit");
        int size = (pieceRows + 2) * 9;
        for (int s = 0; s < size; s++) menu.button(s, Icons.filler(), null);
        for (int row = 0; row < pieceRows; row++) {
            var rowPieces = pieces.subList(row * 9, Math.min(pieces.size(), row * 9 + 9));
            int[] cols = columns(rowPieces.size());
            for (int i = 0; i < cols.length; i++) menu.button((row + 1) * 9 + cols[i], rowPieces.get(i).clone(), null);
        }
        menu.button(size - 9, Icons.named(Material.ARROW, "<color:#ffcf9e>Back"), this::open);
        var result = store.check(player.getUniqueId(), id, today);
        if (result == KitStore.Result.OK) {
            menu.button(size - 5, Icons.named(Material.GOLD_INGOT, "<color:#ffcf9e>Buy for " + Money.format(store.price(id, today)),
                    "<color:#ececec>Needs " + e.pieces().size() + " free inventory slots.", "<color:#b5b5b5>You'll be asked to confirm."),
                    p -> confirm(p, id));
        } else {
            menu.button(size - 5, Icons.named(Material.BARRIER, "<color:#ff6e6e>" + reason(result)), null);
        }
        menu.open(player);
    }

    private void confirm(Player player, String id) {
        var e = catalog.entries.get(id);
        long price = store.price(id, day.current());
        var menu = new Menu(3, "Confirm purchase");
        for (int s = 0; s < 27; s++) menu.button(s, Icons.filler(), null);
        menu.button(13, kitIcon(player, e, day.current(), ""), null);
        menu.button(11, Icons.named(Material.LIME_CONCRETE, "<color:#6fdc8c>Buy for " + Money.format(price)), p -> {
            buy(p, id, price);
            open(p);
        });
        menu.button(15, Icons.named(Material.RED_CONCRETE, "<color:#ff6e6e>Cancel"), p -> preview(p, id));
        menu.open(player);
    }

    private void buy(Player player, String id, long confirmedPrice) {
        var e = catalog.entries.get(id);
        long today = day.current();
        var check = store.check(player.getUniqueId(), id, today);
        if (check != KitStore.Result.OK) {
            player.sendRichMessage("<color:#ff6e6e>" + reason(check));
            return;
        }
        if (store.price(id, today) != confirmedPrice) {
            // someone bought a copy while this player was confirming, so the next copy costs more
            player.sendRichMessage("<color:#ff6e6e>The price changed to " + Money.format(store.price(id, today)) + ". Nothing was charged.");
            return;
        }
        long free = java.util.Arrays.stream(player.getInventory().getStorageContents()).filter(s -> s == null || s.isEmpty()).count();
        if (free < e.pieces().size()) {
            player.sendRichMessage("<color:#ff6e6e>You need " + e.pieces().size() + " free inventory slots for this kit.");
            return;
        }
        var purchase = store.buy(player.getUniqueId(), id, today, System.currentTimeMillis());
        if (purchase.result() != KitStore.Result.OK) {
            player.sendRichMessage("<color:#ff6e6e>" + (purchase.result() == KitStore.Result.NO_MONEY
                    ? "You need " + Money.format(purchase.price()) + " for this kit." : reason(purchase.result())));
            return;
        }
        give(player, e, purchase.serial());
        player.sendRichMessage("<color:#6fdc8c>You bought the " + name(e) + " <color:#6fdc8c>kit for <color:#ffa95e>"
                + Money.format(purchase.price()) + "<color:#6fdc8c>. It's copy <white>#" + purchase.serial() + "</white>.");
    }

    /** Hands over numbered copies of the kit's pieces. The caller has checked there's room. */
    private void give(Player player, KitCatalog.Entry e, int serial) {
        String line = "<color:#b5b5b5>" + plain(Icons.text(e.name())) + " kit #" + serial + ", " + LocalDate.now().format(DATE);
        for (ItemStack template : e.pieces()) {
            ItemStack item = template.clone();
            item.editMeta(meta -> {
                meta.lore(List.of(Icons.text(line)));
                meta.getPersistentDataContainer().set(serialKey, PersistentDataType.INTEGER, serial);
            });
            player.getInventory().addItem(item).values()
                    .forEach(overflow -> player.getWorld().dropItemNaturally(player.getLocation(), overflow));
        }
    }

    private void admin(CommandSender sender, String[] args) {
        String sub = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        long today = day.current();
        switch (sub) {
            case "give" -> {
                Player target = args.length > 2 ? Bukkit.getPlayerExact(args[2]) : null;
                var e = args.length > 3 ? catalog.entries.get(args[3].toLowerCase(Locale.ROOT)) : null;
                if (target == null || e == null) {
                    sender.sendRichMessage("<color:#ff6e6e>Usage: /kits admin give <online player> <kit>");
                    return;
                }
                int serial = store.grant(target.getUniqueId(), e.kit().id(), System.currentTimeMillis());
                give(target, e, serial);
                plugin.getLogger().info(sender.getName() + " gave " + target.getName() + " kit " + e.kit().id() + " #" + serial);
                sender.sendRichMessage("<color:#6fdc8c>Gave " + target.getName() + " the " + name(e) + " <color:#6fdc8c>kit (#" + serial + ").");
            }
            case "restock" -> {
                var e = args.length > 2 ? catalog.entries.get(args[2].toLowerCase(Locale.ROOT)) : null;
                if (e == null || e.kit().tier() != KitStore.Tier.LEGENDARY) {
                    sender.sendRichMessage("<color:#ff6e6e>Usage: /kits admin restock <legendary kit> [amount]");
                    return;
                }
                int amount = catalog.settings.tiers().get(KitStore.Tier.LEGENDARY).stock();
                if (args.length > 3) {
                    try {
                        amount = Integer.parseInt(args[3]);
                    } catch (NumberFormatException ex) {
                        amount = 0;
                    }
                }
                if (amount < 1 || amount > 100) {
                    sender.sendRichMessage("<color:#ff6e6e>Amount must be 1 to 100.");
                    return;
                }
                int stock = store.restock(e.kit().id(), amount);
                plugin.getLogger().info(sender.getName() + " restocked kit " + e.kit().id() + " to " + stock);
                sender.sendRichMessage("<color:#6fdc8c>" + name(e) + " <color:#6fdc8c>now has <white>" + stock + "</white> copies. "
                        + "<color:#ececec>It can be drawn from the next rotation, or now with /kits admin reroll.");
            }
            case "clear" -> {
                var e = args.length > 2 ? catalog.entries.get(args[2].toLowerCase(Locale.ROOT)) : null;
                if (e == null) {
                    sender.sendRichMessage("<color:#ff6e6e>Usage: /kits admin clear <kit>");
                    return;
                }
                int count = store.clear(e.kit().id());
                plugin.getLogger().info(sender.getName() + " cleared " + count + " serials of kit " + e.kit().id());
                sender.sendRichMessage("<color:#6fdc8c>Cleared <white>" + count + "</white> " + name(e) + " <color:#6fdc8c>serials. The next one is #1. "
                        + "<color:#ececec>Copies already out keep their number.");
            }
            case "reroll" -> {
                store.reroll(today);
                plugin.getLogger().info(sender.getName() + " rerolled today's kits: " + store.today(today));
                sender.sendRichMessage("<color:#6fdc8c>Drew today's kits again.");
                announce(today);
            }
            default -> sender.sendRichMessage("<color:#ff6e6e>Usage: /kits admin give <player> <kit> | restock <kit> [amount] | clear <kit> | reroll");
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("smpcore.kits.admin")) return List.of();
        String last = args[args.length - 1].toLowerCase(Locale.ROOT);
        List<String> options;
        if (args.length == 1) options = List.of("admin");
        else if (!args[0].equalsIgnoreCase("admin")) options = List.of();
        else if (args.length == 2) options = List.of("give", "restock", "clear", "reroll");
        else if (args[1].equalsIgnoreCase("give") && args.length == 3) return null; // online player names
        else if (args[1].equalsIgnoreCase("give") && args.length == 4 || args[1].equalsIgnoreCase("clear") && args.length == 3) options = List.copyOf(catalog.entries.keySet());
        else if (args[1].equalsIgnoreCase("restock") && args.length == 3) {
            options = catalog.entries.values().stream().filter(e -> e.kit().tier() == KitStore.Tier.LEGENDARY).map(e -> e.kit().id()).toList();
        } else options = List.of();
        return options.stream().filter(o -> o.startsWith(last)).toList();
    }

    private static String reason(KitStore.Result r) {
        return switch (r) {
            case NOT_TODAY -> "That kit isn't on sale today.";
            case SOLD_OUT -> "That kit is sold out.";
            case ALREADY_BOUGHT -> "You've already bought this kit today.";
            case NO_MONEY -> "You can't afford this kit.";
            case OK -> "";
        };
    }

    private static String tier(KitStore.Tier t) {
        return switch (t) {
            case RARE -> "Rare";
            case EPIC -> "Epic";
            case LEGENDARY -> "Legendary";
        };
    }

    /** The kit's bold gradient name, closed so text after it keeps its own colour. */
    private static String name(KitCatalog.Entry e) {
        return "<bold>" + e.name() + "</gradient></bold>";
    }

    private static String plain(Component c) {
        return c == null ? "" : PlainTextComponentSerializer.plainText().serialize(c);
    }
}
