package com.saltgranule.smpcore.shop;

import com.saltgranule.smpcore.economy.EconomyService;
import com.saltgranule.smpcore.economy.Money;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Sells items from a range of inventory slots at the shared market price. */
public final class SellService {

    /** One item type in a sale: what it pays and its total multiplier (deal × market) before the sale. */
    public record Line(Material item, int amount, long cents, double multiplier) { }

    public record Result(int items, long cents, List<Line> lines) { }

    private final ShopCatalog catalog;
    private final EconomyService economy;
    private final Market market;
    private final WeeklyDeals deals;
    private final List<Material> gatherables;
    private final java.util.function.DoubleSupplier event; // an admin's event multiplier, 1 when none is running

    public SellService(ShopCatalog catalog, EconomyService economy, Market market, WeeklyDeals deals, List<Material> gatherables,
                       java.util.function.DoubleSupplier event) {
        this.event = event;
        this.gatherables = gatherables;
        this.catalog = catalog;
        this.deals = deals;
        this.economy = economy;
        this.market = market;
    }

    /** Only plain, priced items: anything renamed, enchanted, damaged or holding contents is refused. */
    public boolean sellable(ItemStack item) {
        return item != null && !item.isEmpty() && catalog.price(item.getType()) != null && item.isSimilar(ItemStack.of(item.getType()));
    }

    /** The item's market multiplier now (1 = normal). */
    public double multiplier(Material material) {
        return market.multiplier(material.name(), System.currentTimeMillis());
    }

    /** Everything that changes the sell price right now, against normal: weekly deal × event × market. */
    public double total(Material material) {
        return deals.multiplier(material) * event.getAsDouble() * multiplier(material);
    }

    /** What {@code amount} sells for right now, counting the price drop the sale itself causes. */
    public long price(Material material, int amount) {
        Long buy = base(material);
        return buy == null ? 0 : market.quote(material.name(), buy, amount, System.currentTimeMillis());
    }

    /** What selling slots [from, to] would pay, without selling. */
    public Result preview(Inventory inv, int from, int to) {
        long now = System.currentTimeMillis();
        List<Line> lines = new ArrayList<>();
        for (var e : count(inv, from, to).entrySet()) {
            String item = e.getKey().name();
            lines.add(new Line(e.getKey(), e.getValue(), market.quote(item, base(e.getKey()), e.getValue(), now), total(e.getKey())));
        }
        return result(lines);
    }

    /** Sells every sellable stack in slots [from, to], pays the player and tells them the result. Unsellable items stay put. */
    public Result sell(Player player, Inventory inv, int from, int to) {
        Map<Material, Integer> counts = count(inv, from, to);
        if (counts.isEmpty()) {
            player.sendRichMessage("<color:#ff6e6e>Nothing here can be sold.");
            return new Result(0, 0, List.of());
        }
        long now = System.currentTimeMillis();
        List<Line> lines = new ArrayList<>();
        for (var e : counts.entrySet()) {
            String item = e.getKey().name();
            double before = total(e.getKey());
            lines.add(new Line(e.getKey(), e.getValue(), market.sell(item, base(e.getKey()), e.getValue(), now), before));
        }
        for (int slot = from; slot <= to; slot++) {
            if (sellable(inv.getItem(slot))) inv.setItem(slot, null);
        }
        Result result = result(lines);
        String note = counts.entrySet().stream().map(e -> e.getValue() + " " + e.getKey()).collect(Collectors.joining(", "));
        if (result.cents() > 0) economy.deposit(player.getUniqueId(), result.cents(), "/sell " + note);
        Component details = MiniMessage.miniMessage().deserialize(String.join("\n", describe(result, 20)));
        player.sendMessage(MiniMessage.miniMessage().deserialize(
                "<color:#ececec>Sold <white><items> items</white> for <color:#ffa95e><amount></color> <color:#b5b5b5>(hover for details)",
                Placeholder.unparsed("items", String.valueOf(result.items())), Placeholder.unparsed("amount", Money.format(result.cents())))
                .hoverEvent(details));
        return result;
    }

    /** Lines like "64x Carrot $11.20 -12%", biggest first, for lore and hovers. */
    public static List<String> describe(Result result, int max) {
        List<String> out = new ArrayList<>();
        for (Line l : result.lines().subList(0, Math.min(max, result.lines().size()))) {
            out.add("<white>" + l.amount() + "x <lang:" + l.item().translationKey() + "> <color:#ffa95e>" + Money.format(l.cents()) + " " + change(l.multiplier()));
        }
        if (result.lines().size() > max) out.add("<color:#b5b5b5>and " + (result.lines().size() - max) + " more");
        return out;
    }

    /** "+12%" in green or "-12%" in red against the normal price; empty when it's about normal. */
    public static String change(double multiplier) {
        long percent = Math.round((multiplier - 1) * 100);
        if (percent == 0) return "";
        return percent > 0 ? "<color:#6fdc8c>+" + percent + "%" : "<color:#ff6e6e>" + percent + "%";
    }

    /** The {@code count} items that paid out the most over the stats window. */
    public List<Map.Entry<Material, Long>> topSold(int count) {
        List<Map.Entry<Material, Long>> out = new ArrayList<>();
        for (var e : market.topSold(System.currentTimeMillis(), count)) {
            Material m = Material.matchMaterial(e.getKey());
            if (m != null && catalog.price(m) != null) out.add(Map.entry(m, e.getValue()));
        }
        return out;
    }

    /** The {@code count} items with the highest (or lowest) total multiplier right now, among farmable items and anything sold lately. */
    public List<Material> trending(int count, boolean highest) {
        Set<Material> candidates = new LinkedHashSet<>(gatherables);
        topSold(100).forEach(e -> candidates.add(e.getKey()));
        Comparator<Material> byMultiplier = Comparator.comparingDouble(this::total);
        return candidates.stream().filter(m -> catalog.price(m) != null).sorted(highest ? byMultiplier.reversed() : byMultiplier).limit(count).toList();
    }

    private static Result result(List<Line> lines) {
        lines.sort(Comparator.comparingLong(Line::cents).reversed());
        return new Result(lines.stream().mapToInt(Line::amount).sum(), lines.stream().mapToLong(Line::cents).sum(), lines);
    }

    /** The price selling is based on: the buy price, raised for this week's deals. */
    private Long base(Material material) {
        Long buy = catalog.price(material);
        return buy == null ? null : Math.round(buy * deals.multiplier(material) * event.getAsDouble());
    }

    private Map<Material, Integer> count(Inventory inv, int from, int to) {
        Map<Material, Integer> counts = new LinkedHashMap<>();
        for (int slot = from; slot <= to; slot++) {
            ItemStack item = inv.getItem(slot);
            if (sellable(item)) counts.merge(item.getType(), item.getAmount(), Integer::sum);
        }
        return counts;
    }
}
