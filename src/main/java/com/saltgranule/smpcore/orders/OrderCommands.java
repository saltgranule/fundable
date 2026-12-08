package com.saltgranule.smpcore.orders;

import com.saltgranule.smpcore.core.Inventories;
import com.saltgranule.smpcore.economy.Money;
import com.saltgranule.smpcore.gui.Icons;
import com.saltgranule.smpcore.gui.Menu;
import com.saltgranule.smpcore.orders.OrderStore.Order;
import com.saltgranule.smpcore.shop.SellService;
import com.saltgranule.smpcore.shop.ShopCatalog;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/** /orders: browse and fill buy orders, manage your own, and /orders create <item|hand> <amount> <price each>. */
public final class OrderCommands implements TabExecutor, Listener {

    private static final int PAGE = 45;
    /** Custom items (a spawner's mob type is stored on the item) can never match a plain item, so orders for them couldn't be filled. */
    private static final List<Material> BLOCKED = List.of(Material.SPAWNER, Material.TRIAL_SPAWNER);

    private final Plugin plugin;
    private final OrderStore store;
    private final int maxAmount;
    private final ShopCatalog catalog;
    private final SellService sell;
    private final Set<Material> inShop;

    public OrderCommands(Plugin plugin, OrderStore store, int maxAmount, ShopCatalog catalog, SellService sell) {
        this.plugin = plugin;
        this.catalog = catalog;
        this.sell = sell;
        this.inShop = catalog.categories().stream().flatMap(c -> c.items().stream()).collect(Collectors.toSet());
        this.store = store;
        this.maxAmount = maxAmount;
    }

