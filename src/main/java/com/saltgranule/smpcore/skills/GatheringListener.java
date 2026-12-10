package com.saltgranule.smpcore.skills;

import com.saltgranule.smpcore.core.Materials;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayDeque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Mining, Woodcutting, Excavation and Herbalism: XP, bonuses, sub-skills and their active abilities. Numbers from skills.yml. */
public final class GatheringListener implements Listener {

    private static final Map<Material, Material> SEEDS = Map.of(
            Material.WHEAT, Material.WHEAT_SEEDS, Material.CARROTS, Material.CARROT, Material.POTATOES, Material.POTATO,
            Material.BEETROOTS, Material.BEETROOT_SEEDS, Material.NETHER_WART, Material.NETHER_WART);
    private static final int MAX_LEAVES = 256;

    /** A natural block a player just broke, waiting for its drops (BlockDropItemEvent comes right after the break). */
    private record Pending(Skill skill, Player player, Material replant, boolean ability) { }

    private final JavaPlugin plugin;
    private final SkillService skills;
    private final PlacedBlocks placed;
    private final Map<Skill, Map<Material, Integer>> blockXp = new EnumMap<>(Skill.class);
    private final Set<Material> oreBonus = EnumSet.noneOf(Material.class);
    private final Map<Material, Double> rareFinds = new EnumMap<>(Material.class);
    private final Map<Material, Double> hylianFinds = new EnumMap<>(Material.class);
    private final Set<Material> hylianBlocks = EnumSet.noneOf(Material.class);
    private final Set<Material> dietFoods = EnumSet.noneOf(Material.class);
    private final Map<Location, Pending> pending = new HashMap<>();
    private boolean felling; // Tree Feller asks protection plugins with real break events; those mustn't train or fell again

    public GatheringListener(JavaPlugin plugin, SkillService skills, PlacedBlocks placed) {
        this.plugin = plugin;
        this.skills = skills;
        this.placed = placed;
        var cfg = skills.config();
        var log = plugin.getLogger();
        for (Skill s : List.of(Skill.MINING, Skill.WOODCUTTING, Skill.EXCAVATION, Skill.HERBALISM)) {
            Map<Material, Integer> table = new EnumMap<>(Material.class);
            var section = cfg.getConfigurationSection(s.key() + ".xp");
            if (section != null) for (String pattern : section.getKeys(false)) {
                for (Material m : Materials.blocks(pattern, log)) table.put(m, section.getInt(pattern));
            }
            blockXp.put(s, table);
        }
        for (String pattern : cfg.getStringList("mining.bonus-blocks")) oreBonus.addAll(Materials.blocks(pattern, log));
        for (String pattern : cfg.getStringList("herbalism.hylian-luck-blocks")) hylianBlocks.addAll(Materials.blocks(pattern, log));
        for (String pattern : cfg.getStringList("herbalism.diet-foods")) dietFoods.addAll(Materials.items(pattern, log));
        loadFinds("excavation.rare-finds", rareFinds, log);
        loadFinds("herbalism.hylian-finds", hylianFinds, log);
    }

    private void loadFinds(String path, Map<Material, Double> into, java.util.logging.Logger log) {
        var finds = skills.config().getConfigurationSection(path);
        if (finds != null) for (String item : finds.getKeys(false)) {
            for (Material m : Materials.items(item, log)) into.put(m, finds.getDouble(item));
        }
    }

    public void start() {
        plugin.getServer().getScheduler().runTaskTimer(plugin, pending::clear, 1, 1); // drops arrive the same tick; anything left had no drops
    }

    // ---- Active abilities ----

    /** The gathering skill whose ability a tool readies, or null. */
    private static Skill toolSkill(Material tool) {
        String name = tool.name();
        if (name.endsWith("_PICKAXE")) return Skill.MINING; // before _AXE, which it also ends with
        if (name.endsWith("_AXE")) return Skill.WOODCUTTING;
        if (name.endsWith("_SHOVEL")) return Skill.EXCAVATION;
        if (name.endsWith("_HOE")) return Skill.HERBALISM;
        return null;
    }

