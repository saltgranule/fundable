package com.saltgranule.smpcore.skills;

import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.title.Title;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.plugin.java.JavaPlugin;

import net.kyori.adventure.bossbar.BossBar;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Levels, XP gain (with notifications) and skill settings from skills.yml. */
public final class SkillService implements Listener {

    private final JavaPlugin plugin;
    private final SkillStore store;
    private final SkillCurve curve;
    private final YamlConfiguration cfg;
    private final NamespacedKey healthKey;
    private static final int BAR_SECONDS = 3;
    private final Map<UUID, BossBar> bars = new HashMap<>();
    private final Map<UUID, Long> hideAt = new HashMap<>();
    /** XP gained since the bar appeared, so the bar shows one running total instead of flickering "+1 XP". */
    private final Map<UUID, Long> barTotal = new HashMap<>();
    private final Map<UUID, Skill> barSkill = new HashMap<>();

    private final java.util.function.DoubleSupplier event; // an admin's event XP multiplier, 1 when none is running

    public SkillService(JavaPlugin plugin, SkillStore store, YamlConfiguration cfg, java.util.function.DoubleSupplier event) {
        this.event = event;
        this.plugin = plugin;
        this.store = store;
        this.cfg = cfg;
        this.curve = new SkillCurve(cfg.getDouble("curve-base", 20), cfg.getDouble("curve-exponent", 1.5), cfg.getInt("bonus-max-level", 100));
        this.healthKey = new NamespacedKey(plugin, "endurance_health");
        this.abilitiesOffKey = new NamespacedKey(plugin, "abilities_off");
        var a = cfg.getConfigurationSection("abilities");
        this.abilities = new Abilities(new Abilities.Settings((long) (a.getDouble("ready-seconds") * 1000), (long) (a.getDouble("base-seconds") * 1000),
                a.getInt("levels-per-second"), (long) (a.getDouble("max-seconds") * 1000), (long) (a.getDouble("cooldown-seconds") * 1000)));
    }

    private final Abilities abilities;

    public Abilities abilities() { return abilities; }

    /** Whether right-clicking with a tool readies its ability (on unless the player turned it off with /skills abilities). */
    public boolean abilitiesOn(Player player) {
        return !player.getPersistentDataContainer().has(abilitiesOffKey);
    }

    /** Flips {@link #abilitiesOn}; returns the new state. Kept in the player's data, so it survives restarts. */
    public boolean toggleAbilities(Player player) {
        var data = player.getPersistentDataContainer();
        if (data.has(abilitiesOffKey)) data.remove(abilitiesOffKey);
        else data.set(abilitiesOffKey, org.bukkit.persistence.PersistentDataType.BOOLEAN, true);
        return abilitiesOn(player);
    }

    private final NamespacedKey abilitiesOffKey;

    static net.kyori.adventure.text.Component text(String miniMessage, net.kyori.adventure.text.minimessage.tag.resolver.TagResolver... resolvers) {
        return MiniMessage.miniMessage().deserialize(miniMessage, resolvers);
    }

