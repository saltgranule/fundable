package com.saltgranule.smpcore.shop;

import com.saltgranule.smpcore.core.Period;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Every rotation (a real week by default) a few items from the configured categories sell for more, each with its own
 * random bonus in [min, max]. The pick is seeded by the week number, so it's the same after a restart.
 */
public final class WeeklyDeals {

    private final List<Material> pool;
    private final int count;
    private final Period period;
    private final double minBonus;
    private final double maxBonus;
    private long cachedWeek = -1;
    private Map<Material, Double> cached = Map.of();

    public WeeklyDeals(ShopCatalog catalog, ConfigurationSection cfg) {
        Set<Material> items = new LinkedHashSet<>();
        List<String> ids = cfg.getStringList("categories");
        for (var c : catalog.categories()) if (ids.contains(c.id())) items.addAll(c.items());
        this.pool = List.copyOf(items);
        this.count = cfg.getInt("count", 5);
        this.period = Period.hours(cfg.getDouble("rotate-hours", 168));
        this.minBonus = cfg.getDouble("min-bonus", 0.17);
        this.maxBonus = Math.max(minBonus, cfg.getDouble("max-bonus", 0.47));
    }

    /** Announces the new deals in chat when a week rolls over. */
    public void start(Plugin plugin) {
        plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            long before = cachedWeek;
            deals();
            if (before != -1 && before != cachedWeek) {
                plugin.getServer().sendRichMessage("<color:#ffa95e><bold>Weekly deals</bold> <color:#ececec>A new week: " + cached.size()
                        + " items sell for up to " + percent(maxBonus) + " more. <color:#ffcf9e><click:run_command:'/shop'>[Open shop]</click>");
            }
        }, 20, 1200);
    }

    /** This week's deal items, best bonus first. */
    public List<Material> deals() {
        return List.copyOf(current().keySet());
    }

    public double multiplier(Material material) {
        return 1 + current().getOrDefault(material, 0.0);
    }

    /** "+31%" for a deal item. */
    public String percent(Material material) {
        return percent(current().getOrDefault(material, 0.0));
    }

    public String maxPercent() {
        return percent(maxBonus);
    }

    private static String percent(double bonus) {
        return "+" + Math.round(bonus * 100) + "%";
    }

    private Map<Material, Double> current() {
        long week = period.current();
        if (week != cachedWeek) {
            cached = pick(pool, week, count, minBonus, maxBonus);
            cachedWeek = week;
        }
        return cached;
    }

    /** Real time until the next rotation, like "2d 4h". */
    public String timeLeft() {
        return period.timeLeft();
    }

    /** {@code count} distinct items, each with a bonus in [min, max], best first. */
    static <T> Map<T, Double> pick(List<T> pool, long week, int count, double min, double max) {
        Random random = new Random(week * 0x9E3779B97F4A7C15L);
        List<T> copy = new ArrayList<>(pool);
        Collections.shuffle(copy, random);
        Map<T, Double> picked = new LinkedHashMap<>();
        copy.subList(0, Math.min(count, copy.size())).stream()
                .map(item -> Map.entry(item, Math.round((min + random.nextDouble() * (max - min)) * 100) / 100.0))
                .sorted(Map.Entry.<T, Double>comparingByValue().reversed())
                .forEach(e -> picked.put(e.getKey(), e.getValue()));
        return picked;
    }
}