    private static String toolName(Skill skill) {
        return switch (skill) {
            case MINING -> "pickaxe";
            case WOODCUTTING -> "axe";
            case EXCAVATION -> "shovel";
            default -> "hoe";
        };
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onReady(PlayerInteractEvent event) {
        boolean air = event.getAction() == Action.RIGHT_CLICK_AIR;
        boolean plainBlock = event.getAction() == Action.RIGHT_CLICK_BLOCK && !event.getClickedBlock().getType().isInteractable();
        Player player = event.getPlayer();
        if (event.getHand() != EquipmentSlot.HAND || !(air || plainBlock) || player.isSneaking() || !skills.abilitiesOn(player)) return;
        Skill skill = toolSkill(player.getInventory().getItemInMainHand().getType());
        if (skill == null || skills.level(player, skill) < skills.config().getInt("abilities.unlock-level")) return;
        long now = System.currentTimeMillis();
        if (skills.abilities().active(player.getUniqueId(), skill.key(), now)) return;
        switch (skills.abilities().ready(player.getUniqueId(), toolName(skill), skill.key(), now)) {
            case READIED -> player.sendActionBar(SkillService.text("<color:#ffcf9e>You ready your " + toolName(skill) + "."));
            case TIRED -> player.sendActionBar(SkillService.text("<color:#ff6e6e>Too tired for " + skill.ability + " again <color:#b5b5b5>("
                    + seconds(skills.abilities().cooldownLeft(player.getUniqueId(), skill.key(), now)) + ")"));
            default -> { }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onStartBreaking(BlockDamageEvent event) {
        Player player = event.getPlayer();
        Material type = event.getBlock().getType();
        Material tool = event.getItemInHand().getType();
        if (Tag.LEAVES.isTagged(type) && toolSkill(tool) == Skill.WOODCUTTING
                && skills.level(player, Skill.WOODCUTTING) >= skills.setting(Skill.WOODCUTTING, "leaf-blower-level")) {
            event.setInstaBreak(true); // Leaf Blower
        }
        Skill skill = toolSkill(tool);
        if (skill == null || !blockXp.get(skill).containsKey(type)) return;
        long length = skills.abilities().activate(player.getUniqueId(), toolName(skill), skill.key(), skills.level(player, skill), System.currentTimeMillis());
        if (length == 0) return;
        int haste = switch (skill) {
            case MINING -> (int) skills.setting(skill, "super-breaker-haste");
            case EXCAVATION -> (int) skills.setting(skill, "giga-drill-haste");
            default -> 0;
        };
        if (haste > 0) player.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, (int) (length / 50), haste - 1, false, false, true));
        announce(player, skill, length);
    }

    /** Tells the player the ability started, when it wore off, and when it's ready again (if they're still online). */
    private void announce(Player player, Skill skill, long length) {
        player.sendActionBar(SkillService.text("<color:#ffa95e><bold>" + skill.ability + "</bold> <color:#ececec>activated for <white>" + seconds(length)));
        player.playSound(player.getLocation(), Sound.BLOCK_BEACON_POWER_SELECT, 0.6f, 1.5f);
        UUID id = player.getUniqueId();
        long cooldown = skills.abilities().cooldownLeft(id, skill.key(), System.currentTimeMillis());
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            Player p = plugin.getServer().getPlayer(id);
            if (p != null) p.sendActionBar(SkillService.text("<color:#b5b5b5>" + skill.ability + " wore off."));
        }, length / 50);
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            Player p = plugin.getServer().getPlayer(id);
            if (p != null) p.sendRichMessage("<color:#ffcf9e>Your <bold>" + skill.ability + "</bold> is ready again.");
        }, cooldown / 50);
    }

    private static String seconds(long ms) {
        return (ms + 999) / 1000 + "s";
    }

    private boolean active(Player player, Skill skill) {
        return skills.abilities().active(player.getUniqueId(), skill.key(), System.currentTimeMillis());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        skills.abilities().forgetReady(event.getPlayer().getUniqueId());
    }

    // ---- Breaking blocks ----

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (felling) return;
        Block block = event.getBlock();
        Player player = event.getPlayer();
        if (placed.remove(block) || player.getGameMode() == GameMode.CREATIVE) return;
        Material type = block.getType();

        for (Skill skill : List.of(Skill.MINING, Skill.WOODCUTTING, Skill.EXCAVATION)) {
            Integer xp = blockXp.get(skill).get(type);
            if (xp == null) continue;
            skills.give(player, skill, xp);
            boolean silk = player.getInventory().getItemInMainHand().containsEnchantment(Enchantment.SILK_TOUCH);
            if (skill == Skill.MINING && oreBonus.contains(type) && !silk) {
                pending.put(block.getLocation(), new Pending(skill, player, null, active(player, skill)));
            }
            if (skill == Skill.WOODCUTTING) {
                pending.put(block.getLocation(), new Pending(skill, player, null, false));
                if (active(player, skill)) fellTree(player, block);
            }
            if (skill == Skill.EXCAVATION) {
                rollFinds(player, block, "excavation.find.", rareFinds, skills.progress(player, skill)
                        * (active(player, skill) ? skills.setting(skill, "giga-drill-finds") : 1), "Excavation: you dug up something rare!");
                if (skills.level(player, skill) >= skills.setting(skill, "double-drops-level")) {
                    pending.put(block.getLocation(), new Pending(skill, player, null, false));
                }
            }
        }

        Integer farmXp = blockXp.get(Skill.HERBALISM).get(type);
        boolean grown = !(block.getBlockData() instanceof Ageable crop) || crop.getAge() == crop.getMaximumAge();
        if (farmXp != null && grown) {
            skills.give(player, Skill.HERBALISM, farmXp);
            boolean terra = active(player, Skill.HERBALISM);
            boolean replant = SEEDS.containsKey(type) && (terra || greenThumb(player));
            pending.put(block.getLocation(), new Pending(Skill.HERBALISM, player, replant ? type : null, terra));
            if (replant) plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (block.getType().isAir()) block.setType(type); // new crop starts at age 0
            });
        }
        if (hylianBlocks.contains(type) && skills.level(player, Skill.HERBALISM) >= skills.setting(Skill.HERBALISM, "hylian-luck-level")) {
            rollFinds(player, block, "herbalism.hylian.", hylianFinds, skills.progress(player, Skill.HERBALISM), "Hylian Luck: you found something!");
        }
    }

    /** Green Thumb: from its level, a chance to replant that grows to every time at green-thumb-full-level. */
    private boolean greenThumb(Player player) {
        int level = skills.level(player, Skill.HERBALISM);
        if (level < skills.setting(Skill.HERBALISM, "green-thumb-level")) return false;
        double chance = Math.min(1, level / Math.max(1, skills.setting(Skill.HERBALISM, "green-thumb-full-level")));
        return skills.buildUp(player, "herbalism.green-thumb", chance) > 0;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrops(BlockDropItemEvent event) {
        Pending p = pending.remove(event.getBlock().getLocation());
        if (p == null) return;
        List<Item> items = event.getItems();
        switch (p.skill()) {
            case MINING -> {
                int times = p.ability() ? (int) skills.setting(Skill.MINING, "super-breaker-drops") : 1;
                for (Item item : items) grow(item, skills.buildUp(p.player(), Skill.MINING, "max-extra-drops") + item.getItemStack().getAmount() * (times - 1));
            }
            case WOODCUTTING, EXCAVATION -> {
                if (skills.buildUp(p.player(), p.skill(), "max-double-chance") > 0) items.forEach(i -> grow(i, i.getItemStack().getAmount()));
            }
            case HERBALISM -> {
                if (p.replant() != null) takeOneSeed(items, SEEDS.get(p.replant()));
                if (p.ability()) {
                    int times = (int) skills.setting(Skill.HERBALISM, "green-terra-drops");
                    items.forEach(i -> grow(i, i.getItemStack().getAmount() * (times - 1)));
                } else if (skills.buildUp(p.player(), Skill.HERBALISM, "max-double-chance") > 0) {
                    items.forEach(i -> grow(i, i.getItemStack().getAmount()));
                }
            }
            default -> { }
        }
    }

    /** Tree Feller: the logs of the tree (and from Knock on Wood, its leaves) that the player may break, wearing the axe per log. */
    private void fellTree(Player player, Block start) {
        int limit = (int) skills.setting(Skill.WOODCUTTING, "tree-feller-max-logs");
        boolean leaves = skills.level(player, Skill.WOODCUTTING) >= skills.setting(Skill.WOODCUTTING, "knock-on-wood-level");
        Material axe = player.getInventory().getItemInMainHand().getType();
        Set<Block> seen = new HashSet<>(List.of(start));
        Set<Block> leafBlocks = new HashSet<>();
        ArrayDeque<Block> queue = new ArrayDeque<>(List.of(start));
        int felled = 0;
        felling = true;
        try {
            while (!queue.isEmpty() && felled < limit) {
                Block b = queue.poll();
                for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                    Block n = b.getRelative(dx, dy, dz);
                    if (leaves && leafBlocks.size() < MAX_LEAVES && n.getBlockData() instanceof Leaves leaf && !leaf.isPersistent()) leafBlocks.add(n);
                    if (dy < 0 || felled >= limit || n.getType() != start.getType() || !seen.add(n) || placed.isPlaced(n) || !mayBreak(player, n)) continue;
                    queue.add(n);
                    n.breakNaturally(player.getInventory().getItemInMainHand());
                    skills.give(player, Skill.WOODCUTTING, blockXp.get(Skill.WOODCUTTING).getOrDefault(n.getType(), 0));
                    felled++;
                    player.damageItemStack(EquipmentSlot.HAND, 1);
                    if (player.getInventory().getItemInMainHand().getType() != axe) return; // the axe broke
                }
            }
            for (Block leaf : leafBlocks) if (mayBreak(player, leaf)) leaf.breakNaturally(); // no tool: saplings and apples drop as from decay
        } finally {
            felling = false;
        }
    }

    /** Asks claims and other protection plugins, the way a normal break would. */
    private static boolean mayBreak(Player player, Block block) {
        var check = new BlockBreakEvent(block, player);
        check.callEvent();
        return !check.isCancelled();
    }

    private void rollFinds(Player player, Block block, String meter, Map<Material, Double> finds, double scale, String message) {
        for (var find : finds.entrySet()) {
            if (skills.buildUp(player, meter + find.getKey(), find.getValue() * scale) > 0) { // each find has its own meter
                block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5), ItemStack.of(find.getKey()));
                player.sendRichMessage("<color:#ffa95e>" + message);
            }
        }
    }

    // ---- Blast Mining and Farmer's Diet ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true) // after claims (LOW) took out protected blocks
    public void onBlast(EntityExplodeEvent event) {
        if (!(event.getEntity() instanceof TNTPrimed tnt) || !(tnt.getSource() instanceof Player player)) return;
        if (skills.level(player, Skill.MINING) < skills.setting(Skill.MINING, "blast-mining-level")) return;
        var it = event.blockList().iterator();
        while (it.hasNext()) {
            Block b = it.next();
            Integer xp = blockXp.get(Skill.MINING).get(b.getType());
            if (xp == null || placed.remove(b)) continue;
            skills.give(player, Skill.MINING, xp);
            if (oreBonus.contains(b.getType())) {
                for (ItemStack drop : b.getDrops()) b.getWorld().dropItemNaturally(b.getLocation().add(0.5, 0.5, 0.5), drop); // a second set
            } else {
                it.remove(); // stone and debris vanish instead of littering the ground
                b.setType(Material.AIR);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onOwnBlast(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof TNTPrimed tnt && tnt.getSource() instanceof Player player && event.getEntity().equals(player)
                && skills.level(player, Skill.MINING) >= skills.setting(Skill.MINING, "blast-mining-level")) {
            event.setDamage(event.getDamage() * (1 - skills.setting(Skill.MINING, "blast-mining-damage")));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEat(FoodLevelChangeEvent event) {
        if (!(event.getEntity() instanceof Player player) || event.getItem() == null || !dietFoods.contains(event.getItem().getType())) return;
        if (event.getFoodLevel() <= player.getFoodLevel() || skills.level(player, Skill.HERBALISM) < skills.setting(Skill.HERBALISM, "farmers-diet-level")) return;
        event.setFoodLevel(Math.min(20, event.getFoodLevel() + (int) Math.round(skills.scaled(player, Skill.HERBALISM, "max-diet-bonus"))));
    }

    static void grow(Item item, int extra) {
        if (extra <= 0) return;
        ItemStack stack = item.getItemStack();
        stack.setAmount(Math.min(stack.getMaxStackSize(), stack.getAmount() + extra));
        item.setItemStack(stack);
    }

    private static void takeOneSeed(List<Item> items, Material seed) {
        for (Item item : items) {
            ItemStack stack = item.getItemStack();
            if (stack.getType() != seed) continue;
            if (stack.getAmount() <= 1) items.remove(item);
            else {
                stack.setAmount(stack.getAmount() - 1);
                item.setItemStack(stack);
            }
            return;
        }
    }
}
