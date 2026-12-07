package com.saltgranule.smpcore.shop;

import com.saltgranule.smpcore.economy.EconomyService;
import com.saltgranule.smpcore.economy.Money;
import com.saltgranule.smpcore.shop.SellPricing.Fatigue;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** Sells items from a range of inventory slots, with per-player diminishing returns. */
public final class SellService {

    public record Result(int items, long cents) { }

    // shortcut: fatigue is in memory only, so a restart resets it; persist it if players start timing sales around restarts.
    private final Map<UUID, Map<Material, Fatigue>> fatigue = new HashMap<>();
    private final ShopCatalog catalog;
    private final EconomyService economy;
    private final SellPricing pricing;
    private final WeeklyDeals deals;

    public SellService(ShopCatalog catalog, EconomyService economy, SellPricing pricing, WeeklyDeals deals) {
        this.catalog = catalog;
        this.deals = deals;
        this.economy = economy;
        this.pricing = pricing;
    }

    /** Only plain, priced items: anything renamed, enchanted, damaged or holding contents is refused. */
    public boolean sellable(ItemStack item) {
        return item != null && !item.isEmpty() && catalog.price(item.getType()) != null && item.isSimilar(ItemStack.of(item.getType()));
    }

    public double multiplier(UUID player, Material material) {
        return pricing.multiplier(fatigue(player, material), System.currentTimeMillis());
    }

    /** What one unit sells for right now. */
    public long unitPrice(UUID player, Material material) {
        Long buy = base(material);
        return buy == null ? 0 : pricing.quote(buy, 1, fatigue(player, material), System.currentTimeMillis()).cents();
    }

    /** What selling slots [from, to] would pay, without selling. */
    public Result preview(UUID player, Inventory inv, int from, int to) {
        long now = System.currentTimeMillis();
        long total = 0;
        int items = 0;
        for (var e : count(inv, from, to).entrySet()) {
            total += pricing.quote(base(e.getKey()), e.getValue(), fatigue(player, e.getKey()), now).cents();
            items += e.getValue();
        }
        return new Result(items, total);
    }

    /** Sells every sellable stack in slots [from, to], pays the player and tells them the result. Unsellable items stay put. */
    public Result sell(Player player, Inventory inv, int from, int to) {
        Map<Material, Integer> counts = count(inv, from, to);
        if (counts.isEmpty()) {
            player.sendRichMessage("<color:#ff6e6e>Nothing here can be sold.");
            return new Result(0, 0);
        }
        long now = System.currentTimeMillis();
        Map<Material, Fatigue> mine = fatigue.computeIfAbsent(player.getUniqueId(), k -> new HashMap<>());
        long total = 0;
        int items = 0;
        for (var e : counts.entrySet()) {
            var quote = pricing.quote(base(e.getKey()), e.getValue(), mine.getOrDefault(e.getKey(), Fatigue.NONE), now);
            mine.put(e.getKey(), quote.after());
            total = Math.addExact(total, quote.cents());
            items += e.getValue();
        }
        for (int slot = from; slot <= to; slot++) {
            if (sellable(inv.getItem(slot))) inv.setItem(slot, null);
        }
        String note = counts.entrySet().stream().map(e -> e.getValue() + " " + e.getKey()).collect(Collectors.joining(", "));
        if (total > 0) economy.deposit(player.getUniqueId(), total, "/sell " + note);
        player.sendRichMessage("<color:#ececec>Sold <white><items> items</white> for <color:#ffa95e><amount>",
                Placeholder.unparsed("items", String.valueOf(items)), Placeholder.unparsed("amount", Money.format(total)));
        return new Result(items, total);
    }

    /** The price selling is based on: the buy price, raised for this week's deals. */
    private Long base(Material material) {
        Long buy = catalog.price(material);
        return buy == null ? null : Math.round(buy * deals.multiplier(material));
    }

    private Map<Material, Integer> count(Inventory inv, int from, int to) {
        Map<Material, Integer> counts = new LinkedHashMap<>();
        for (int slot = from; slot <= to; slot++) {
            ItemStack item = inv.getItem(slot);
            if (sellable(item)) counts.merge(item.getType(), item.getAmount(), Integer::sum);
        }
        return counts;
    }

    private Fatigue fatigue(UUID player, Material material) {
        return fatigue.getOrDefault(player, Map.of()).getOrDefault(material, Fatigue.NONE);
    }
}
