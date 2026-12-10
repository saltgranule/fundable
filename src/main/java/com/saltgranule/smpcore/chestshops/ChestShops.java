package com.saltgranule.smpcore.chestshops;

import com.saltgranule.smpcore.chestshops.ChestShopStore.Key;
import com.saltgranule.smpcore.chestshops.ChestShopStore.Result;
import com.saltgranule.smpcore.chestshops.ChestShopStore.Shop;
import com.saltgranule.smpcore.claims.ClaimProtection;
import com.saltgranule.smpcore.claims.ClaimStore;
import com.saltgranule.smpcore.core.Inventories;
import com.saltgranule.smpcore.economy.EconomyService;
import com.saltgranule.smpcore.economy.Money;
import com.saltgranule.smpcore.gui.Icons;
import com.saltgranule.smpcore.gui.Menu;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.block.Container;
import org.bukkit.block.DoubleChest;
import org.bukkit.block.Sign;
import org.bukkit.block.data.type.WallSign;
import org.bukkit.block.sign.Side;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Chest shops: a sign reading [shop] on a chest in your own claim turns it into a shop. Customers use a menu and
 * never see inside; only the owner opens or breaks it, and hoppers, pistons and explosions can't take from it.
 */
public final class ChestShops implements Listener, TabExecutor {

    private static final Set<Material> CONTAINERS = Set.of(Material.CHEST, Material.TRAPPED_CHEST, Material.BARREL);
    private static final int[] TRADES = {1, 4, 16};

    private final Plugin plugin;
    private final ChestShopStore store;
    private final ClaimStore claims;
    private final EconomyService economy;
    private final Map<Integer, UUID> displays = new HashMap<>(); // shop id -> its floating item

    public ChestShops(Plugin plugin, ChestShopStore store, ClaimStore claims, EconomyService economy) {
        this.plugin = plugin;
        this.store = store;
        this.claims = claims;
        this.economy = economy;
    }

    private static Key key(Block b) {
        return new Key(b.getWorld().getName(), b.getX(), b.getY(), b.getZ());
    }

    private static Block block(Key k) {
        var world = Bukkit.getWorld(k.world());
        return world == null ? null : world.getBlockAt(k.x(), k.y(), k.z());
    }

    /** The shop this block belongs to: its sign, its chest, or the other half of its double chest. */
    private Shop shopAt(Block b) {
        Shop shop = store.at(key(b));
        if (shop != null || !(b.getState(false) instanceof Chest chest) || !(chest.getInventory().getHolder() instanceof DoubleChest dc)) return shop;
        for (var half : new Object[]{dc.getLeftSide(), dc.getRightSide()}) {
            if (half instanceof Chest c && (shop = store.at(key(c.getBlock()))) != null) return shop;
        }
        return null;
    }

    private static ItemStack item(Shop shop) {
        return ItemStack.deserializeBytes(shop.item());
    }