    public void start() {
        plugin.getServer().getScheduler().runTaskTimer(plugin, store::flush, 1200, 1200);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::hideExpiredBars, 10, 10);
    }

    public SkillCurve curve() { return curve; }

    public YamlConfiguration config() { return cfg; }

    public long xp(Player player, Skill skill) {
        return xp(player.getUniqueId(), skill);
    }

    public long xp(UUID player, Skill skill) {
        return store.xp(player, skill.key());
    }

    public int level(Player player, Skill skill) {
        return level(player.getUniqueId(), skill);
    }

    public int level(UUID player, Skill skill) {
        return curve.level(xp(player, skill));
    }

    /** Puts the player at the start of {@code level}, for admin fixes. */
    public void setLevel(UUID player, Skill skill, int level) {
        store.set(player, skill.key(), curve.start(level));
    }

    /** Power level: every skill's level added up, like mcMMO's. */
    public int power(UUID player) {
        int sum = 0;
        for (Skill s : Skill.values()) sum += level(player, s);
        return sum;
    }

    /** Everyone with any skill XP. */
    public java.util.Set<UUID> players() {
        return store.players();
    }

    /** level / max level, 0.0–1.0. Bonuses scale with this. */
    public double progress(Player player, Skill skill) {
        return progress(player.getUniqueId(), skill);
    }

    public double progress(UUID player, Skill skill) {
        return curve.progress(level(player, skill));
    }

    /** A skill setting scaled by the player's level: value at max level × progress. */
    public double scaled(Player player, Skill skill, String setting) {
        return scaled(player.getUniqueId(), skill, setting);
    }

    public double scaled(UUID player, Skill skill, String setting) {
        return cfg.getDouble(skill.key() + "." + setting) * progress(player, skill);
    }

    private final Map<UUID, Map<String, Double>> meters = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * A bonus that builds up instead of being rolled for: each call adds the setting's level-scaled value to the
     * player's meter, and every whole 1 pays out. At 0.25 the bonus lands exactly every 4th time, never by luck.
     * Returns how many whole bonuses paid out (usually 0 or 1). Meters live in memory; a restart only loses part of one.
     */
    public int buildUp(Player player, Skill skill, String setting) {
        return buildUp(player, skill.key() + "." + setting, scaled(player, skill, setting));
    }

    /** {@link #buildUp(Player, Skill, String)} with the amount to add given directly. */
    public int buildUp(Player player, String key, double add) {
        return SkillCurve.payout(meters.computeIfAbsent(player.getUniqueId(), id -> new java.util.concurrent.ConcurrentHashMap<>()), key, add);
    }

    /**
     * An ability's multiplier (x3 drops...) at the player's level: 1 at level 0, the setting at the bonus cap.
     * Growing it keeps abilities from doubling a new player's income the moment they unlock.
     */
    public double abilityTimes(UUID player, Skill skill, String setting) {
        return 1 + (setting(skill, setting) - 1) * progress(player, skill);
    }

    public double setting(Skill skill, String setting) {
        return cfg.getDouble(skill.key() + "." + setting);
    }

    /**
     * Not every action pays: XP lands with the skill's xp-chance, scaled up by 1/chance so the average
     * rate stays the same, then wobbled by ±xp-variance. Fewer, bigger gains also mean fewer boss bar pops.
     */
    public void give(Player player, Skill skill, double amount) {
        var random = ThreadLocalRandom.current();
        double chance = cfg.getDouble(skill.key() + ".xp-chance", cfg.getDouble("xp-chance", 1));
        if (chance <= 0 || random.nextDouble() >= chance) return;
        amount = amount / chance * (1 + (random.nextDouble() * 2 - 1) * cfg.getDouble("xp-variance", 0)) * event.getAsDouble();
        int before = level(player, skill);
        long added = store.add(player.getUniqueId(), skill.key(), Math.round(amount), System.currentTimeMillis(), event.getAsDouble());
        if (added <= 0) return;
        int after = level(player, skill);
        showBar(player, skill, added, after);
        if (after > before) {
            player.showTitle(Title.title(
                    MiniMessage.miniMessage().deserialize("<color:#ffa95e><bold>" + skill.displayName + " " + after),
                    MiniMessage.miniMessage().deserialize("<color:#ffcf9e>Level up! <color:#ececec>/skills to see your bonuses")));
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1, 1.2f);
            // any milestone passed by this gain, even if a big gain skipped a level
            int milestone = cfg.getIntegerList("announce-levels").stream().filter(m -> m > before && m <= after).max(Integer::compare).orElse(0);
            if (milestone > 0) {
                plugin.getServer().sendRichMessage("<color:#ffa95e><bold>Skills</bold></color> <color:#ffcf9e><name></color> <color:#ececec>reached <color:#ffa95e><skill> <level></color>!",
                        Placeholder.unparsed("name", player.getName()),
                        Placeholder.unparsed("skill", skill.displayName),
                        Placeholder.unparsed("level", String.valueOf(milestone)));
            }
            if (skill == Skill.ENDURANCE) applyHealth(player);
        }
    }

    /** Green boss bar: skill, level and progress to the next level. One per player, hidden a few seconds after the last gain. */
    private void showBar(Player player, Skill skill, long added, int level) {
        long into = xp(player, skill) - curve.start(level);
        long span = curve.next(level) - curve.start(level);
        UUID id = player.getUniqueId();
        if (barSkill.put(id, skill) != skill || !hideAt.containsKey(id)) barTotal.remove(id);
        long total = barTotal.merge(id, added, Long::sum);
        var title = MiniMessage.miniMessage().deserialize(
                "<color:#ffa95e><skill> <white><level></white> <color:#ececec>+<added> XP <color:#b5b5b5>(<progress>)",
                Placeholder.unparsed("skill", skill.displayName),
                Placeholder.unparsed("level", String.valueOf(level)),
                Placeholder.unparsed("added", String.valueOf(total)),
                Placeholder.unparsed("progress", String.format(Locale.US, "%,d/%,d", into, span)));
        float progress = span <= 0 ? 1f : Math.max(0f, Math.min(1f, (float) into / span));
        BossBar bar = bars.computeIfAbsent(id, k -> BossBar.bossBar(title, progress, BossBar.Color.GREEN, BossBar.Overlay.PROGRESS));
        bar.name(title);
        bar.progress(progress);
        player.showBossBar(bar);
        hideAt.put(player.getUniqueId(), System.currentTimeMillis() + BAR_SECONDS * 1000L);
    }

    private void hideExpiredBars() {
        long now = System.currentTimeMillis();
        hideAt.entrySet().removeIf(e -> {
            if (e.getValue() > now) return false;
            Player p = plugin.getServer().getPlayer(e.getKey());
            BossBar bar = bars.get(e.getKey());
            if (p != null && bar != null) p.hideBossBar(bar);
            barTotal.remove(e.getKey());
            return true;
        });
    }

    /** Endurance: +1 heart per 25 levels (by default) up to the bonus cap, as an attribute modifier so it stacks with everything else. */
    private void applyHealth(Player player) {
        var attribute = player.getAttribute(Attribute.MAX_HEALTH);
        if (attribute == null) return;
        attribute.removeModifier(healthKey);
        int hearts = Math.min(level(player, Skill.ENDURANCE), curve.bonusLevel()) / Math.max(1, cfg.getInt("endurance.levels-per-heart", 25));
        if (hearts > 0) attribute.addModifier(new AttributeModifier(healthKey, hearts * 2.0, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.ANY));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        applyHealth(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        bars.remove(event.getPlayer().getUniqueId());
        hideAt.remove(event.getPlayer().getUniqueId());
        barTotal.remove(event.getPlayer().getUniqueId());
        barSkill.remove(event.getPlayer().getUniqueId());
        store.flush();
    }

    /** Saves everything (shutdown). */
    public void flush() {
        store.flush();
    }
}
