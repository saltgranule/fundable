package com.saltgranule.smpcore.shop;

import com.saltgranule.smpcore.core.Inventories;
import com.saltgranule.smpcore.economy.EconomyService;
import com.saltgranule.smpcore.economy.Money;
import com.saltgranule.smpcore.gui.Icons;
import com.saltgranule.smpcore.gui.Menu;
import com.saltgranule.smpcore.shop.ShopCatalog.Category;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** /shop: category list (plus search, most sold and the market: deals, rising, crashed) → item pages → quantity picker → buy. */
public final class ShopGui implements Listener {

    private static final int PAGE_SIZE = 45;
    private static final int[] AMOUNTS = {1, 8, 16, 32, 64};
    private static final int PREVIEW = 5;
    private static final int TOP_SOLD = 10;
    private static final int TRENDING = 5;

    private final Plugin plugin;
    private final ShopCatalog catalog;
    private final SellService sell;
    private final EconomyService economy;
    private final WeeklyDeals deals;
    private final long statsHours;
    private Consumer<Player> spawnerMenu;
    private Consumer<Player> tokenMenu;
    private final Set<UUID> searching = ConcurrentHashMap.newKeySet(); // read on the async chat thread

    public ShopGui(Plugin plugin, ShopCatalog catalog, SellService sell, EconomyService economy, WeeklyDeals deals, long statsHours) {
        this.plugin = plugin;
        this.statsHours = statsHours;
        this.deals = deals;
        this.catalog = catalog;
        this.sell = sell;
        this.economy = economy;
    }

    public void openMain(Player player) {
        List<Category> categories = catalog.categories();
        // categories fill the rows from the top and may spill into the first 2 slots of the bottom row, which holds the tools
        int rows = Math.min(6, Math.max(2, (categories.size() + 6) / 9 + 1));
        int bottom = (rows - 1) * 9;
        Menu menu = new Menu(rows, "<color:#b5b5b5>Shop");
        for (int i = 0; i < categories.size() && i < bottom + 2; i++) {
            Category c = categories.get(i);
            List<String> lore = new ArrayList<>();
            for (Material m : c.items().subList(0, Math.min(PREVIEW, c.items().size()))) lore.add("<color:#ececec><lang:" + m.translationKey() + ">");
            if (c.items().size() > PREVIEW) lore.add("<color:#b5b5b5>and " + (c.items().size() - PREVIEW) + " more");
            lore.add("");
            lore.add("<color:#ffcf9e>Click to browse <color:#b5b5b5>(/shop " + (i + 1) + ")");
            menu.button(i, Icons.named(c.icon(), c.name(), lore.toArray(String[]::new)), p -> openCategory(p, c, 0));
        }
        menu.button(bottom + 3, mostSoldIcon(), p -> openList(p, "Most sold", sell.topSold(TOP_SOLD).stream().map(Map.Entry::getKey).toList()));
        menu.button(bottom + 4, Icons.named(Material.OAK_SIGN, "<color:#ffa95e><bold>Search", "<color:#ececec>Find any item by name.",
                "<color:#b5b5b5>Or type /shop <name>", "", "<color:#ffcf9e>Click, then type in chat"), p -> {
            p.closeInventory();
            searching.add(p.getUniqueId());
            p.sendRichMessage("<color:#ececec>Type what you're looking for in chat, or <white>cancel</white>.");
        });
        menu.button(bottom + 5, marketIcon(), p -> openList(p, "Market", marketSections().stream().flatMap(List::stream).distinct().toList()));
        // right after the last category, so Spawners sits next to Spawn Eggs
        if (spawnerMenu != null) menu.button(Math.min(bottom + 2, categories.size()), Icons.named(Material.SPAWNER, "<color:#ffa95e><bold>Spawners", "<color:#ececec>Stack them for bigger farms", "", "<color:#ffcf9e>Click to browse"), spawnerMenu);
        if (tokenMenu != null) menu.button(Math.min(bottom + 2, categories.size()) + (spawnerMenu != null ? 1 : 0), Icons.named(Material.FEATHER,
                "<color:#ffa95e><bold>Tokens", "<color:#ececec>Fly time and wands", "", "<color:#ffcf9e>Click to browse"), tokenMenu);
        menu.button(bottom + 8, balanceIcon(player), null);
        menu.open(player);
    }

