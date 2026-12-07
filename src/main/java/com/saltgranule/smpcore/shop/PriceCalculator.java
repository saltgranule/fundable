package com.saltgranule.smpcore.shop;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.function.Consumer;

/**
 * Prices crafted items from their ingredients, so the shop can never be arbitraged.
 * Pure logic on material names (no Bukkit), so it can be unit tested.
 */
public final class PriceCalculator {

    /** One recipe: {@code amount} of {@code result} from these ingredients. Each ingredient lists the materials that can fill that slot. */
    public record Recipe(String result, int amount, List<List<String>> ingredients) { }

    private PriceCalculator() { }

    /**
     * @param base   hand-set prices in cents; these never change
     * @param markup added on top of ingredient cost, e.g. 0.05 for 5%
     * @return base prices plus the cheapest recipe price for every item that can be made from priced items
     */
    public static Map<String, Long> compute(Map<String, Long> base, List<Recipe> recipes, double markup, double sellRatio, Consumer<String> warn) {
        Map<String, Long> prices = new HashMap<>(base);
        // Repeat until nothing gets cheaper: an item's best recipe may depend on items priced in a later pass.
        boolean changed = true;
        for (int pass = 0; changed && pass < 100; pass++) {
            changed = false;
            for (Recipe r : recipes) {
                if (base.containsKey(r.result())) continue;
                OptionalDouble cost = cost(r, prices);
                if (cost.isEmpty()) continue;
                long unit = Math.max(1, (long) Math.ceil(cost.getAsDouble() * (1 + markup) / r.amount()));
                Long current = prices.get(r.result());
                if (current == null || unit < current) {
                    prices.put(r.result(), unit);
                    changed = true;
                }
            }
        }
        // A hand-set price is exploitable if buying the ingredients costs less than selling the result pays.
        for (Recipe r : recipes) {
            Long price = base.get(r.result());
            if (price == null) continue;
            OptionalDouble cost = cost(r, prices);
            if (cost.isPresent() && cost.getAsDouble() / r.amount() < price * sellRatio) {
                warn.accept(String.format(Locale.US, "%s is priced %d cents but can be crafted for %.0f; buying, crafting and /selling it is profitable",
                        r.result(), price, cost.getAsDouble() / r.amount()));
            }
        }
        return prices;
    }

    private static OptionalDouble cost(Recipe recipe, Map<String, Long> prices) {
        double total = 0;
        for (List<String> options : recipe.ingredients()) {
            long cheapest = Long.MAX_VALUE;
            for (String option : options) {
                Long p = prices.get(option);
                if (p != null && p < cheapest) cheapest = p;
            }
            if (cheapest == Long.MAX_VALUE) return OptionalDouble.empty();
            total += cheapest;
        }
        return OptionalDouble.of(total);
    }
}
