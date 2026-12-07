package com.saltgranule.smpcore.quests;

import com.saltgranule.smpcore.core.Period;
import com.saltgranule.smpcore.core.Inventories;
import com.saltgranule.smpcore.core.Materials;
import com.saltgranule.smpcore.economy.EconomyService;
import com.saltgranule.smpcore.economy.Money;
import com.saltgranule.smpcore.gui.Icons;
import com.saltgranule.smpcore.gui.Menu;
import com.saltgranule.smpcore.skills.PlacedBlocks;
import com.saltgranule.smpcore.spawners.MobStacks;
import com.saltgranule.smpcore.spawners.SpawnerItems;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.title.Title;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.Statistic;
import org.bukkit.block.data.Ageable;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** /quests: a set of kill, break, harvest, walk and fish quests. One active quest per player, shown on the scoreboard. */
public final class QuestService implements CommandExecutor, Listener {

    private record Quest(String id, String difficulty, String type, Set<Material> blocks, Set<EntityType> mobs, long amount, String text) { }

    private final JavaPlugin plugin;
    private final QuestStore store;
    private final EconomyService economy;
    private final PlacedBlocks placed;
    private final SpawnerItems spawnerItems;
    private final ConfigurationSection difficulties;
    private final Period period;
    private final Map<String, Quest> quests = new LinkedHashMap<>();
    /** Walked centimetres already counted, per player with a walk quest. */
    private final Map<UUID, Integer> walked = new HashMap<>();
    private long offeredWeek = -1;
    private Map<String, List<Quest>> offered = Map.of();

    public QuestService(JavaPlugin plugin, QuestStore store, Period period, EconomyService economy, PlacedBlocks placed, SpawnerItems spawnerItems, YamlConfiguration cfg) {
        this.plugin = plugin;
        this.store = store;
        this.period = period;
        this.economy = economy;
        this.placed = placed;
        this.spawnerItems = spawnerItems;
        this.difficulties = cfg.getConfigurationSection("difficulties");
        var section = cfg.getConfigurationSection("quests");
        for (String id : section == null ? Set.<String>of() : section.getKeys(false)) {
            Quest q = load(id, section.getConfigurationSection(id));
            if (q != null) quests.put(id, q);
        }
    }

    private Quest load(String id, ConfigurationSection q) {
        var log = plugin.getLogger();
        String type = q.getString("type", "").toLowerCase(Locale.ROOT);
        String difficulty = q.getString("difficulty", "");
        long amount = q.getLong("amount");
        List<String> targets = q.isList("target") ? q.getStringList("target") : q.isString("target") ? List.of(q.getString("target")) : List.of();
        Set<Material> blocks = new HashSet<>();
        Set<EntityType> mobs = new HashSet<>();
        if (type.equals("kill")) {
            for (String t : targets) {
                try {
                    mobs.add(EntityType.valueOf(t.toUpperCase(Locale.ROOT)));
                } catch (IllegalArgumentException e) {
                    log.warning("Quest " + id + ": unknown mob " + t);
                }
            }
        } else if (type.equals("break") || type.equals("harvest")) {
            for (String t : targets) blocks.addAll(Materials.blocks(t, log));
        }
        String what = q.getString("what", "");
        String text = switch (type) {
            case "kill" -> "Kill " + format(amount) + " " + what;
            case "break" -> "Break " + format(amount) + " " + what;
            case "harvest" -> "Harvest " + format(amount) + " " + what;
            case "walk" -> "Walk " + format(amount) + " blocks";
            case "fish" -> "Catch " + format(amount) + " fish";
            default -> null;
        };
        boolean noTargets = (type.equals("kill") && mobs.isEmpty()) || ((type.equals("break") || type.equals("harvest")) && blocks.isEmpty());
        if (text == null || noTargets || amount <= 0 || difficulties == null || !difficulties.isConfigurationSection(difficulty)) {
            log.warning("Quest " + id + " has a bad type, target, amount or difficulty, skipped");
            return null;
        }
        return new Quest(id, difficulty, type, blocks, mobs, amount, text);
    }

    private static String format(long n) {
        return String.format(Locale.US, "%,d", n);
    }

