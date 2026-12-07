package com.saltgranule.smpcore.shop;

import com.saltgranule.smpcore.core.Inventories;
import com.saltgranule.smpcore.economy.EconomyService;
import com.saltgranule.smpcore.economy.Money;
import com.saltgranule.smpcore.gui.Icons;
import com.saltgranule.smpcore.gui.Menu;
import com.saltgranule.smpcore.shop.ShopCatalog.Category;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** /shop: category list (plus most sold, weekly deals and trending) → item pages → quantity picker → buy. */
public final class ShopGui {

    private static final int[] CATEGORY_SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34};
    private static final int PAGE_SIZE = 45;
    private static final int[] AMOUNTS = {1, 8, 16, 32, 64};
    private static final int PREVIEW = 5;
    private static final int TOP_SOLD = 10;
    private static final int TRENDING = 5;

    private final ShopCatalog catalog;
    private final SellService sell;
    private final EconomyService economy;
    private final WeeklyDeals deals;
    private final long statsHours;
    private Consumer<Player> spawnerMenu;

    public ShopGui(ShopCatalog catalog, SellService sell, EconomyService economy, WeeklyDeals deals, long statsHours) {
        this.statsHours = statsHours;
        this.deals = deals;
        this.catalog = catalog;
        this.sell = sell;
        this.economy = economy;
    }

    public void openMain(Player player) {
        Menu menu = new Menu(6, "<color:#b5b5b5>Shop");
        List<Category> categories = catalog.categories();
        for (int i = 0; i < categories.size() && i < CATEGORY_SLOTS.length; i++) {
            Category c = categories.get(i);
            List<String> lore = new ArrayList<>();
            for (Material m : c.items().subList(0, Math.min(PREVIEW, c.items().size()))) lore.add("<color:#ececec><lang:" + m.translationKey() + ">");
            if (c.items().size() > PREVIEW) lore.add("<color:#b5b5b5>and " + (c.items().size() - PREVIEW) + " more");
            lore.add("");
            lore.add("<color:#ffcf9e>Click to browse <color:#b5b5b5>(/shop " + (i + 1) + ")");
            menu.button(CATEGORY_SLOTS[i], Icons.named(c.icon(), c.name(), lore.toArray(String[]::new)), p -> openCategory(p, c, 0));
        }
        menu.button(3, mostSoldIcon(), p -> openList(p, "Most sold", sell.topSold(TOP_SOLD).stream().map(Map.Entry::getKey).toList()));
        menu.button(4, Icons.named(Material.CLOCK, "<color:#ffa95e><bold>Weekly deals",
                "<color:#ececec>" + deals.deals().size() + " items sell for up to <color:#ffa95e>" + deals.maxPercent() + "<color:#ececec> more this week",
                "<color:#b5b5b5>New deals in " + deals.daysLeft() + " Minecraft day(s)", "", "<color:#ffcf9e>Click to view"), p -> openList(p, "Weekly deals", deals.deals()));
        menu.button(5, trendingIcon(), p -> {
            List<Material> items = new ArrayList<>(sell.trending(TRENDING, true));
            items.addAll(sell.trending(TRENDING, false));
            openList(p, "Trending", items);
        });
        menu.button(49, balanceIcon(player), null);
        if (spawnerMenu != null) menu.button(40, Icons.named(Material.SPAWNER, "<color:#ffa95e>Spawners", "<color:#ececec>Stack them for bigger farms", "", "<color:#ffcf9e>Click to browse"), spawnerMenu);
        menu.open(player);
    }

    /** /shop &lt;number|name&gt;: straight to a category, or the main menu if there's no match. */
    public void open(Player player, String category) {
        List<Category> categories = catalog.categories();
        for (int i = 0; i < categories.size(); i++) {
            Category c = categories.get(i);
            if (category.equals(String.valueOf(i + 1)) || category.equalsIgnoreCase(c.id())) {
                openCategory(player, c, 0);
                return;
            }
        }
        player.sendRichMessage("<color:#ff6e6e>No shop category <white><name></white>.", Placeholder.unparsed("name", category));
        openMain(player);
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

    private ItemStack trendingIcon() {
        List<String> lore = new ArrayList<>(List.of("<color:#ececec>Sell prices move as players sell.", "", "<color:#ececec>Highest sell prices"));
        trendingLines(lore, sell.trending(TRENDING, true));
        lore.add("");
        lore.add("<color:#ececec>Lowest sell prices");
        trendingLines(lore, sell.trending(TRENDING, false));
        lore.add("");
        lore.add("<color:#ffcf9e>Click to view");
        return Icons.named(Material.SPYGLASS, "<color:#ffa95e><bold>Trending", lore.toArray(String[]::new));
    }

    private void trendingLines(List<String> lore, List<Material> items) {
        for (int i = 0; i < items.size(); i++) {
            Material m = items.get(i);
            lore.add("<color:#ffcf9e>" + (i + 1) + ". <white><lang:" + m.translationKey() + "> " + SellService.change(sell.multiplier(m))
                    + " <color:#b5b5b5>(" + Money.compact(sell.price(m, m.getMaxStackSize())) + "/stack)");
        }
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
                "<color:#ececec>Sell: <color:#ffa95e>" + Money.format(sell.price(material, amount)) + " " + SellService.change(sell.multiplier(material))));
        if (deals.multiplier(material) > 1) lore.add("<color:#ffa95e><bold>Weekly deal: " + deals.percent(material) + " sell price");
        lore.add("");
        lore.add(action);
        return Icons.withLore(material, amount, lore.toArray(String[]::new));
    }

    private ItemStack balanceIcon(Player player) {
        return Icons.named(Material.GOLD_INGOT, "<color:#ffa95e>Balance: " + Money.format(economy.balance(player.getUniqueId())));
    }
}