    /** Opens every shop item whose name has all the query's words, shortest names first so "diamond" finds Diamond before Diamond Sword. */
    public void search(Player player, String query) {
        String[] words = query.toLowerCase(Locale.ROOT).trim().split("\\s+");
        List<Material> found = catalog.categories().stream().flatMap(c -> c.items().stream()).distinct()
                .filter(m -> {
                    String name = m.name().toLowerCase(Locale.ROOT).replace('_', ' ');
                    return Arrays.stream(words).allMatch(name::contains);
                })
                .sorted(Comparator.comparingInt(m -> m.name().length()))
                .toList();
        if (found.isEmpty()) {
            player.sendRichMessage("<color:#ff6e6e>Nothing in the shop matches <white><query></white>.", Placeholder.unparsed("query", query));
            return;
        }
        openList(player, "<color:#b5b5b5>Search: <white>" + MiniMessage.miniMessage().escapeTags(query), found);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        if (!searching.remove(player.getUniqueId())) return;
        event.setCancelled(true);
        String text = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (text.equalsIgnoreCase("cancel") || text.isEmpty()) player.sendRichMessage("<color:#ececec>Search cancelled.");
            else search(player, text);
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        searching.remove(event.getPlayer().getUniqueId());
    }

    /** /shop &lt;number|name&gt;: straight to a category, or a search when no category matches. */
    public void open(Player player, String category) {
        List<Category> categories = catalog.categories();
        for (int i = 0; i < categories.size(); i++) {
            Category c = categories.get(i);
            if (category.equals(String.valueOf(i + 1)) || category.equalsIgnoreCase(c.id())) {
                openCategory(player, c, 0);
                return;
            }
        }
        search(player, category);
    }

    public List<String> categoryIds() {
        return catalog.categories().stream().map(Category::id).toList();
    }

    private ItemStack mostSoldIcon() {
        List<String> lore = new ArrayList<>(List.of("<color:#ececec>Money paid out server-wide, last " + statsHours + " hours", ""));
        var top = sell.topSold(TOP_SOLD);
        for (int i = 0; i < top.size(); i++) {
            Material m = top.get(i).getKey();
            lore.add("<color:#ffcf9e>" + (i + 1) + ". <white><lang:" + m.translationKey() + "> <color:#ffa95e>" + Money.compact(top.get(i).getValue())
                    + " <color:#b5b5b5>(" + Money.compact(sell.price(m, m.getMaxStackSize())) + "/stack)");
        }
        if (top.isEmpty()) lore.add("<color:#b5b5b5>Nothing sold yet.");
        lore.add("");
        lore.add("<color:#ffcf9e>Click to view");
        return Icons.named(Material.EMERALD, "<color:#ffa95e><bold>Most sold", lore.toArray(String[]::new));
    }

    /** Weekly deals, the 5 farmable items selling highest right now (deals aside) and the 5 lowest, all in one place. */
    private List<List<Material>> marketSections() {
        List<Material> dealItems = deals.deals();
        List<Material> rising = sell.trending(TRENDING + dealItems.size(), true).stream().filter(m -> !dealItems.contains(m) && sell.total(m) > 1.005).limit(TRENDING).toList();
        List<Material> crashed = sell.trending(TRENDING, false).stream().filter(m -> sell.total(m) < 0.995).toList();
        return List.of(dealItems, rising, crashed);
    }

    private ItemStack marketIcon() {
        var sections = marketSections();
        List<String> lore = new ArrayList<>(List.of("<color:#ececec>What's worth selling right now.", "<color:#b5b5b5>Prices include deals and the market.", ""));
        lore.add("<color:#ffa95e>This week's deals <color:#b5b5b5>(new in " + deals.timeLeft() + ")");
        marketLines(lore, sections.get(0), "No deals this week.");
        lore.add("");
        lore.add("<color:#ffa95e>Rising");
        marketLines(lore, sections.get(1), "Nothing above normal.");
        lore.add("");
        lore.add("<color:#ffa95e>Crashed");
        marketLines(lore, sections.get(2), "Nothing below normal.");
        lore.add("");
        lore.add("<color:#ffcf9e>Click to view");
        return Icons.named(Material.CLOCK, "<color:#ffa95e><bold>Market", lore.toArray(String[]::new));
    }

    private void marketLines(List<String> lore, List<Material> items, String empty) {
        if (items.isEmpty()) lore.add("<color:#b5b5b5>" + empty);
        for (Material m : items) {
            lore.add("<white><lang:" + m.translationKey() + "> " + SellService.change(sell.total(m))
                    + " <color:#b5b5b5>(" + Money.compact(sell.price(m, m.getMaxStackSize())) + "/stack)");
        }
    }

