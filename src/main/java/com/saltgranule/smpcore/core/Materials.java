package com.saltgranule.smpcore.core;

import org.bukkit.Material;

import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/** Config patterns: "DIAMOND" → [DIAMOND], "*_WOOL" → every wool. */
public final class Materials {

    private Materials() { }

    public static List<Material> items(String pattern, Logger log) {
        return expand(pattern, Material::isItem, log);
    }

    public static List<Material> blocks(String pattern, Logger log) {
        return expand(pattern, Material::isBlock, log);
    }

    private static List<Material> expand(String pattern, Predicate<Material> kind, Logger log) {
        if (!pattern.contains("*")) {
            Material m = Material.matchMaterial(pattern);
            if (m == null || !kind.test(m)) {
                log.warning("Unknown material '" + pattern + "', skipped");
                return List.of();
            }
            return List.of(m);
        }
        Pattern regex = Pattern.compile(pattern.toUpperCase().replace("*", ".*"));
        return Arrays.stream(Material.values())
                .filter(m -> kind.test(m) && !m.isAir() && !m.name().startsWith("LEGACY_") && regex.matcher(m.name()).matches())
                .toList();
    }
}