    /** Refunds expired orders now and then hourly. */
    public void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Order o : store.expire(System.currentTimeMillis())) {
                Player buyer = Bukkit.getPlayer(o.buyer);
                if (buyer != null) buyer.sendRichMessage("<color:#ececec>Your buy order for <white><lang:" + material(o).translationKey()
                        + "></white> expired. The undelivered part was refunded.");
            }
        }, 20, 20 * 60 * 60);
    }

    private static Material material(Order o) {
        return Material.valueOf(o.item);
    }

    private static String name(Material m) {
        return "<lang:" + m.translationKey() + ">";
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendRichMessage("<color:#ff6e6e>Only players can use buy orders.");
            return true;
        }
        if (args.length == 0) browse(player, 0);
        else if (args[0].equalsIgnoreCase("create") && args.length == 4) create(player, args[1], args[2], args[3]);
        else if (args[0].equalsIgnoreCase("mine")) mine(player);
        else player.sendRichMessage("<color:#ff6e6e>Usage: /orders [create <item|hand> <amount> <price each> | mine]");
        return true;
    }

    private void create(Player player, String itemArg, String amountArg, String priceArg) {
        Material m = itemArg.equalsIgnoreCase("hand") ? player.getInventory().getItemInMainHand().getType() : Material.matchMaterial(itemArg);
        if (m == null || m.isAir() || !m.isItem() || BLOCKED.contains(m)) {
            player.sendRichMessage("<color:#ff6e6e>That isn't an item you can order.");
            return;
        }
        int amount;
        long price;
        try {
            amount = Integer.parseInt(amountArg);
            price = Money.parse(priceArg);
        } catch (IllegalArgumentException e) {
            player.sendRichMessage("<color:#ff6e6e>Usage: /orders create <item|hand> <amount> <price each>");
            return;
        }
        if (amount < 1 || amount > maxAmount) {
            player.sendRichMessage("<color:#ff6e6e>You can order 1 to " + maxAmount + " at a time.");
            return;
        }
        // Paying more than the shop asks only hands other players free profit (buy from /shop, deliver), never helps the buyer.
        Long shopPrice = inShop.contains(m) ? catalog.price(m) : null;
        if (shopPrice != null && price >= shopPrice) {
            player.sendRichMessage("<color:#ff6e6e>The shop sells " + name(m) + " for " + Money.format(shopPrice)
                    + " each. Buy it in /shop, or order for less.");
            return;
        }
        switch (store.create(player.getUniqueId(), m.name(), amount, price, System.currentTimeMillis())) {
            case OK -> {
                player.sendRichMessage("<color:#6fdc8c>Buy order placed: <white>" + amount + "x " + name(m) + "</white> at <color:#ffa95e>"
                        + Money.format(price) + "</color> each. <color:#ececec>" + Money.format(price * amount) + " is held until it's filled or cancelled.");
                long sellsFor = sell.price(m, 1);
                if (sellsFor > price) player.sendRichMessage("<color:#b5b5b5>/sell pays " + Money.format(sellsFor)
                        + " each for this right now, so sellers may skip your order until you pay more.");
            }
            case NO_MONEY -> player.sendRichMessage("<color:#ff6e6e>You need " + Money.format(price * (long) amount) + " to place this order.");
            case TOO_CHEAP -> player.sendRichMessage("<color:#ff6e6e>The price each must be more than $0.");
            case LIMIT -> player.sendRichMessage("<color:#ff6e6e>You have too many open orders. Cancel one in /orders first.");
            default -> throw new IllegalStateException();
        }
    }

    // ---- browse and deliver ----

    private void browse(Player player, int page) {
        var open = store.open(System.currentTimeMillis());
        int pages = Math.max(1, (open.size() + PAGE - 1) / PAGE);
        int p = Math.min(page, pages - 1);
        var menu = new Menu(6, "Buy orders" + (pages > 1 ? " (" + (p + 1) + "/" + pages + ")" : ""));
        for (int i = 0; i < PAGE && p * PAGE + i < open.size(); i++) {
            Order o = open.get(p * PAGE + i);
            menu.button(i, orderIcon(player, o), pl -> deliver(pl, o.id, p));
        }
        for (int s = 45; s < 54; s++) menu.button(s, Icons.filler(), null);
        if (p > 0) menu.button(45, Icons.named(Material.ARROW, "<color:#ffcf9e>Previous page"), pl -> browse(pl, p - 1));
        if (p < pages - 1) menu.button(53, Icons.named(Material.ARROW, "<color:#ffcf9e>Next page"), pl -> browse(pl, p + 1));
        menu.button(48, Icons.named(Material.CHEST, "<color:#ffcf9e>Your orders",
                "<color:#ececec>Collect delivered items", "<color:#ececec>or cancel an order.", "", "<color:#ffcf9e>Click to open"), this::mine);
        menu.button(50, Icons.named(Material.WRITABLE_BOOK, "<color:#ffcf9e>Place an order",
                "<color:#ececec>Ask for any item at your price.", "<color:#ececec>The money is held until sellers deliver.", "",
                "<color:#b5b5b5>/orders create <item|hand> <amount> <price each>", "", "<color:#ffcf9e>Click to start typing it"), pl -> {
            pl.closeInventory();
            pl.sendRichMessage("<color:#ffcf9e><click:suggest_command:'/orders create '><hover:show_text:'Fill in the command'>Click here</hover></click>"
                    + " <color:#ececec>and type the item (or <white>hand</white>), the amount and the price each, e.g. <white>/orders create bone 640 2.5");
        });
        menu.open(player);
    }

    private ItemStack orderIcon(Player player, Order o) {
        Material m = material(o);
        String buyer = Bukkit.getOfflinePlayer(o.buyer).getName();
        int have = count(player, m);
        int deliver = Math.min(have, o.remaining());
        long net = o.priceEach * deliver - store.tax(o.priceEach * deliver);
        var lore = new ArrayList<>(List.of(
                "<color:#ececec>Buyer: <white>" + (buyer == null ? "?" : buyer),
                "<color:#ececec>Pays: <color:#ffa95e>" + Money.format(o.priceEach) + "</color> each",
                "<color:#ececec>Wants: <white>" + o.remaining() + "</white> more <color:#b5b5b5>(" + o.filled() + "/" + o.amount + ")",
                "<color:#ececec>Ends in: <white>" + duration(o.expires - System.currentTimeMillis())));
        long sellsFor = sell.price(m, 1);
        if (sellsFor > 0) lore.add("<color:#b5b5b5>/sell pays " + Money.format(sellsFor) + " each");
        lore.add("");
        if (o.buyer.equals(player.getUniqueId())) lore.add("<color:#b5b5b5>This is your order.");
        else if (deliver == 0) lore.add("<color:#b5b5b5>You have none to deliver.");
        else lore.add("<color:#ffcf9e>Click to deliver " + deliver + " for <color:#ffa95e>" + Money.format(net));
        return Icons.withLore(m, Math.min(o.remaining(), m.getMaxStackSize()), lore.toArray(String[]::new));
    }

    private static int count(Player player, Material m) {
        ItemStack probe = ItemStack.of(m);
        int n = 0;
        for (ItemStack s : player.getInventory().getStorageContents()) if (s != null && s.isSimilar(probe)) n += s.getAmount();
        return n;
    }

    private void deliver(Player seller, int id, int page) {
        Order o = store.get(id);
        if (o == null || !o.open()) {
            seller.sendRichMessage("<color:#ff6e6e>That order has just been filled or cancelled.");
            browse(seller, page);
            return;
        }
        if (o.buyer.equals(seller.getUniqueId())) return;
        Material m = material(o);
        // Only plain items count: no renamed, enchanted or damaged ones, so the buyer gets exactly what they asked for.
        int n = Math.min(count(seller, m), o.remaining());
        if (n == 0) {
            seller.sendRichMessage("<color:#ff6e6e>You don't have any plain " + name(m) + " to deliver.");
            return;
        }
        ItemStack stack = ItemStack.of(m);
        stack.setAmount(n);
        int notRemoved = seller.getInventory().removeItem(stack).values().stream().mapToInt(ItemStack::getAmount).sum();
        int taken = n - notRemoved;
        int accepted = store.fill(id, seller.getUniqueId(), taken, System.currentTimeMillis());
        if (accepted < taken) Inventories.give(seller, ItemStack.of(m), taken - accepted); // give back whatever the order didn't take
        if (accepted == 0) {
            seller.sendRichMessage("<color:#ff6e6e>That order couldn't take your items.");
            browse(seller, page);
            return;
        }
        long net = o.priceEach * accepted - store.tax(o.priceEach * accepted);
        seller.sendRichMessage("<color:#6fdc8c>Delivered <white>" + accepted + "x " + name(m) + "</white> for <color:#ffa95e>" + Money.format(net) + "</color>.");
        Player buyer = Bukkit.getPlayer(o.buyer);
        if (buyer != null) {
            buyer.sendRichMessage("<color:#ececec><white><seller></white> delivered <white>" + accepted + "x " + name(m)
                    + "</white> to your buy order. <color:#ffcf9e><click:run_command:'/orders mine'>[Collect]</click>", Placeholder.unparsed("seller", seller.getName()));
        }
        browse(seller, page);
    }

    // ---- your orders ----

    private void mine(Player player) {
        var menu = new Menu(6, "Your buy orders");
        var mine = store.mine(player.getUniqueId());
        for (int i = 0; i < Math.min(PAGE, mine.size()); i++) {
            Order o = mine.get(i);
            Material m = material(o);
            menu.button(i, Icons.withLore(m, Math.max(1, Math.min(o.waiting(), m.getMaxStackSize())),
                    "<color:#ececec>Delivered: <white>" + o.filled() + "/" + o.amount,
                    "<color:#ececec>Pays: <color:#ffa95e>" + Money.format(o.priceEach) + "</color> each",
                    "<color:#ececec>Status: " + (o.open() ? "<white>Open</white>, ends in " + duration(o.expires - System.currentTimeMillis()) : "<white>Closed"),
                    "<color:#ececec>Waiting to collect: <white>" + o.waiting(), "", "<color:#ffcf9e>Click to manage"), p -> manage(p, o.id));
        }
        for (int s = 45; s < 54; s++) menu.button(s, Icons.filler(), null);
        menu.button(45, Icons.named(Material.ARROW, "<color:#ffcf9e>Back"), p -> browse(p, 0));
        if (mine.isEmpty()) menu.button(22, Icons.named(Material.PAPER, "<color:#ececec>No buy orders",
                "<color:#b5b5b5>Place one with /orders create"), null);
        menu.open(player);
    }

    private void manage(Player player, int id) {
        Order o = store.get(id);
        if (o == null || !o.buyer.equals(player.getUniqueId())) {
            mine(player);
            return;
        }
        Material m = material(o);
        var menu = new Menu(3, "Buy order");
        for (int s = 0; s < 27; s++) menu.button(s, Icons.filler(), null);
        menu.button(13, Icons.withLore(m, 1, "<color:#ececec>Delivered: <white>" + o.filled() + "/" + o.amount,
                "<color:#ececec>Pays: <color:#ffa95e>" + Money.format(o.priceEach) + "</color> each"), null);
        menu.button(11, Icons.named(Material.CHEST, "<color:#ffcf9e>Collect",
                "<color:#ececec>Waiting: <white>" + o.waiting(), "", o.waiting() > 0 ? "<color:#ffcf9e>Click to collect" : "<color:#b5b5b5>Nothing to collect yet"), p -> {
            ItemStack probe = ItemStack.of(m);
            int n = store.collect(id, p.getUniqueId(), Inventories.space(p, probe));
            if (n > 0) {
                Inventories.give(p, probe, n);
                p.sendRichMessage("<color:#6fdc8c>Collected <white>" + n + "x " + name(m) + "</white>.");
            } else if (o.waiting() > 0) {
                p.sendRichMessage("<color:#ff6e6e>Your inventory is full.");
            }
            if (store.get(id) == null) mine(p);
            else manage(p, id);
        });
        if (o.open()) {
            long refund = o.priceEach * o.remaining();
            menu.button(15, Icons.named(Material.BARRIER, "<color:#ff6e6e>Cancel order",
                    "<color:#ececec>Refunds <color:#ffa95e>" + Money.format(refund) + "</color> for the", "<color:#ececec>" + o.remaining() + " not delivered yet.",
                    "<color:#ececec>Delivered items stay here to collect.", "", "<color:#ffcf9e>Click to cancel"), p -> {
                if (store.cancel(id, p.getUniqueId()) == OrderStore.Result.OK) {
                    p.sendRichMessage("<color:#6fdc8c>Order cancelled. <color:#ffa95e>" + Money.format(refund) + "</color> refunded.");
                }
                if (store.get(id) == null) mine(p);
                else manage(p, id);
            });
        }
        menu.button(18, Icons.named(Material.ARROW, "<color:#ffcf9e>Back"), this::mine);
        menu.open(player);
    }

    private static String duration(long ms) {
        long hours = Math.max(0, ms) / 3_600_000;
        return hours >= 24 ? hours / 24 + "d " + hours % 24 + "h" : hours + "h " + Math.max(0, ms) / 60_000 % 60 + "m";
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        int waiting = store.mine(p.getUniqueId()).stream().mapToInt(Order::waiting).sum();
        if (waiting > 0) p.sendRichMessage("<color:#ececec>You have <white>" + waiting + "</white> delivered items waiting. "
                + "<color:#ffcf9e><click:run_command:'/orders mine'>[Collect]</click>");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        String last = args[args.length - 1].toLowerCase(Locale.ROOT);
        List<String> options = switch (args.length) {
            case 1 -> List.of("create", "mine");
            case 2 -> args[0].equalsIgnoreCase("create") ? itemNames(last) : List.of();
            case 3 -> args[0].equalsIgnoreCase("create") ? List.of("64", "640", "2304") : List.of();
            case 4 -> args[0].equalsIgnoreCase("create") ? List.of("<price each>") : List.of();
            default -> List.of();
        };
        return options.stream().filter(o -> o.startsWith(last) || o.startsWith("<")).toList();
    }

    private static List<String> itemNames(String prefix) {
        var names = new ArrayList<String>();
        names.add("hand");
        Arrays.stream(Material.values()).filter(m -> m.isItem() && !m.isAir() && !m.isLegacy() && !BLOCKED.contains(m))
                .map(m -> m.name().toLowerCase(Locale.ROOT)).filter(n -> n.startsWith(prefix)).limit(60).forEach(names::add);
        return names;
    }
}
