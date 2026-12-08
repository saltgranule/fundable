package com.saltgranule.smpcore.economy;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Money created, destroyed and moved between players over a period, summed from the audit log. No Bukkit here. */
public final class EconomyStats {

    public long in, out, transferred;
    public int transfers;
    public final Map<String, Long> sources = new HashMap<>(), sinks = new HashMap<>();

    /** Adds one audit row. "set" rows hold a new balance, not a change, so they aren't counted. */
    public void add(String type, long amount, String note) {
        switch (type) {
            case "create" -> { in += amount; sources.merge("starting balance", amount, Long::sum); }
            case "deposit" -> { in += amount; sources.merge(category(note), amount, Long::sum); }
            case "withdraw" -> { out += amount; sinks.merge(category(note), amount, Long::sum); }
            case "transfer" -> { transferred += amount; transfers++; }
            default -> { }
        }
    }

    /** "/sell 64 wheat" and "kit knight #3" group as "sell" and "kit". */
    static String category(String note) {
        if (note == null || note.isBlank()) return "other";
        String word = note.strip().split("\\s+")[0].replaceAll("^/|:$", "").toLowerCase(Locale.ROOT);
        return word.isEmpty() ? "other" : word;
    }

    /** The biggest entries first. */
    public static List<Map.Entry<String, Long>> top(Map<String, Long> map, int n) {
        return map.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder())).limit(n).toList();
    }
}
