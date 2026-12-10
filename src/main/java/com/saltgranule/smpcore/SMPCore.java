package com.saltgranule.smpcore;

import com.saltgranule.smpcore.auction.AuctionCommands;
import com.saltgranule.smpcore.auction.AuctionGui;
import com.saltgranule.smpcore.auction.AuctionHouse;
import com.saltgranule.smpcore.claims.ClaimBorders;
import com.saltgranule.smpcore.daily.DailyCommand;
import com.saltgranule.smpcore.daily.DailyStore;
import com.saltgranule.smpcore.kits.KitCatalog;
import com.saltgranule.smpcore.kits.KitCommands;
import com.saltgranule.smpcore.kits.KitStore;
import com.saltgranule.smpcore.orders.OrderCommands;
import com.saltgranule.smpcore.orders.OrderStore;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import com.saltgranule.smpcore.claims.ClaimCommands;
import com.saltgranule.smpcore.claims.ClaimEdges;
import com.saltgranule.smpcore.claims.ClaimExpiry;
import com.saltgranule.smpcore.claims.ClaimEntities;
import com.saltgranule.smpcore.claims.ClaimMenus;
import com.saltgranule.smpcore.claims.ClaimProtection;
import com.saltgranule.smpcore.claims.ClaimStore;
import com.saltgranule.smpcore.coinflip.CoinflipCommands;
import com.saltgranule.smpcore.coinflip.CoinflipTable;
import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.core.Materials;
import org.bukkit.Material;
import com.saltgranule.smpcore.core.Period;
import com.saltgranule.smpcore.quests.QuestService;
import com.saltgranule.smpcore.quests.QuestStore;
import com.saltgranule.smpcore.economy.EconomyCommands;
import com.saltgranule.smpcore.economy.EconomyService;
import com.saltgranule.smpcore.economy.Money;
import com.saltgranule.smpcore.economy.VaultEconomy;
import com.saltgranule.smpcore.gui.Menu;
import com.saltgranule.smpcore.homes.HomeCommands;
import com.saltgranule.smpcore.homes.HomeStore;
import com.saltgranule.smpcore.gui.MenuListener;
import com.saltgranule.smpcore.scoreboard.LeaderboardCommands;
import com.saltgranule.smpcore.scoreboard.ScoreboardService;
import com.saltgranule.smpcore.shop.Market;
import com.saltgranule.smpcore.shop.MarketPricing;
import com.saltgranule.smpcore.shop.SellService;
import com.saltgranule.smpcore.shop.ShopCatalog;
import com.saltgranule.smpcore.shop.ShopCommands;
import com.saltgranule.smpcore.shop.ShopGui;
import com.saltgranule.smpcore.shop.WeeklyDeals;
import com.saltgranule.smpcore.spawners.MobStacks;
import com.saltgranule.smpcore.spawners.SpawnerItems;
import com.saltgranule.smpcore.spawners.SpawnerShop;
import com.saltgranule.smpcore.spawners.SpawnerStacks;
import com.saltgranule.smpcore.tags.TagService;
import com.saltgranule.smpcore.tags.TagStore;
import com.saltgranule.smpcore.teleport.TeleportRequests;
import com.saltgranule.smpcore.teleport.WorldTeleports;
import com.saltgranule.smpcore.trade.TradeEscrow;
import com.saltgranule.smpcore.trade.TradeService;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import com.saltgranule.smpcore.warps.WarpCommands;
import com.saltgranule.smpcore.warps.WarpStore;
import com.saltgranule.smpcore.skills.PlacedBlocks;
import com.saltgranule.smpcore.skills.SkillListeners;
import com.saltgranule.smpcore.skills.SkillService;
import com.saltgranule.smpcore.skills.SkillStore;
import com.saltgranule.smpcore.skills.SkillsCommand;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.util.List;
import java.util.logging.Level;

public final class SMPCore extends JavaPlugin implements Listener {

