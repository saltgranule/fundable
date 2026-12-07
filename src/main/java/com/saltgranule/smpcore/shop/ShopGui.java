package com.saltgranule.smpcore.shop;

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

import java.util.List;

/** /shop: category list → item pages → quantity picker → buy. */
public final class ShopGui {

    private static final int[] CATEGORY_SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34};
    private static final int PAGE_SIZE = 45;
    private static final int[] AMOUNTS = {1, 8, 16, 32, 64};

    private final ShopCatalog catalog;
    private final SellService sell;
    private final EconomyService economy;

    public ShopGui(ShopCatalog catalog, SellService sell, EconomyService economy) {
        this.catalog = catalog;
        this.sell = sell;
        this.economy = economy;
    }

    public void openMain(Player player) {
        Menu menu = new Menu(6, "<dark_gray>Shop");
        List<Category> categories = catalog.categories();
        for (int i = 0; i < categories.size() && i < CATEGORY_SLOTS.length; i++) {
            Category c = categories.get(i);
            menu.button(CATEGORY_SLOTS[i], Icons.named(c.icon(), c.name(), "<gray>" + c.items().size() + " items", "", "<yellow>Click to browse"),
                    p -> openCategory(p, c, 0));
        }
        menu.button(49, balanceIcon(player), null);
        menu.open(player);
    }

    private void openCategory(Player player, Category category, int page) {
        int pages = Math.max(1, (category.items().size() + PAGE_SIZE - 1) / PAGE_SIZE);
        Menu menu = new Menu(6, category.name() + " <dark_gray>(" + (page + 1) + "/" + pages + ")");
        List<Material> items = category.items();
        for (int i = 0; i < PAGE_SIZE && page * PAGE_SIZE + i < items.size(); i++) {
            Material m = items.get(page * PAGE_SIZE + i);
            menu.button(i, priceIcon(player, m, 1, "<yellow>Click to choose amount"), p -> openAmounts(p, category, page, m));
        }
        for (int slot = 45; slot < 54; slot++) menu.button(slot, Icons.filler(), null);
        menu.button(45, Icons.named(Material.ARROW, "<yellow>Back to categories"), this::openMain);
        if (page > 0) menu.button(48, Icons.named(Material.PAPER, "<yellow>Previous page"), p -> openCategory(p, category, page - 1));
        menu.button(49, balanceIcon(player), null);
        if (page + 1 < pages) menu.button(50, Icons.named(Material.PAPER, "<yellow>Next page"), p -> openCategory(p, category, page + 1));
        menu.open(player);
    }

    private void openAmounts(Player player, Category category, int page, Material material) {
        Menu menu = new Menu(3, "<dark_gray>Buy");
        for (int i = 0; i < AMOUNTS.length; i++) {
            int amount = AMOUNTS[i];
            menu.button(11 + i, priceIcon(player, material, amount, "<yellow>Click to buy " + amount), p -> {
                buy(p, material, amount);
                openAmounts(p, category, page, material); // refresh balance
            });
        }
        menu.button(18, Icons.named(Material.ARROW, "<yellow>Back"), p -> openCategory(p, category, page));
        menu.button(22, balanceIcon(player), null);
        menu.open(player);
    }

    private void buy(Player player, Material material, int amount) {
        Long unit = catalog.price(material);
        if (unit == null) return;
        long cost = Math.multiplyExact(unit, amount);
        if (space(player, material) < amount) {
            player.sendRichMessage("<red>Not enough inventory space.");
            return;
        }
        if (!economy.withdraw(player.getUniqueId(), cost, "/shop buy " + amount + " " + material)) {
            player.sendRichMessage("<red>You need <amount>.", Placeholder.unparsed("amount", Money.format(cost)));
            return;
        }
        for (int left = amount; left > 0; left -= material.getMaxStackSize()) {
            ItemStack stack = ItemStack.of(material, Math.min(left, material.getMaxStackSize()));
            player.getInventory().addItem(stack).values()
                    .forEach(overflow -> player.getWorld().dropItemNaturally(player.getLocation(), overflow)); // shouldn't happen after space()
        }
        player.sendRichMessage("<gray>Bought <white><amount>x <item></white> for <gold><cost>",
                Placeholder.unparsed("amount", String.valueOf(amount)),
                Placeholder.component("item", Component.translatable(material)),
                Placeholder.unparsed("cost", Money.format(cost)));
    }

    /** How many of this item fit in the player's main inventory. */
    private static int space(Player player, Material material) {
        ItemStack probe = ItemStack.of(material);
        int space = 0;
        for (ItemStack slot : player.getInventory().getStorageContents()) {
            if (slot == null || slot.isEmpty()) space += material.getMaxStackSize();
            else if (slot.isSimilar(probe)) space += Math.max(0, slot.getMaxStackSize() - slot.getAmount());
        }
        return space;
    }

    private ItemStack priceIcon(Player player, Material material, int amount, String action) {
        long unit = catalog.price(material);
        int percent = (int) Math.round(sell.multiplier(player.getUniqueId(), material) * 100);
        return Icons.withLore(material, amount,
                "<gray>Buy: <gold>" + Money.format(unit * amount),
                "<gray>Sell: <gold>" + Money.format(sell.unitPrice(player.getUniqueId(), material) * amount)
                        + (percent < 100 ? " <red>(" + percent + "% - sold a lot recently)" : ""),
                "",
                action);
    }

    private ItemStack balanceIcon(Player player) {
        return Icons.named(Material.GOLD_INGOT, "<gold>Balance: " + Money.format(economy.balance(player.getUniqueId())));
    }
}
