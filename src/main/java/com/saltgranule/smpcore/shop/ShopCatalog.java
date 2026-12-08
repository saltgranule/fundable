package com.saltgranule.smpcore.shop;

import com.saltgranule.smpcore.core.Materials;
import com.saltgranule.smpcore.economy.Money;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.CookingRecipe;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.SmithingTransformRecipe;
import org.bukkit.inventory.StonecuttingRecipe;
import org.bukkit.inventory.TransmuteRecipe;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/** Item prices (from prices.yml + recipes) and shop categories (from shop.yml). */
public final class ShopCatalog {

    public record Category(String id, String name, Material icon, List<Material> items) { }

    private final Map<Material, Long> prices;
    private final List<Category> categories;

    private ShopCatalog(Map<Material, Long> prices, List<Category> categories) {
        this.prices = prices;
        this.categories = categories;
    }

    /** Buy price in cents, or null if the item can't be bought or sold. */
    public Long price(Material material) {
        return prices.get(material);
    }

    /** Every item with a price, including sell-only ones. */
    public java.util.Set<Material> priced() {
        return prices.keySet();
    }

    public List<Category> categories() {
        return categories;
    }

    public static ShopCatalog load(JavaPlugin plugin, double markup, double sellRatio) {
        Logger log = plugin.getLogger();
        // Prices added in a plugin update reach servers that kept an older prices.yml.
        var priceFile = ((com.saltgranule.smpcore.SMPCore) plugin).loadWithDefaults("prices.yml");
        priceFile.options().copyDefaults(true);
        var shopFile = yaml(plugin, "shop.yml");

        Map<String, Long> base = new HashMap<>();
        for (String key : priceFile.getKeys(false)) {
            long cents;
            try {
                cents = Money.parse(String.valueOf(priceFile.get(key)));
            } catch (IllegalArgumentException e) {
                log.warning("prices.yml: " + key + " has an invalid price, skipped");
                continue;
            }
            for (Material m : Materials.items(key, log)) base.put(m.name(), cents);
        }

        Map<String, Long> computed = PriceCalculator.compute(base, recipes(), markup, sellRatio, w -> log.warning("prices.yml: " + w));
        Map<Material, Long> prices = new EnumMap<>(Material.class);
        computed.forEach((name, cents) -> prices.put(Material.valueOf(name), cents));
        // Oxidised copper has no recipe (it ages in the world), so it's worth the same as the fresh item.
        for (Material m : Material.values()) {
            if (m.isLegacy() || prices.containsKey(m)) continue;
            String fresh = m.name().replaceFirst("^(WAXED_)?(EXPOSED|WEATHERED|OXIDIZED)_", "");
            if (fresh.equals(m.name())) continue;
            Long price = prices.get(Material.getMaterial(fresh));
            if (price == null) price = prices.get(Material.getMaterial(fresh + "_BLOCK")); // EXPOSED_COPPER -> COPPER_BLOCK
            if (price != null) prices.put(m, price);
        }
        for (String pattern : shopFile.getStringList("excluded")) Materials.items(pattern, log).forEach(prices::remove);

        List<Category> categories = new ArrayList<>();
        ConfigurationSection section = shopFile.getConfigurationSection("categories");
        for (String id : section == null ? Set.<String>of() : section.getKeys(false)) {
            ConfigurationSection c = section.getConfigurationSection(id);
            Set<Material> items = new LinkedHashSet<>();
            for (String pattern : c.getStringList("items")) {
                for (Material m : Materials.items(pattern, log)) {
                    if (prices.containsKey(m)) items.add(m);
                    else if (!pattern.contains("*")) log.warning("shop.yml: " + m + " in '" + id + "' has no price, skipped");
                }
            }
            Material icon = Material.matchMaterial(c.getString("icon", "CHEST"));
            categories.add(new Category(id, c.getString("name", id), icon == null ? Material.CHEST : icon, groupVariants(items)));
        }
        log.info("Shop loaded: " + prices.size() + " priced items in " + categories.size() + " categories");
        return new ShopCatalog(prices, categories);
    }

    /** Pulls each block's stairs, slabs, walls and fences up next to the block, keeping the listed order otherwise. */
    static List<Material> groupVariants(Collection<Material> items) {
        Map<String, List<Material>> families = new LinkedHashMap<>();
        for (Material m : items) families.computeIfAbsent(family(m.name()), k -> new ArrayList<>()).add(m);
        return families.values().stream().flatMap(List::stream).toList();
    }

    /** OAK_PLANKS, OAK_STAIRS and OAK_FENCE are all "OAK"; STONE_BRICKS and STONE_BRICK_WALL are both "STONE_BRICK". */
    static String family(String name) {
        String n = name.replaceFirst("_(STAIRS|SLAB|WALL|FENCE_GATE|FENCE)$", "").replaceFirst("_(PLANKS|BLOCK)$", "");
        return n.endsWith("S") ? n.substring(0, n.length() - 1) : n;
    }

    private static YamlConfiguration yaml(JavaPlugin plugin, String name) {
        File file = new File(plugin.getDataFolder(), name);
        if (!file.exists()) plugin.saveResource(name, false);
        return YamlConfiguration.loadConfiguration(file);
    }

    /** Every crafting, smelting and stonecutting recipe whose ingredients are plain materials. */
    private static List<PriceCalculator.Recipe> recipes() {
        List<PriceCalculator.Recipe> out = new ArrayList<>();
        var it = Bukkit.recipeIterator();
        while (it.hasNext()) {
            Recipe recipe = it.next();
            List<RecipeChoice> choices = switch (recipe) {
                case ShapedRecipe r -> Arrays.stream(String.join("", r.getShape()).split(""))
                        .map(c -> r.getChoiceMap().get(c.charAt(0)))
                        .filter(c -> c != null && c != RecipeChoice.empty())
                        .toList();
                case ShapelessRecipe r -> r.getChoiceList();
                case CookingRecipe<?> r -> List.of(r.getInputChoice());
                case StonecuttingRecipe r -> List.of(r.getInputChoice());
                case SmithingTransformRecipe r -> List.of(r.getTemplate(), r.getBase(), r.getAddition());
                case TransmuteRecipe r -> List.of(r.getInput(), r.getMaterial());
                default -> null;
            };
            if (choices == null || choices.isEmpty()) continue;
            List<List<String>> ingredients = new ArrayList<>();
            for (RecipeChoice choice : choices) {
                if (!(choice instanceof RecipeChoice.MaterialChoice mc)) {
                    ingredients = null; // exact-item ingredients (custom items) can't be priced
                    break;
                }
                ingredients.add(mc.getChoices().stream().map(Material::name).toList());
            }
            if (ingredients != null) out.add(new PriceCalculator.Recipe(recipe.getResult().getType().name(), recipe.getResult().getAmount(), ingredients));
        }
        return out;
    }
}