    /** Adds the Tokens button, next to Spawners (set by the tokens feature). */
    public void setTokenMenu(Consumer<Player> open) {
        this.tokenMenu = open;
    }

    /** Adds the Spawners button (set by the spawners feature). */
    public void setSpawnerMenu(Consumer<Player> open) {
        this.spawnerMenu = open;
    }

    private void openCategory(Player player, Category category, int page) {
        int pages = Math.max(1, (category.items().size() + PAGE_SIZE - 1) / PAGE_SIZE);
        Menu menu = new Menu(6, category.name() + " <color:#b5b5b5>(" + (page + 1) + "/" + pages + ")");
        List<Material> items = category.items();
        for (int i = 0; i < PAGE_SIZE && page * PAGE_SIZE + i < items.size(); i++) {
            Material m = items.get(page * PAGE_SIZE + i);
            menu.button(i, priceIcon(player, m, 1, "<color:#ffcf9e>Click to choose amount"), p -> openAmounts(p, category, page, m));
        }
        for (int slot = 45; slot < 54; slot++) menu.button(slot, Icons.filler(), null);
        menu.button(45, Icons.named(Material.ARROW, "<color:#ffcf9e>Back to categories"), this::openMain);
        if (page > 0) menu.button(48, Icons.named(Material.PAPER, "<color:#ffcf9e>Previous page"), p -> openCategory(p, category, page - 1));
        menu.button(49, balanceIcon(player), null);
        if (page + 1 < pages) menu.button(50, Icons.named(Material.PAPER, "<color:#ffcf9e>Next page"), p -> openCategory(p, category, page + 1));
        menu.open(player);
    }

    /** A short list of items (most sold, trending, deals) to buy from; Back returns to the main menu. */
    private void openList(Player player, String title, List<Material> items) {
        openCategory(player, new Category("list", title, Material.PAPER, items.stream().filter(m -> catalog.price(m) != null).toList()), 0);
    }

    private void openAmounts(Player player, Category category, int page, Material material) {
        Menu menu = new Menu(3, "<color:#b5b5b5>Buy");
        for (int i = 0; i < AMOUNTS.length; i++) {
            int amount = AMOUNTS[i];
            menu.button(11 + i, priceIcon(player, material, amount, "<color:#ffcf9e>Click to buy " + amount), p -> {
                buy(p, material, amount);
                openAmounts(p, category, page, material); // refresh balance
            });
        }
        menu.button(18, Icons.named(Material.ARROW, "<color:#ffcf9e>Back"), p -> openCategory(p, category, page));
        menu.button(22, balanceIcon(player), null);
        menu.open(player);
    }

    private void buy(Player player, Material material, int amount) {
        Long unit = catalog.price(material);
        if (unit == null) return;
        long cost = Math.multiplyExact(unit, amount);
        if (Inventories.space(player, ItemStack.of(material)) < amount) {
            player.sendRichMessage("<color:#ff6e6e>Not enough inventory space.");
            return;
        }
        if (!economy.withdraw(player.getUniqueId(), cost, "/shop buy " + amount + " " + material)) {
            player.sendRichMessage("<color:#ff6e6e>You need <amount>.", Placeholder.unparsed("amount", Money.format(cost)));
            return;
        }
        Inventories.give(player, ItemStack.of(material), amount);
        player.sendRichMessage("<color:#ececec>Bought <white><amount>x <item></white> for <color:#ffa95e><cost>",
                Placeholder.unparsed("amount", String.valueOf(amount)),
                Placeholder.component("item", Component.translatable(material)),
                Placeholder.unparsed("cost", Money.format(cost)));
    }

    private ItemStack priceIcon(Player player, Material material, int amount, String action) {
        long unit = catalog.price(material);
        List<String> lore = new ArrayList<>(List.of(
                "<color:#ececec>Buy: <color:#ffa95e>" + Money.format(unit * amount),
                "<color:#ececec>Sell: <color:#ffa95e>" + Money.format(sell.price(material, amount)) + " " + SellService.change(sell.total(material))));
        if (deals.multiplier(material) > 1) lore.add("<color:#ffa95e>Includes this week's deal (" + deals.percent(material) + ")");
        lore.add("");
        lore.add(action);
        return Icons.withLore(material, amount, lore.toArray(String[]::new));
    }

    private ItemStack balanceIcon(Player player) {
        return Icons.named(Material.GOLD_INGOT, "<color:#ffa95e>Balance: " + Money.format(economy.balance(player.getUniqueId())));
    }
}