    private Database db;
    private EconomyService economy;
    private AuctionHouse auctions;
    private TradeEscrow tradeEscrow;
    private com.saltgranule.smpcore.core.ItemEscrow itemEscrow;
    private CoinflipTable coinflips;
    private YamlConfiguration skillConfig;
    private SkillStore skillStore;
    private SkillService skills;
    private HomeStore homes;
    private ClaimStore claims;
    private OrderStore orders;
    private DailyStore daily;
    private KitStore kits;
    private KitCatalog kitCatalog;
    private com.saltgranule.smpcore.discord.DiscordLink discord;
    private com.saltgranule.smpcore.chestshops.ChestShops chestShops;
    private YamlConfiguration claimConfig;
    private WarpStore warps;
    private TagStore tagStore;
    private QuestStore questStore;
    private YamlConfiguration questConfig;
    private Period questPeriod;
    private Market market;
    private List<Material> gatherables;
    private QuestService quests;
    private com.saltgranule.smpcore.events.ServerEvent serverEvent;
    private com.saltgranule.smpcore.tokens.TokenStore tokenStore;

    @Override
    public void onEnable() {
        try (var history = getResource("shipped-history.txt")) {
            com.saltgranule.smpcore.core.DefaultFiles.update(getDataFolder().toPath(),
                    List.of("claims.yml", "kits.yml", "prices.yml", "quests.yml", "shop.yml", "skills.yml", "spawners.yml", "tags.yml", "tokens.yml"),
                    this::getResource, history == null ? "" : new String(history.readAllBytes(), StandardCharsets.UTF_8), getLogger());
        } catch (java.io.IOException e) {
            getLogger().log(Level.WARNING, "Could not update the config files to this version's defaults", e);
        }
        saveDefaultConfig();
        getConfig().options().copyDefaults(true); // add settings from newer versions to an existing config.yml
        // copyDefaults never touches a saved list, so sidebars from before quests get the quest lines once, above the last line
        if (!getConfig().getBoolean("scoreboard.quest-lines-added")) {
            var lines = new java.util.ArrayList<>(getConfig().getStringList("scoreboard.lines"));
            if (lines.stream().noneMatch(l -> l.contains("<quest"))) {
                lines.addAll(Math.max(0, lines.size() - 1), List.of("<color:#ececec>Quest <bold><color:#ffcf9e><quest>",
                        "<color:#ececec>Progress <bold><color:#ffffff><quest_progress>", "    "));
                getConfig().set("scoreboard.lines", lines);
            }
            getConfig().set("scoreboard.quest-lines-added", true);
        }
        if (!getConfig().getBoolean("scoreboard.claim-line-added")) {
            var lines = new java.util.ArrayList<>(getConfig().getStringList("scoreboard.lines"));
            if (lines.stream().noneMatch(l -> l.contains("<claim>"))) {
                int biome = lines.indexOf(lines.stream().filter(l -> l.contains("<biome>")).findFirst().orElse(null));
                lines.add(biome >= 0 ? biome + 1 : Math.max(0, lines.size() - 1), "<color:#ececec>Claim <bold><color:#ffffff><claim>");
                getConfig().set("scoreboard.lines", lines);
            }
            getConfig().set("scoreboard.claim-line-added", true);
        }
        // "Land" became "Claim"; only the shipped wording is renamed, so a custom label stays
        if (!getConfig().getBoolean("scoreboard.claim-label-renamed")) {
            getConfig().set("scoreboard.lines", getConfig().getStringList("scoreboard.lines").stream()
                    .map(l -> l.replace("<color:#ececec>Land <bold>", "<color:#ececec>Claim <bold>")).toList());
            getConfig().set("tablist.footer", getConfig().getString("tablist.footer", "").replace("<color:#ececec>Land <bold>", "<color:#ececec>Claim <bold>"));
            getConfig().set("scoreboard.claim-label-renamed", true);
        }
        // the event line goes under the top spacer; it's hidden while no event runs
        if (!getConfig().getBoolean("scoreboard.event-line-added")) {
            var lines = new java.util.ArrayList<>(getConfig().getStringList("scoreboard.lines"));
            if (lines.stream().noneMatch(l -> l.contains("<event>"))) {
                lines.add(Math.min(1, lines.size()), "<color:#ffa95e><bold><event>");
                getConfig().set("scoreboard.lines", lines);
            }
            getConfig().set("scoreboard.event-line-added", true);
        }
        saveConfig();
        try {
            getDataFolder().mkdirs();
            db = new Database("jdbc:sqlite:" + new File(getDataFolder(), "data.db"), getLogger());
            economy = new EconomyService(db, Money.parse(getConfig().getString("economy.starting-balance", "500")));
            var ah = getConfig().getConfigurationSection("auction");
            auctions = new AuctionHouse(db, economy, new AuctionHouse.Settings(
                    ah.getDouble("listing-fee"), Money.parse(ah.getString("min-listing-fee")),
                    ah.getDouble("sales-tax"), (long) (ah.getDouble("duration-hours") * 3_600_000),
                    ah.getInt("max-listings"), Money.parse(ah.getString("min-price"))));
            itemEscrow = new com.saltgranule.smpcore.core.ItemEscrow(db, id -> {
                Player p = getServer().getPlayer(id);
                if (p != null) p.saveData();
            }, task -> {
                if (isEnabled()) getServer().getScheduler().runTask(this, task);
            });
            tradeEscrow = new TradeEscrow(db, itemEscrow);
            serverEvent = new com.saltgranule.smpcore.events.ServerEvent(db);
            var cf = getConfig().getConfigurationSection("coinflip");
            coinflips = new CoinflipTable(db, economy, new CoinflipTable.Settings(
                    Money.parse(cf.getString("min-bet")), Money.parse(cf.getString("max-bet")), cf.getDouble("tax"),
                    (long) (cf.getDouble("expire-minutes") * 60_000), cf.getInt("max-open-per-player")),
                    new SecureRandom());
            skillConfig = loadWithDefaults("skills.yml");
            skillStore = new SkillStore(db, skillConfig.getLong("max-xp-per-minute"));
            homes = new HomeStore(db);
            daily = new DailyStore(db, economy, Money.parse(getConfig().getString("daily.base-reward")));
            var oc = getConfig().getConfigurationSection("orders");
            orders = new OrderStore(db, economy, new OrderStore.Settings(oc.getInt("max-orders"), Money.parse(oc.getString("min-price")),
                    oc.getInt("max-amount"), oc.getDouble("tax"), (long) (oc.getDouble("duration-days") * 86_400_000)));
            kitCatalog = new KitCatalog(this);
            kits = new KitStore(db, economy, kitCatalog.settings, kitCatalog.kits(), new SecureRandom());
            getLogger().info("Loaded " + kitCatalog.entries.size() + " kits; today's: " + kits.today(Period.hours(24).current()));
            claimConfig = loadWithDefaults("claims.yml");
            claims = new ClaimStore(db, economy, new ClaimStore.Settings(claimConfig.getInt("free-chunks"), claimConfig.getInt("max-claims"),
                    claimConfig.getInt("buffer-chunks"), Money.parse(claimConfig.getString("chunk-price")), claimConfig.getDouble("price-growth"),
                    perms(claimConfig.getStringList("roles.member")), perms(claimConfig.getStringList("roles.visitor"))));
            var wc = getConfig().getConfigurationSection("warps");
            warps = new WarpStore(db, economy, new WarpStore.Settings(Money.parse(wc.getString("create-fee")), wc.getInt("max-per-player"),
                    wc.getInt("featured-slots"), Money.parse(wc.getString("featured-price")), (long) (wc.getDouble("featured-days") * 86_400_000)));
            tagStore = new TagStore(db, economy);
            questConfig = loadWithDefaults("quests.yml");
            questPeriod = Period.hours(questConfig.getDouble("reset-hours", 24));
            questStore = new QuestStore(db, questPeriod.current());
            gatherables = getConfig().getStringList("shop.gatherables").stream()
                    .flatMap(p -> Materials.items(p, getLogger()).stream()).distinct().toList();
            var mc = getConfig().getConfigurationSection("shop.market");
            market = new Market(db, new MarketPricing(getConfig().getDouble("shop.sell-ratio", 0.35),
                    Money.parse(mc.getString("impact")), mc.getDouble("recovery-half-life-hours") * 3_600_000, mc.getDouble("min"),
                    mc.getDouble("drift"), (long) (mc.getDouble("drift-hours") * 3_600_000),
                    gatherables.stream().map(Enum::name).collect(java.util.stream.Collectors.toSet())), mc.getLong("stats-hours"), System.currentTimeMillis());
        } catch (SQLException | IllegalArgumentException e) {
            getLogger().log(Level.SEVERE, "Could not load SMPCore's data or settings, disabling SMPCore", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        var commands = new EconomyCommands(this, economy, serverEvent);
        for (String name : List.of("balance", "pay", "baltop")) getCommand(name).setExecutor(commands);
        var admin = new com.saltgranule.smpcore.admin.AdminCommand(this, economy);
        getCommand("admin").setExecutor(admin);
        admin.add("eco", "eco <give|take|set> <player> <amount> | eco stats [day|week|month|all]", commands::eco, EconomyCommands::ecoTab);
        admin.add("event", "event <name> <sell mult> <xp mult> | event stop", commands::event, a -> a.length == 2 ? List.of("stop") : List.of());

        var cfg = getConfig();
        double sellRatio = cfg.getDouble("shop.sell-ratio", 0.35);
        var catalog = ShopCatalog.load(this, cfg.getDouble("shop.craft-markup", 0.05), sellRatio);
        var farmable = gatherables.stream().filter(m -> catalog.price(m) != null).toList();
        var dealGroups = new java.util.LinkedHashMap<List<Material>, Integer>();
        var groupSection = cfg.getConfigurationSection("shop.weekly-deals.groups");
        for (String group : groupSection.getKeys(false)) {
            dealGroups.put(groupSection.getStringList(group + ".items").stream().flatMap(p -> Materials.items(p, getLogger()).stream())
                    .filter(m -> catalog.price(m) != null).distinct().toList(), groupSection.getInt(group + ".count", 1));
        }
        var deals = new WeeklyDeals(dealGroups, cfg.getConfigurationSection("shop.weekly-deals"));
        deals.start(this);
        var sell = new SellService(catalog, economy, market, deals, farmable, serverEvent::money);
        var shopGui = new ShopGui(this, catalog, sell, economy, deals, cfg.getLong("shop.market.stats-hours"));
        getServer().getPluginManager().registerEvents(shopGui, this);
        getServer().getPluginManager().registerEvents(new com.saltgranule.smpcore.shop.VillagerTrades(this), this);
        var shopCommands = new ShopCommands(shopGui, sell, itemEscrow);
        for (String name : List.of("shop", "sell")) getCommand(name).setExecutor(shopCommands);

        var placed = new PlacedBlocks(this);
        var spawnerItems = new SpawnerItems(this);
        quests = new QuestService(this, questStore, questPeriod, economy, placed, spawnerItems, questConfig);
        getCommand("quests").setExecutor(quests);
        getServer().getPluginManager().registerEvents(quests, this);
        quests.start();

        var tags = new TagService(this, tagStore, loadWithDefaults("tags.yml"));
        getCommand("tag").setExecutor(tags);
        var claimBorders = new ClaimBorders(this, claims);
        var scoreboard = new ScoreboardService(this, economy, tags::name, p -> TagResolver.resolver(quests.placeholders(p), claimBorders.placeholder(p),
                net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed("power", String.valueOf(skills.power(p.getUniqueId())))) /* skills is set later in onEnable, before the first render */, claimBorders::color, serverEvent::describe);
        var lbCommands = new LeaderboardCommands(economy, scoreboard);
        for (String name : List.of("leaderboard", "scoreboard")) getCommand(name).setExecutor(lbCommands);

        getServer().getPluginManager().registerEvents(this, this); // must run before the scoreboard's join handler
        getServer().getPluginManager().registerEvents(new MenuListener(this), this);
        getServer().getPluginManager().registerEvents(scoreboard, this);
        getServer().getPluginManager().registerEvents(tags, this);
        scoreboard.start();

        var ahCommands = new AuctionCommands(auctions, new AuctionGui(auctions, economy),
                item -> sell.sellable(item) ? sell.price(item.getType(), item.getAmount()) : 0);
        getCommand("ah").setExecutor(ahCommands);
        getServer().getPluginManager().registerEvents(ahCommands, this);
        ahCommands.start(this);

        var trade = new TradeService(this, economy, tradeEscrow);
        getCommand("trade").setExecutor(trade);
        getServer().getPluginManager().registerEvents(new com.saltgranule.smpcore.core.EscrowReturns(itemEscrow), this);
        trade.start();

        var cfCommands = new CoinflipCommands(this, coinflips, economy);
        getCommand("coinflip").setExecutor(cfCommands);
        cfCommands.start();

        skills = new SkillService(this, skillStore, skillConfig, serverEvent::xp);
        var skillListeners = new SkillListeners(this, skills);
        var abilityListener = new com.saltgranule.smpcore.skills.AbilityListener(this, skills);
        var gathering = new com.saltgranule.smpcore.skills.GatheringListener(this, skills, abilityListener, placed);
        getCommand("skills").setExecutor(new SkillsCommand(skills));
        getServer().getPluginManager().registerEvents(skills, this);
        getServer().getPluginManager().registerEvents(placed, this);
        getServer().getPluginManager().registerEvents(skillListeners, this);
        getServer().getPluginManager().registerEvents(gathering, this);
        getServer().getPluginManager().registerEvents(abilityListener, this);
        getServer().getPluginManager().registerEvents(new com.saltgranule.smpcore.skills.FishingListener(this, skills), this);
        getServer().getPluginManager().registerEvents(new com.saltgranule.smpcore.skills.RepairListener(this, skills), this);
        getServer().getPluginManager().registerEvents(new com.saltgranule.smpcore.skills.CombatListener(this, skills, abilityListener), this);
        skills.start();
        gathering.start();
        var spawnerConfig = loadWithDefaults("spawners.yml");
        spawnerConfig.options().copyDefaults(true); // spawner types added in an update reach servers that kept an older spawners.yml
        var spawnerStacks = new SpawnerStacks(this, spawnerItems, spawnerConfig);
        var spawnerShop = new SpawnerShop(spawnerItems, economy, spawnerConfig, shopGui::openMain, getLogger());
        shopGui.setSpawnerMenu(spawnerShop::open);
        getServer().getPluginManager().registerEvents(spawnerStacks, this);
        getServer().getPluginManager().registerEvents(new MobStacks(this, spawnerStacks, spawnerConfig, sell::sellable), this);

        java.util.function.Predicate<Player> canSetHere = p -> p.hasPermission("smpcore.claims.bypass")
                || claims.allowed(p.getUniqueId(), ClaimProtection.pos(p.getLocation().getBlock()), ClaimStore.Perm.HOMES);
        var dailyCommand = new DailyCommand(daily);
        getCommand("daily").setExecutor(dailyCommand);
        getServer().getPluginManager().registerEvents(dailyCommand, this);
        var orderCommands = new OrderCommands(this, orders, getConfig().getInt("orders.max-amount"), catalog, sell);
        getCommand("orders").setExecutor(orderCommands);
        getServer().getPluginManager().registerEvents(orderCommands, this);
        orderCommands.start();
        var kitCommands = new KitCommands(this, kits, kitCatalog, economy);
        getCommand("kits").setExecutor(kitCommands);
        admin.add("kit", "kit give <player> <kit> | restock <kit> [amount] | clear <kit> | reroll", kitCommands::admin, kitCommands::adminTab);
        kitCommands.start();
        getServer().getPluginManager().registerEvents(new com.saltgranule.smpcore.kits.KitAnvilGuard(kitCatalog.kitKey), this);
        var combat = new com.saltgranule.smpcore.combat.CombatTag(this);
        getServer().getPluginManager().registerEvents(combat, this);
        var teleporter = new com.saltgranule.smpcore.teleport.Teleporter(this, combat);
        getServer().getPluginManager().registerEvents(teleporter, this);
        getCommand("back").setExecutor(teleporter);
        var messages = new com.saltgranule.smpcore.messages.PrivateMessages();
        for (String name : List.of("msg", "r")) getCommand(name).setExecutor(messages);
        getServer().getPluginManager().registerEvents(messages, this);
        var afk = new com.saltgranule.smpcore.afk.AfkTracker(this);
        getCommand("afk").setExecutor(afk);
        getServer().getPluginManager().registerEvents(afk, this);
        try {
            var tokenConfig = loadWithDefaults("tokens.yml");
            tokenConfig.options().copyDefaults(true); // wands and vouchers added in an update reach older tokens.yml copies
            var wands = new java.util.ArrayList<com.saltgranule.smpcore.tokens.TokenStore.Wand>();
            var wandSection = tokenConfig.getConfigurationSection("wands");
            for (String id : wandSection.getKeys(false)) {
                var w = wandSection.getConfigurationSection(id);
                if (!List.of("sell", "condense", "smelt").contains(id) || w == null) {
                    getLogger().warning("tokens.yml: unknown wand " + id + ", skipped");
                    continue;
                }
                wands.add(new com.saltgranule.smpcore.tokens.TokenStore.Wand(id, Money.parse(w.getString("price")), w.getInt("stock"), Math.max(1, w.getInt("uses"))));
            }
            var vouchers = new java.util.LinkedHashMap<Integer, Long>();
            var voucherSection = tokenConfig.getConfigurationSection("fly-vouchers");
            for (String hours : voucherSection.getKeys(false)) vouchers.put(Integer.parseInt(hours), Money.parse(voucherSection.getString(hours)));
            tokenStore = new com.saltgranule.smpcore.tokens.TokenStore(db, economy, tokenConfig.getDouble("wand-price-growth", 1.1), wands);
            var tokenItems = new com.saltgranule.smpcore.tokens.TokenItems(this);
            getServer().getPluginManager().registerEvents(tokenItems, this);
            getServer().getPluginManager().registerEvents(new com.saltgranule.smpcore.tokens.Wands(this, tokenItems, sell), this);
            var fly = new com.saltgranule.smpcore.tokens.FlyService(this, tokenStore, tokenItems, combat);
            getServer().getPluginManager().registerEvents(fly, this);
            getCommand("fly").setExecutor(fly);
            fly.start();
            var tokenMenu = new com.saltgranule.smpcore.tokens.TokenMenu(this, tokenStore, tokenItems, fly, economy, vouchers, shopGui::openMain);
            getCommand("tokens").setExecutor(tokenMenu);
            admin.add("tokens", "tokens give <player> <fly <hours> | wand> [amount] | restock <wand> <amount> | fly <player> <add|set> <minutes>",
                    tokenMenu::admin, tokenMenu::adminTab);
            shopGui.setTokenMenu(tokenMenu::open);
        } catch (java.sql.SQLException | IllegalArgumentException e) {
            getLogger().log(Level.SEVERE, "Could not load tokens", e);
        }
        long backupTicks = cfg.getLong("backups.interval-hours", 24) * 72_000;
        getServer().getScheduler().runTaskTimer(this, () -> db.backup(new File(getDataFolder(), "backups"), cfg.getInt("backups.keep", 7)), 1200, backupTicks);
        var homeCommands = new HomeCommands(homes, getConfig().getInt("homes.max", 5), canSetHere, teleporter);
        for (String name : List.of("sethome", "home", "homes", "delhome")) getCommand(name).setExecutor(homeCommands);
        getCommand("pwarp").setExecutor(new WarpCommands(warps, canSetHere, teleporter));
        var tpa = new TeleportRequests(this, teleporter);
        for (String name : List.of("tpa", "tpahere", "tpaccept", "tpdeny", "tptoggle")) getCommand(name).setExecutor(tpa);
        getServer().getPluginManager().registerEvents(tpa, this);
        var worldTeleports = new WorldTeleports(this, b -> claims.at(ClaimProtection.pos(b)) != null, teleporter);
        getCommand("spawn").setExecutor(worldTeleports);
        var claimMenus = new ClaimMenus(this, claims, claimBorders, claimConfig.getInt("spawn-radius-chunks"));
        getServer().getPluginManager().registerEvents(claimMenus, this);
        long claimExpiry = (long) (claimConfig.getDouble("expire-days") * 86_400_000);
        var claimCommands = new ClaimCommands(claims, claimMenus, claimBorders, claimExpiry);
        getCommand("claim").setExecutor(claimCommands);
        admin.add("claim", "claim spawn [radius] | unclaim | delete | settings | info  (the chunk you stand in)", claimCommands::admin,
                a -> a.length == 2 ? List.of("spawn", "unclaim", "delete", "settings", "info") : List.of());
        new ClaimExpiry(this, claims, claimExpiry).start();
        getServer().getPluginManager().registerEvents(claimBorders, this);
        var claimGuard = new ClaimProtection(claims);
        getServer().getPluginManager().registerEvents(claimGuard, this);
        getServer().getPluginManager().registerEvents(new ClaimEntities(claimGuard, claims), this);
        try {
            var shopConfig = cfg.getConfigurationSection("chestshops");
            chestShops = new com.saltgranule.smpcore.chestshops.ChestShops(this, new com.saltgranule.smpcore.chestshops.ChestShopStore(db, economy,
                    new com.saltgranule.smpcore.chestshops.ChestShopStore.Settings(shopConfig.getInt("max-shops"), shopConfig.getDouble("tax"),
                            Money.parse(shopConfig.getString("min-price")))), claims, economy);
            getServer().getPluginManager().registerEvents(chestShops, this);
            getCommand("chestshops").setExecutor(chestShops);
            chestShops.start();
        } catch (java.sql.SQLException e) {
            getLogger().log(Level.SEVERE, "Could not load chest shops", e);
        }
        getServer().getPluginManager().registerEvents(new ClaimEdges(claimGuard, claims), this);
        com.saltgranule.smpcore.admin.AdminTools.register(admin, getLogger(), tags, auctions, orders, chestShops, skills, spawnerItems, questStore);
        getCommand("rtp").setExecutor(worldTeleports);
        discord = com.saltgranule.smpcore.discord.DiscordLink.start(this, economy);

        for (Player p : getServer().getOnlinePlayers()) { // covers /reload
            economy.join(p.getUniqueId(), p.getName());
            tags.apply(p);
        }

        if (getServer().getPluginManager().getPlugin("Vault") != null) {
            VaultEconomy.register(this, economy);
            getLogger().info("Registered as the Vault economy provider");
        }
    }

    @Override
    public void onDisable() {
        // Close open menus so the sell GUI hands items back before shutdown.
        for (Player p : getServer().getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof Menu) p.closeInventory();
        }
        if (coinflips != null) coinflips.refundAll();
        if (skills != null) skills.flush();
        if (quests != null) quests.flush();
        if (tokenStore != null) tokenStore.flush();
        if (discord != null) discord.stop();
        if (chestShops != null) chestShops.stop();
        if (db != null) db.close(); // flushes every queued write
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        economy.join(event.getPlayer().getUniqueId(), event.getPlayer().getName());
    }

    /** Loads plugins/SMPCore/<name>, creating it on first run; keys missing from it fall back to the jar's copy. */
    private static java.util.Set<ClaimStore.Perm> perms(List<String> names) {
        var set = java.util.EnumSet.noneOf(ClaimStore.Perm.class);
        for (String n : names) set.add(ClaimStore.Perm.valueOf(n.toUpperCase(java.util.Locale.ROOT)));
        return set;
    }

    public YamlConfiguration loadWithDefaults(String name) {
        File file = new File(getDataFolder(), name);
        if (!file.exists()) saveResource(name, false);
        var yaml = YamlConfiguration.loadConfiguration(file);
        try (var in = getResource(name)) {
            if (in != null) yaml.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)));
        } catch (java.io.IOException e) {
            getLogger().log(Level.WARNING, "Could not read default " + name, e);
        }
        return yaml;
    }

    public EconomyService economy() {
        return economy;
    }
}