    public void start() {
        var scheduler = plugin.getServer().getScheduler();
        scheduler.runTaskTimer(plugin, this::tick, 20, 20);
        scheduler.runTaskTimer(plugin, store::flush, 1200, 1200);
    }

    /** Every second: roll the week over, and count walking for walk quests. */
    private void tick() {
        if (store.roll(period.current())) {
            walked.clear();
            plugin.getServer().sendRichMessage("<color:#ffa95e><bold>Quests</bold> <color:#ececec>New quests are up. "
                    + "<color:#ffcf9e><click:run_command:'/quests'><hover:show_text:'Open quests'>[Open quests]</hover></click>");
        }
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            Quest q = active(p);
            if (q == null || !q.type().equals("walk")) continue;
            int cm = p.getStatistic(Statistic.WALK_ONE_CM) + p.getStatistic(Statistic.SPRINT_ONE_CM);
            Integer before = walked.putIfAbsent(p.getUniqueId(), cm); // first look is the baseline
            if (before == null) continue;
            int blocks = (cm - before) / 100;
            if (blocks <= 0) continue;
            walked.put(p.getUniqueId(), before + blocks * 100); // keep the leftover centimetres
            progress(p, q, blocks);
        }
    }

    public void flush() {
        store.flush();
    }

    private Quest active(Player player) {
        String id = store.active(player.getUniqueId());
        return id == null ? null : quests.get(id);
    }

    /** This week's quests per difficulty, the same for everyone and after restarts. */
    private Map<String, List<Quest>> offered() {
        long week = period.current();
        if (week != offeredWeek) {
            Map<String, List<Quest>> picked = new LinkedHashMap<>();
            for (String d : difficulties.getKeys(false)) {
                List<Quest> pool = new ArrayList<>(quests.values().stream().filter(q -> q.difficulty().equals(d)).toList());
                Collections.shuffle(pool, new Random(week * 0x9E3779B97F4A7C15L + d.hashCode()));
                picked.put(d, List.copyOf(pool.subList(0, Math.min(pool.size(), Math.max(0, difficulties.getInt(d + ".offered", 3))))));
            }
            offered = picked;
            offeredWeek = week;
        }
        return offered;
    }

    // ---- progress ----

    private void progress(Player player, Quest q, long amount) {
        if (store.add(player.getUniqueId(), q.id(), amount, q.amount())) {
            walked.remove(player.getUniqueId());
            reward(player, q);
            return;
        }
        player.sendActionBar(MiniMessage.miniMessage().deserialize("<color:#ffcf9e><quest> <white><progress>",
                Placeholder.unparsed("quest", q.text()), Placeholder.unparsed("progress", format(store.progress(player.getUniqueId())) + "/" + format(q.amount()))));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onKill(EntityDeathEvent event) {
        Player killer = event.getEntity().getKiller();
        if (killer == null) return;
        Quest q = active(killer);
        // mobs from bought (player-placed) spawners would turn a kill quest into waiting next to a farm; dungeon and fortress spawners still count
        if (q != null && q.type().equals("kill") && q.mobs().contains(event.getEntityType())
                && MobStacks.count(plugin, event.getEntity()) == 0) progress(killer, q, 1);
    }

    /** HIGHEST, not MONITOR: skills forget placed blocks at MONITOR. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        Quest q = active(player);
        if (q == null || player.getGameMode() == GameMode.CREATIVE || !q.blocks().contains(event.getBlock().getType())) return;
        if (q.type().equals("break") && !placed.isPlaced(event.getBlock())) progress(player, q, 1);
        if (q.type().equals("harvest") && event.getBlock().getBlockData() instanceof Ageable crop && crop.getAge() == crop.getMaximumAge()) progress(player, q, 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent event) {
        Quest q = active(event.getPlayer());
        if (q != null && q.type().equals("fish") && event.getState() == PlayerFishEvent.State.CAUGHT_FISH) progress(event.getPlayer(), q, 1);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        walked.remove(event.getPlayer().getUniqueId());
        store.flush();
    }

    // ---- rewards ----

    private void reward(Player player, Quest q) {
        ConfigurationSection d = difficulties.getConfigurationSection(q.difficulty());
        long money = Money.parse(d.getString("money", "0"));
        List<ItemStack> items = new ArrayList<>();
        var itemSection = d.getConfigurationSection("items");
        for (String key : itemSection == null ? Set.<String>of() : itemSection.getKeys(false)) {
            Material m = Material.matchMaterial(key);
            if (m != null && m.isItem()) items.add(ItemStack.of(m, Math.max(1, itemSection.getInt(key))));
            else plugin.getLogger().warning("Quest reward: unknown item " + key);
        }
        List<String> spawners = d.getStringList("spawners");
        if (!spawners.isEmpty()) {
            String pick = spawners.get(ThreadLocalRandom.current().nextInt(spawners.size()));
            try {
                items.add(spawnerItems.create(EntityType.valueOf(pick.toUpperCase(Locale.ROOT))));
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("Quest reward: unknown spawner " + pick);
            }
        }
        String summary = "quest " + q.id() + " reward: " + items.stream().map(i -> i.getAmount() + "x " + i.getType()
                + (i.getType() == Material.SPAWNER ? " " + spawnerItems.type(i) : "")).toList();
        // the economy's audit log records the money with the items in its reason; with no money, the server log does
        if (money <= 0 || !economy.deposit(player.getUniqueId(), money, summary)) plugin.getLogger().info(player.getName() + " " + summary);
        for (ItemStack item : items) Inventories.give(player, item, item.getAmount());

        player.showTitle(Title.title(MiniMessage.miniMessage().deserialize("<color:#ffa95e><bold>Quest complete"),
                MiniMessage.miniMessage().deserialize("<color:#ececec><quest>", Placeholder.unparsed("quest", q.text()))));
        player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1, 1);
        player.sendRichMessage("<color:#6fdc8c>Quest complete: <white><quest></white>. <color:#ececec>You got " + String.join("<color:#ececec>, ", rewardLines(d, items)),
                Placeholder.unparsed("quest", q.text()));
        if (d.getBoolean("announce")) {
            plugin.getServer().sendRichMessage("<color:#ffa95e><bold>Quests</bold></color> <color:#ffcf9e><name></color> <color:#ececec>finished <color:#ffa95e><quest></color>!",
                    Placeholder.unparsed("name", player.getName()), Placeholder.unparsed("quest", q.text()));
        }
    }

    /** "$2,000", "3x Diamond", ... as MiniMessage; with {@code given} null, the spawner shows as "1 random spawner". */
    private List<String> rewardLines(ConfigurationSection d, List<ItemStack> given) {
        List<String> lines = new ArrayList<>();
        long money = Money.parse(d.getString("money", "0"));
        if (money > 0) lines.add("<color:#ffa95e>" + Money.format(money));
        if (given != null) {
            for (ItemStack i : given) lines.add("<white>" + i.getAmount() + "x " + (i.getType() == Material.SPAWNER
                    ? "<lang:" + spawnerItems.type(i).translationKey() + "> Spawner" : "<lang:" + i.getType().translationKey() + ">"));
            return lines;
        }
        var itemSection = d.getConfigurationSection("items");
        for (String key : itemSection == null ? Set.<String>of() : itemSection.getKeys(false)) {
            Material m = Material.matchMaterial(key);
            if (m != null) lines.add("<white>" + itemSection.getInt(key) + "x <lang:" + m.translationKey() + ">");
        }
        if (!d.getStringList("spawners").isEmpty()) lines.add("<white>1 random spawner");
        return lines;
    }

    // ---- scoreboard ----

    /** {@code <quest>} and {@code <quest_progress>} for the scoreboard. */
    public TagResolver placeholders(Player player) {
        Quest q = active(player);
        return TagResolver.resolver(
                Placeholder.unparsed("quest", q == null ? "/quests" : q.text()),
                Placeholder.unparsed("quest_progress", q == null ? "-" : format(store.progress(player.getUniqueId())) + "/" + format(q.amount())));
    }

    // ---- /quests ----

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (sender instanceof Player player) open(player);
        else sender.sendRichMessage("<color:#ff6e6e>Only players can do quests.");
        return true;
    }

    private void open(Player player) {
        UUID id = player.getUniqueId();
        Quest active = active(player);
        Menu menu = new Menu(5, "Quests");
        menu.button(4, Icons.named(Material.CLOCK, "<color:#ffa95e>Quests",
                "<color:#ececec>Pick one quest at a time and finish",
                "<color:#ececec>it for the reward. Each quest can be",
                "<color:#ececec>done once per reset. Unfinished",
                "<color:#ececec>quests are lost when quests reset.",
                "",
                "<color:#ffcf9e>New quests in about " + period.timeLeft()), null);

        int row = 1;
        for (var entry : offered().entrySet()) {
            if (row > 3) break; // shortcut: three difficulty rows fit the menu, add rows if quests.yml gets more difficulties
            String difficulty = entry.getKey();
            ConfigurationSection d = difficulties.getConfigurationSection(difficulty);
            List<String> rewardLore = new ArrayList<>(List.of("<color:#ececec>Reward:"));
            rewardLines(d, null).forEach(line -> rewardLore.add("  " + line));
            menu.button(row * 9, Icons.named(Material.PAPER, "<color:#ffa95e>" + capitalize(difficulty), rewardLore.toArray(String[]::new)), null);
            int col = 2;
            for (Quest q : entry.getValue()) {
                if (col > 8) break;
                menu.button(row * 9 + col++, questIcon(player, q, active, rewardLore), q == active || active != null || store.done(id, q.id()) ? null : p -> {
                    if (!offered().getOrDefault(q.difficulty(), List.of()).contains(q)) {
                        p.sendRichMessage("<color:#ff6e6e>That quest isn't offered any more.");
                    } else if (store.start(p.getUniqueId(), q.id())) {
                        walked.remove(p.getUniqueId());
                        p.sendRichMessage("<color:#6fdc8c>Quest started: <white><quest></white>. <color:#b5b5b5>Progress shows on your scoreboard.",
                                Placeholder.unparsed("quest", q.text()));
                    } else {
                        p.sendRichMessage("<color:#ff6e6e>Finish or abandon your quest first.");
                    }
                    open(p);
                });
            }
            row++;
        }

        if (active != null) {
            menu.button(40, Icons.named(Material.BARRIER, "<color:#ffcf9e>Abandon your quest", "<color:#ececec>" + active.text(),
                    "<color:#b5b5b5>Your progress on it is lost."), p -> {
                if (store.abandon(p.getUniqueId()) != null) p.sendRichMessage("<color:#ececec>Quest abandoned.");
                walked.remove(p.getUniqueId());
                open(p);
            });
        }
        menu.open(player);
    }

    private ItemStack questIcon(Player player, Quest q, Quest active, List<String> rewardLore) {
        Material icon = switch (q.type()) {
            case "kill" -> Material.IRON_SWORD;
            case "break" -> Material.IRON_PICKAXE;
            case "harvest" -> Material.IRON_HOE;
            case "walk" -> Material.LEATHER_BOOTS;
            default -> Material.FISHING_ROD;
        };
        List<String> lore = new ArrayList<>(rewardLore);
        lore.add("");
        if (store.done(player.getUniqueId(), q.id())) {
            lore.add("<color:#6fdc8c>Completed this week");
        } else if (q == active) {
            lore.add("<color:#ececec>Progress <white>" + format(store.progress(player.getUniqueId())) + "/" + format(q.amount()));
            lore.add("<color:#b5b5b5>Your current quest");
        } else if (active != null) {
            lore.add("<color:#b5b5b5>Finish or abandon your quest first");
        } else {
            lore.add("<color:#ffcf9e>Click to start");
        }
        ItemStack item = Icons.named(icon, "<color:#ffcf9e>" + MiniMessage.miniMessage().escapeTags(q.text()), lore.toArray(String[]::new));
        item.editMeta(meta -> {
            meta.addItemFlags(org.bukkit.inventory.ItemFlag.HIDE_ATTRIBUTES);
            if (q == active) meta.setEnchantmentGlintOverride(true);
        });
        return item;
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
