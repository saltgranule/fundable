package com.saltgranule.smpcore.skills;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * mcMMO-style active abilities, timing only (no Bukkit): right-click readies a tool for a few seconds, then breaking
 * or hitting with it activates that skill's ability for a length that grows with level, followed by a cooldown.
 * Tools and abilities are plain keys ("pickaxe", "mining"), since one tool can start different abilities later.
 */
public final class Abilities {

    public record Settings(long readyMs, long baseMs, int levelsPerSecond, long maxMs, long cooldownMs) { }

    /** What a right-click did. */
    public enum Ready { READIED, ALREADY_READY, TIRED }

    private final Settings settings;
    private final Map<UUID, Map<String, Long>> readyUntil = new HashMap<>();
    private final Map<UUID, Map<String, Long>> activeUntil = new HashMap<>();
    private final Map<UUID, Map<String, Long>> cooldownUntil = new HashMap<>();

    public Abilities(Settings settings) {
        this.settings = settings;
    }

    /** How long an ability lasts at this level. */
    public long length(int level) {
        return Math.min(settings.maxMs(), settings.baseMs() + 1000L * (level / Math.max(1, settings.levelsPerSecond())));
    }

    /** Readies {@code tool}, unless {@code ability} (what the tool would start) is cooling down or running. */
    public Ready ready(UUID player, String tool, String ability, long now) {
        if (cooldownLeft(player, ability, now) > 0) return Ready.TIRED;
        Map<String, Long> ready = readyUntil.computeIfAbsent(player, k -> new HashMap<>());
        if (ready.getOrDefault(tool, 0L) > now) return Ready.ALREADY_READY;
        ready.put(tool, now + settings.readyMs());
        return Ready.READIED;
    }

    /** Starts {@code ability} if {@code tool} is ready; returns its length in ms, or 0 if nothing started. */
    public long activate(UUID player, String tool, String ability, int level, long now) {
        Map<String, Long> ready = readyUntil.get(player);
        if (ready == null || ready.getOrDefault(tool, 0L) <= now || cooldownLeft(player, ability, now) > 0) return 0;
        ready.remove(tool);
        long length = length(level);
        activeUntil.computeIfAbsent(player, k -> new HashMap<>()).put(ability, now + length);
        // the cooldown counts from the end, so a long ability doesn't eat its own cooldown
        cooldownUntil.computeIfAbsent(player, k -> new HashMap<>()).put(ability, now + length + settings.cooldownMs());
        return length;
    }

    public boolean active(UUID player, String ability, long now) {
        return activeUntil.getOrDefault(player, Map.of()).getOrDefault(ability, 0L) > now;
    }

    /** Ms until the ability can be readied again (0 when it can). */
    public long cooldownLeft(UUID player, String ability, long now) {
        return Math.max(0, cooldownUntil.getOrDefault(player, Map.of()).getOrDefault(ability, 0L) - now);
    }

    /** Forgets a player's ready tools (they quit); running abilities and cooldowns stay, so relogging doesn't reset them. */
    public void forgetReady(UUID player) {
        readyUntil.remove(player);
    }
}
