package com.saltgranule.smpcore.scoreboard;

import com.saltgranule.smpcore.economy.EconomyService;
import com.saltgranule.smpcore.economy.EconomyService.Account;
import com.saltgranule.smpcore.economy.Money;
import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Right-side sidebar (name, money, biome, rank, quest) and the tab list header/footer. Lines are edited in place (no flicker). */
public final class ScoreboardService implements Listener {

    private static final String OBJECTIVE = "smpcore";
    private static final int RANK_REFRESH_TICKS = 600; // ranking every player is the costly part, so every 30s

    private final JavaPlugin plugin;
    private final EconomyService economy;
    private final NamespacedKey hiddenKey;
    private final Function<Player, Component> names; // the player's name with their /tag style
    private final Function<Player, TagResolver> quests; // <quest>, <quest_progress> and <claim>
    private final Function<Player, net.kyori.adventure.text.format.TextColor> tint; // the claim's colour, or null
    private final java.util.function.Supplier<String> event; // the running event, "" when none
    private final TagResolver server;
    private final Component title;
    private final List<String> lines;
    private final String tabHeader;
    private final String tabFooter;
    private Map<UUID, Integer> ranks = Map.of();

    public ScoreboardService(JavaPlugin plugin, EconomyService economy, Function<Player, Component> names, Function<Player, TagResolver> quests,
                             Function<Player, net.kyori.adventure.text.format.TextColor> tint, java.util.function.Supplier<String> event) {
        this.event = event;
        this.plugin = plugin;
        this.tint = tint;
        this.names = names;
        this.quests = quests;
        this.economy = economy;
        this.hiddenKey = new NamespacedKey(plugin, "scoreboard_hidden");
        var cfg = plugin.getConfig();
        this.server = TagResolver.resolver(
                Placeholder.unparsed("server", cfg.getString("server.name", "")),
                Placeholder.unparsed("ip", cfg.getString("server.ip", "")));
        this.title = MiniMessage.miniMessage().deserialize(cfg.getString("scoreboard.title", "<server>"), server);
        this.lines = cfg.getStringList("scoreboard.lines");
        this.tabHeader = cfg.getString("tablist.header", "");
        this.tabFooter = cfg.getString("tablist.footer", "");
    }

    public void start() {
        var scheduler = plugin.getServer().getScheduler();
        scheduler.runTaskTimer(plugin, this::refreshRanks, 0, RANK_REFRESH_TICKS);
        scheduler.runTaskTimer(plugin, () -> plugin.getServer().getOnlinePlayers().forEach(this::render), 1,
                Math.max(1, plugin.getConfig().getInt("scoreboard.update-ticks", 20)));
    }

    /** 1-based rank by balance, or 0 if not ranked yet. */
    public int rank(UUID player) {
        return ranks.getOrDefault(player, 0);
    }

    /** Returns true if the scoreboard is now shown. Saved on the player, so it survives restarts. */
    public boolean toggle(Player player) {
        var data = player.getPersistentDataContainer();
        if (data.has(hiddenKey)) {
            data.remove(hiddenKey);
            render(player);
            return true;
        }
        data.set(hiddenKey, PersistentDataType.BOOLEAN, true);
        player.setScoreboard(plugin.getServer().getScoreboardManager().getMainScoreboard());
        return false;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        refreshRanks(); // so a new player sees their rank immediately
        render(event.getPlayer());
    }

    private void refreshRanks() {
        List<Account> top = economy.top();
        Map<UUID, Integer> fresh = new HashMap<>();
        for (int i = 0; i < top.size(); i++) fresh.put(top.get(i).id(), i + 1);
        ranks = fresh;
    }

    private void render(Player player) {
        Key biome = player.getWorld().getBiome(player.getLocation()).key();
        int rank = rank(player.getUniqueId());
        TagResolver placeholders = TagResolver.resolver(server, quests.apply(player),
                Placeholder.component("name", names.apply(player)),
                Placeholder.unparsed("money", Money.format(economy.balance(player.getUniqueId()))),
                Placeholder.component("biome", biomeName(biome)),
                Placeholder.unparsed("rank", rank == 0 ? "-" : String.valueOf(rank)),
                Placeholder.unparsed("event", event.get()));
        boolean noEvent = event.get().isEmpty();
        player.sendPlayerListHeaderAndFooter(MiniMessage.miniMessage().deserialize(tabHeader, placeholders),
                MiniMessage.miniMessage().deserialize(tabFooter, placeholders));
        if (player.getPersistentDataContainer().has(hiddenKey)) return;
        Objective objective = objective(player);
        var color = tint.apply(player);
        objective.displayName(color == null ? title : tinted(title, color));
        for (int i = 0; i < lines.size(); i++) {
            if (noEvent && lines.get(i).contains("<event>")) { // event lines only show while one runs
                objective.getScore("line" + i).resetScore();
                continue;
            }
            Component text = MiniMessage.miniMessage().deserialize(lines.get(i), placeholders);
            if (color != null) text = tinted(text, color);
            var score = objective.getScore("line" + i);
            score.setScore(lines.size() - i); // higher score = higher on the sidebar
            score.customName(text);
        }
    }

    private static final net.kyori.adventure.text.format.TextColor ORANGE = net.kyori.adventure.text.format.TextColor.color(0xffa95e);
    private static final net.kyori.adventure.text.format.TextColor LIGHT_ORANGE = net.kyori.adventure.text.format.TextColor.color(0xffcf9e);

    /**
     * Swaps the sidebar's accent colours for the claim's: orange becomes the claim colour and light orange a paler
     * shade of it, while white values and off-white labels stay as they are, so the sidebar keeps its contrast.
     */
    private static Component tinted(Component text, net.kyori.adventure.text.format.TextColor color) {
        var own = text.color();
        if (ORANGE.equals(own)) text = text.color(color);
        else if (LIGHT_ORANGE.equals(own)) text = text.color(net.kyori.adventure.text.format.TextColor.lerp(0.5f, color, net.kyori.adventure.text.format.NamedTextColor.WHITE));
        return text.children(text.children().stream().map(c -> tinted(c, color)).toList());
    }

    /** The client translates vanilla biomes; datapack biomes (Terralith etc.) have no translation, so fall back to "Volcanic Peaks" from volcanic_peaks. */
    private static Component biomeName(Key biome) {
        String path = biome.value();
        String fallback = Arrays.stream(path.substring(path.lastIndexOf('/') + 1).split("_"))
                .filter(w -> !w.isEmpty())
                .map(w -> Character.toUpperCase(w.charAt(0)) + w.substring(1))
                .collect(Collectors.joining(" "));
        return Component.translatable("biome." + biome.namespace() + "." + path.replace('/', '.'), fallback);
    }

    /** The player's own sidebar, created on first use. */
    private Objective objective(Player player) {
        Scoreboard board = player.getScoreboard();
        Objective objective = board.getObjective(OBJECTIVE);
        if (objective != null) return objective;
        board = plugin.getServer().getScoreboardManager().getNewScoreboard();
        objective = board.registerNewObjective(OBJECTIVE, Criteria.DUMMY, title);
        objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        objective.numberFormat(NumberFormat.blank());
        player.setScoreboard(board);
        return objective;
    }
}