    private static String what(Shop shop, int trades) {
        return trades * shop.amount() + " " + item(shop).getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private String ownerName(Shop shop) {
        return economy.account(shop.owner()).map(EconomyService.Account::name).orElse("?");
    }

    // ---- floating items ----

    /** Shows the item above every shop in a loaded chunk; the rest appear as their chunks load. */
    public void start() {
        for (Shop shop : store.all()) display(shop);
    }

    /** Removes every floating item (they're never saved, but a reload would otherwise leave them behind). */
    public void stop() {
        for (UUID id : displays.values()) {
            var e = Bukkit.getEntity(id);
            if (e != null) e.remove();
        }
        displays.clear();
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        String world = event.getWorld().getName();
        int cx = event.getChunk().getX(), cz = event.getChunk().getZ();
        for (Shop shop : store.all()) {
            Key k = shop.chest();
            if (k.world().equals(world) && k.x() >> 4 == cx && k.z() >> 4 == cz) display(shop);
        }
    }

    // Not persistent: it's dropped with its chunk and made again on load, so a crash or a deleted shop never leaves one behind.
    private void display(Shop shop) {
        undisplay(shop);
        var world = Bukkit.getWorld(shop.chest().world());
        Key k = shop.chest();
        if (world == null || !world.isChunkLoaded(k.x() >> 4, k.z() >> 4)) return;
        var at = new org.bukkit.Location(world, k.x() + 0.5, k.y() + 1.35, k.z() + 0.5);
        ItemDisplay d = world.spawn(at, ItemDisplay.class, e -> {
            e.setPersistent(false);
            e.setItemStack(item(shop));
            e.setBillboard(Display.Billboard.VERTICAL);
            e.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(0.6f), new AxisAngle4f()));
        });
        displays.put(shop.id(), d.getUniqueId());
    }

    private void undisplay(Shop shop) {
        UUID id = displays.remove(shop.id());
        var e = id == null ? null : Bukkit.getEntity(id);
        if (e != null) e.remove();
    }

    /** Closes every shop the player owns (admin). The chests and their items stay where they are. */
    public int closeAll(UUID owner) {
        var shops = store.owned(owner);
        shops.forEach(this::close);
        return shops.size();
    }

    private void close(Shop shop) {
        store.remove(shop);
        undisplay(shop);
    }

    // ---- away summary ----

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        var away = store.takeAway(player.getUniqueId());
        if (away == null) return;
        // a moment later, so it isn't lost under the join messages
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) {
                store.addAway(player.getUniqueId(), away);
                return;
            }
            if (away.sales() > 0) player.sendRichMessage("<color:#ececec>While you were away, your shops made <color:#ffa95e>" + Money.format(away.earned())
                    + "</color> from <white>" + away.sales() + "</white> " + (away.sales() == 1 ? "sale" : "sales") + ".");
            if (away.buys() > 0) player.sendRichMessage("<color:#ececec>While you were away, your shops spent <color:#ffa95e>" + Money.format(away.spent())
                    + "</color> buying <white>" + away.buys() + "</white> " + (away.buys() == 1 ? "time" : "times") + ".");
        }, 40);
    }

    // ---- creating ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSign(SignChangeEvent event) {
        var lines = event.lines().stream().map(l -> PlainTextComponentSerializer.plainText().serialize(l).trim()).toList();
        if (!lines.getFirst().equalsIgnoreCase("[shop]")) return;
        Player player = event.getPlayer();
        Block sign = event.getBlock();
        Block chest = sign.getBlockData() instanceof WallSign wall ? sign.getRelative(wall.getFacing().getOppositeFace()) : null;
        if (chest == null || !CONTAINERS.contains(chest.getType())) {
            player.sendRichMessage("<color:#ff6e6e>Put the [shop] sign on the side of a chest or barrel.");
            return;
        }
        var claim = claims.at(ClaimProtection.pos(chest));
        if (claim == null || !claim.owner.equals(player.getUniqueId())) {
            player.sendRichMessage("<color:#ff6e6e>Chest shops can only be made in your own claim.");
            return;
        }
        if (shopAt(chest) != null) {
            player.sendRichMessage("<color:#ff6e6e>That chest is already a shop.");
            return;
        }
        String mode = lines.get(1).toLowerCase(Locale.ROOT);
        int amount;
        long price;
        try {
            amount = Integer.parseInt(lines.get(2));
            price = Money.parse(lines.get(3).replace("$", "").replace(",", ""));
        } catch (IllegalArgumentException e) {
            amount = -1;
            price = -1;
        }
        if (!mode.equals("sell") && !mode.equals("buy") || amount < 1 || price < 0) {
            player.sendRichMessage("<color:#ff6e6e>Write the sign as: <white>[shop]</white>, <white>sell</white> or <white>buy</white>, "
                    + "the amount per trade (1-64), and the price per trade.");
            return;
        }
        ItemStack sample = Arrays.stream(((Container) chest.getState(false)).getInventory().getStorageContents())
                .filter(i -> i != null && !i.isEmpty()).findFirst().orElse(null);
        if (sample == null) {
            player.sendRichMessage("<color:#ff6e6e>Put one of the item you want to trade in the chest first.");
            return;
        }
        var made = new ArrayList<Shop>();
        Result result = store.create(player.getUniqueId(), key(chest), key(sign), sample.asOne().serializeAsBytes(), amount, price, mode.equals("sell"), made);
        switch (result) {
            case OK -> { }
            case TOO_MANY -> { player.sendRichMessage("<color:#ff6e6e>You have the most shops allowed (" + store.settings().maxShops() + ")."); return; }
            case PRICE_TOO_LOW -> { player.sendRichMessage("<color:#ff6e6e>The lowest price is " + Money.format(store.settings().minPrice()) + "."); return; }
            case BAD_AMOUNT -> { player.sendRichMessage("<color:#ff6e6e>The amount per trade is 1 to 64."); return; }
            case ALREADY_A_SHOP -> { player.sendRichMessage("<color:#ff6e6e>That chest is already a shop."); return; }
        }
        Shop shop = made.getFirst();
        display(shop);
        event.line(0, Component.text(shop.selling() ? "Selling" : "Buying", TextColor.color(0xffa95e), TextDecoration.BOLD));
        event.line(1, Component.text(amount + " ", TextColor.color(0xffffff)).append(sample.effectiveName().color(TextColor.color(0xffffff))));
        event.line(2, Component.text(Money.format(price), TextColor.color(0xffcf9e)));
        event.line(3, Component.text(player.getName(), TextColor.color(0xb5b5b5)));
        // waxed so nobody can edit it; glowing so the pastel text reads on wood
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (sign.getState(false) instanceof Sign s) {
                s.setWaxed(true);
                s.getSide(Side.FRONT).setGlowingText(true);
            }
        });
        player.sendRichMessage("<color:#6fdc8c>Shop made. <color:#ececec>" + (shop.selling()
                ? "Keep the chest stocked; players pay you " + Money.format(price) + " (minus " + percent() + " tax) per " + amount + "."
                : "Players sell you " + amount + " for " + Money.format(price) + " each trade, from your balance; keep space in the chest."));
    }

    private String percent() {
        return Math.round(store.settings().tax() * 100) + "%";
    }

    // ---- protection ----

    // LOWEST, so claim protection (which skips denied clicks) doesn't also warn customers.
    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND || event.getClickedBlock() == null) return;
        Block block = event.getClickedBlock();
        Shop shop = shopAt(block);
        if (shop == null) return;
        Player player = event.getPlayer();
        boolean onSign = key(block).equals(shop.sign());
        if (player.getUniqueId().equals(shop.owner()) && !onSign) return; // owners stock their own chest
        event.setUseInteractedBlock(Event.Result.DENY);
        event.setUseItemInHand(Event.Result.DENY);
        if (open(shop) == null) {
            player.sendRichMessage("<color:#ff6e6e>This shop has closed.");
            return;
        }
        menu(player, shop);
    }

    /** The shop's live chest inventory, or null after removing a shop whose chest or claim is gone. */
    private Inventory open(Shop shop) {
        Block chest = block(shop.chest());
        var claim = chest == null ? null : claims.at(ClaimProtection.pos(chest));
        if (chest == null || !(chest.getState(false) instanceof Container container) || claim == null || !claim.owner.equals(shop.owner())) {
            close(shop);
            return null;
        }
        return container.getInventory();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Shop shop = shopAt(event.getBlock());
        if (shop == null) return;
        Player player = event.getPlayer();
        boolean shopBlock = key(event.getBlock()).equals(shop.sign()) || key(event.getBlock()).equals(shop.chest());
        if (!player.getUniqueId().equals(shop.owner()) && !player.hasPermission("smpcore.claims.bypass")) {
            event.setCancelled(true);
            player.sendRichMessage("<color:#ff6e6e>That's " + ownerName(shop) + "'s shop.");
        } else if (shopBlock) {
            close(shop);
            player.sendRichMessage("<color:#ececec>Shop removed.");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(b -> shopAt(b) != null);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(b -> shopAt(b) != null);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPiston(BlockPistonExtendEvent event) {
        if (event.getBlocks().stream().anyMatch(b -> store.at(key(b)) != null)) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonPull(BlockPistonRetractEvent event) {
        if (event.getBlocks().stream().anyMatch(b -> store.at(key(b)) != null)) event.setCancelled(true);
    }

    // Hoppers and hopper minecarts can fill a shop but never empty it.
    @EventHandler(ignoreCancelled = true)
    public void onHopper(InventoryMoveItemEvent event) {
        var at = event.getSource().getLocation();
        if (at != null && shopAt(at.getBlock()) != null) event.setCancelled(true);
    }

    // ---- trading ----

    private void menu(Player player, Shop shop) {
        Inventory chest = open(shop);
        if (chest == null) return;
        ItemStack item = item(shop);
        int available = available(player, shop, chest);
        Menu menu = new Menu(3, "<color:#b5b5b5>" + ownerName(shop) + "'s shop");
        menu.button(4, item.asQuantity(Math.min(shop.amount(), item.getMaxStackSize())), null);
        String verb = shop.selling() ? "Buy" : "Sell";
        for (int i = 0; i < TRADES.length; i++) {
            int trades = TRADES[i];
            menu.button(11 + i, tradeIcon(item, verb + " " + trades * shop.amount(), Math.multiplyExact(shop.price(), (long) trades), trades),
                    p -> trade(p, shop, trades));
        }
        menu.button(15, tradeIcon(item, verb + " as many as possible (" + available * shop.amount() + ")", shop.price() * available, Math.max(1, available)),
                p -> trade(p, shop, -1));
        String stock = shop.selling() ? "In stock: <white>" + Inventories.count(chest, item) : "Wants: <white>" + Inventories.space(chest, item) + " more";
        menu.button(22, Icons.named(Material.OAK_SIGN, "<color:#ffa95e><bold>" + (shop.selling() ? "Selling" : "Buying"),
                "<color:#ececec>" + shop.amount() + " for <color:#ffa95e>" + Money.format(shop.price()),
                "<color:#ececec>" + stock,
                "<color:#ececec>Owner: <white>" + ownerName(shop),
                "<color:#ececec>Your balance: <color:#ffa95e>" + Money.format(economy.balance(player.getUniqueId()))), null);
        menu.open(player);
    }

    private static ItemStack tradeIcon(ItemStack item, String name, long cost, int count) {
        ItemStack icon = Icons.named(item.getType(), "<color:#ffcf9e><bold>" + name, "<color:#ececec>For <color:#ffa95e>" + Money.format(cost), "", "<color:#ffcf9e>Click to trade");
        icon.setAmount(Math.min(64, count));
        return icon;
    }

    /** How many whole trades can happen right now: stock or wants, the customer's space or items, and the payer's money. */
    private int available(Player player, Shop shop, Inventory chest) {
        ItemStack item = item(shop);
        long payer = economy.balance(shop.selling() ? player.getUniqueId() : shop.owner());
        int goods = shop.selling() ? Inventories.count(chest, item) : Inventories.count(player.getInventory(), item);
        int room = shop.selling() ? Inventories.space(player.getInventory(), item) : Inventories.space(chest, item);
        return (int) Math.min(Math.min(goods, room) / shop.amount(), payer / Math.max(1, shop.price()));
    }

    private void trade(Player player, Shop shop, int requested) {
        Inventory chest = open(shop);
        if (chest == null) {
            player.closeInventory();
            player.sendRichMessage("<color:#ff6e6e>This shop has closed.");
            return;
        }
        if (player.getUniqueId().equals(shop.owner())) {
            player.sendRichMessage("<color:#ff6e6e>This is your own shop.");
            return;
        }
        ItemStack item = item(shop);
        int available = available(player, shop, chest);
        int trades = requested < 0 ? available : requested;
        if (trades <= 0 || trades > available) {
            player.sendRichMessage("<color:#ff6e6e>" + why(player, shop, chest, item, Math.max(1, trades)));
            menu(player, shop);
            return;
        }
        int count = trades * shop.amount();
        String what = what(shop, trades);
        if (!store.pay(shop, player.getUniqueId(), trades, what)) { // can't happen after available(), but money comes first
            player.sendRichMessage("<color:#ff6e6e>The payment didn't go through.");
            return;
        }
        Inventory from = shop.selling() ? chest : player.getInventory();
        Inventory to = shop.selling() ? player.getInventory() : chest;
        Inventories.take(from, item, count);
        int left = Inventories.put(to, item, count);
        if (left > 0) player.getWorld().dropItemNaturally(player.getLocation(), item.asQuantity(left)); // space was checked; never lose items
        long cost = shop.price() * trades;
        Component name = item.effectiveName();
        player.sendRichMessage("<color:#ececec>" + (shop.selling() ? "Bought" : "Sold") + " <white><count> <item></white> for <color:#ffa95e><cost>",
                Placeholder.unparsed("count", String.valueOf(count)), Placeholder.component("item", name),
                Placeholder.unparsed("cost", Money.format(shop.selling() ? cost : cost - store.tax(cost))));
        Player owner = Bukkit.getPlayer(shop.owner());
        if (owner == null) store.addAway(shop.owner(), shop.selling()
                ? new ChestShopStore.Away(cost - store.tax(cost), 1, 0, 0) : new ChestShopStore.Away(0, 0, cost, 1));
        else owner.sendRichMessage("<color:#ececec><who> " + (shop.selling() ? "bought" : "sold you") + " <white><count> <item></white> "
                        + (shop.selling() ? "from your shop for <color:#ffa95e><cost>" : "for <color:#ffa95e><cost>"),
                Placeholder.unparsed("who", player.getName()), Placeholder.unparsed("count", String.valueOf(count)),
                Placeholder.component("item", name), Placeholder.unparsed("cost", Money.format(shop.selling() ? cost - store.tax(cost) : cost)));
        menu(player, shop);
    }

    private String why(Player player, Shop shop, Inventory chest, ItemStack item, int trades) {
        int count = trades * shop.amount();
        long cost = shop.price() * trades;
        if (shop.selling()) {
            if (Inventories.count(chest, item) < count) return "The shop doesn't have that many in stock.";
            if (Inventories.space(player.getInventory(), item) < count) return "Not enough inventory space.";
            return "You need " + Money.format(cost) + ".";
        }
        if (Inventories.count(player.getInventory(), item) < count) return "You don't have " + count + " of that item.";
        if (Inventories.space(chest, item) < count) return "The shop is full.";
        return "The owner can't afford that right now.";
    }

    // ---- /chestshops ----

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sender.sendRichMessage("<color:#ececec>Make a shop: put a sign on a chest in your claim with <white>[shop]</white>, <white>sell</white> or <white>buy</white>, "
                    + "the amount, and the price. <color:#b5b5b5>/chestshops <item> finds shops, /chestshops mine lists yours.");
            return true;
        }
        List<Shop> shops;
        String title;
        if (args[0].equalsIgnoreCase("mine") && args.length == 1) {
            if (!(sender instanceof Player player)) return true;
            shops = store.owned(player.getUniqueId());
            title = "Your shops (" + shops.size() + "/" + store.settings().maxShops() + ")";
        } else {
            var words = Arrays.stream(args).map(w -> w.toLowerCase(Locale.ROOT)).toList();
            shops = store.find(s -> {
                String name = item(s).getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
                return words.stream().allMatch(name::contains);
            });
            title = "Shops for " + String.join(" ", args);
        }
        sender.sendRichMessage("<color:#ffa95e><bold><title>", Placeholder.unparsed("title", title));
        if (shops.isEmpty()) sender.sendRichMessage("<color:#b5b5b5>None.");
        for (Shop s : shops.subList(0, Math.min(10, shops.size()))) {
            sender.sendRichMessage("<color:#ffcf9e>" + (s.selling() ? "Selling" : "Buying") + " <white><count> <item></white> <color:#ececec>for <color:#ffa95e><price> "
                            + "<color:#b5b5b5>(<owner>, <where>)",
                    Placeholder.unparsed("count", String.valueOf(s.amount())), Placeholder.component("item", item(s).effectiveName()),
                    Placeholder.unparsed("price", Money.format(s.price())), Placeholder.unparsed("owner", ownerName(s)),
                    Placeholder.unparsed("where", s.chest().x() + ", " + s.chest().y() + ", " + s.chest().z() + " in " + s.chest().world()));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        return args.length == 1 && "mine".startsWith(args[0].toLowerCase(Locale.ROOT)) ? List.of("mine") : List.of();
    }
}
