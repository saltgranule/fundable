package com.saltgranule.smpcore.shop;

import com.saltgranule.smpcore.core.Period;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Every rotation (a real week by default) a few items sell for more, each with its own random bonus in [min, max].
 * Items are picked per group (mob drops, crops, mining, wood), so every playstyle gets a deal each week.
 * The pick is seeded by the week number, so it's the same after a restart.
 */
public final class WeeklyDeals {

    private final Map<List<Material>, Integer> groups; // items → how many deals from them
    private final Period period;
    private final double minBonus;
    private final double maxBonus;
    private long cachedWeek = -1;
    private Map<Material, Double> cached = Map.of();

    /** {@code groups}: item lists (shop.weekly-deals.groups) and how many deals to pick from each. */
    public WeeklyDeals(Map<List<Material>, Integer> groups, ConfigurationSection cfg) {
        this.groups = groups;
        this.period = Period.hours(cfg.getDouble("rotate-hours", 168));
        this.minBonus = cfg.getDouble("min-bonus", 0.25);
        this.maxBonus = Math.max(minBonus, cfg.getDouble("max-bonus", 0.60));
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
            Map<Material, Double> picked = new LinkedHashMap<>();
            int g = 0;
            for (var group : groups.entrySet()) picked.putAll(pick(group.getKey(), week * 31 + g++, group.getValue(), minBonus, maxBonus));
            cached = new LinkedHashMap<>();
            picked.entrySet().stream().sorted(Map.Entry.<Material, Double>comparingByValue().reversed()).forEach(e -> cached.put(e.getKey(), e.getValue()));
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
