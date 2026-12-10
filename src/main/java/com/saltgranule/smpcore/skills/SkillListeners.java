package com.saltgranule.smpcore.skills;

import com.saltgranule.smpcore.core.Materials;
import com.saltgranule.smpcore.spawners.MobStacks;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayDeque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Where every skill earns XP and applies its bonus. All numbers come from skills.yml. */
public final class SkillListeners implements Listener {

    private static final Map<Material, Material> SEEDS = Map.of(
            Material.WHEAT, Material.WHEAT_SEEDS, Material.CARROTS, Material.CARROT, Material.POTATOES, Material.POTATO,
            Material.BEETROOTS, Material.BEETROOT_SEEDS, Material.NETHER_WART, Material.NETHER_WART);

    /** A natural block a player just broke, waiting for its drops (BlockDropItemEvent comes right after the break). */
    private record Pending(Skill skill, Player player, Material replant) { }

    private final JavaPlugin plugin;
    private final SkillService skills;
    private final PlacedBlocks placed;
    private final Map<Skill, Map<Material, Integer>> blockXp = new EnumMap<>(Skill.class);
    private final Set<Material> oreBonus = EnumSet.noneOf(Material.class);
    private final Map<Material, Double> rareFinds = new EnumMap<>(Material.class);
    private final Map<Location, Pending> pending = new HashMap<>();
    private final Map<UUID, Location> lastFallXp = new HashMap<>();
    private final Map<UUID, Long> lastFallTime = new HashMap<>();
    private final Set<EntityDamageEvent.DamageCause> enduranceIgnored = EnumSet.noneOf(EntityDamageEvent.DamageCause.class);

    public SkillListeners(JavaPlugin plugin, SkillService skills, PlacedBlocks placed) {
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
        for (String cause : cfg.getStringList("endurance.ignored-causes")) {
            try {
                enduranceIgnored.add(EntityDamageEvent.DamageCause.valueOf(cause));
            } catch (IllegalArgumentException e) {
                log.warning("skills.yml: unknown damage cause " + cause);
            }
        }
        var finds = cfg.getConfigurationSection("excavation.rare-finds");
        if (finds != null) for (String item : finds.getKeys(false)) {
            for (Material m : Materials.items(item, log)) rareFinds.put(m, finds.getDouble(item));
        }
    }

    public void start() {
        plugin.getServer().getScheduler().runTaskTimer(plugin, pending::clear, 1, 1); // drops arrive the same tick; anything left had no drops
    }

    // ---- Blocks: mining, woodcutting, excavation, farming ----

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        Player player = event.getPlayer();
        if (placed.remove(block) || player.getGameMode() == GameMode.CREATIVE) return;
        Material type = block.getType();

        for (Skill skill : List.of(Skill.MINING, Skill.WOODCUTTING, Skill.EXCAVATION)) {
            Integer xp = blockXp.get(skill).get(type);
            if (xp == null) continue;
            skills.give(player, skill, xp);
            boolean silk = player.getInventory().getItemInMainHand().containsEnchantment(Enchantment.SILK_TOUCH);
            if (skill == Skill.MINING && oreBonus.contains(type) && !silk) pending.put(block.getLocation(), new Pending(skill, player, null));
            if (skill == Skill.WOODCUTTING) {
                pending.put(block.getLocation(), new Pending(skill, player, null));
                maybeFellTree(player, block);
            }
            if (skill == Skill.EXCAVATION) rollRareFind(player, block);
        }

        Integer farmXp = blockXp.get(Skill.HERBALISM).get(type);
        boolean grown = !(block.getBlockData() instanceof Ageable crop) || crop.getAge() == crop.getMaximumAge();
        if (farmXp != null && grown) {
            skills.give(player, Skill.HERBALISM, farmXp);
            boolean replant = SEEDS.containsKey(type) && skills.level(player, Skill.HERBALISM) >= skills.setting(Skill.HERBALISM, "replant-level");
            pending.put(block.getLocation(), new Pending(Skill.HERBALISM, player, replant ? type : null));
            if (replant) plugin.getServer().getScheduler().runTask(plugin, () -> {
                if (block.getType().isAir()) block.setType(type); // new crop starts at age 0
            });
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrops(BlockDropItemEvent event) {
        Pending p = pending.remove(event.getBlock().getLocation());
        if (p == null) return;
        List<Item> items = event.getItems();
        switch (p.skill()) {
            case MINING -> {
                for (Item item : items) grow(item, skills.buildUp(p.player(), Skill.MINING, "max-extra-drops"));
            }
            case WOODCUTTING -> {
                if (skills.buildUp(p.player(), Skill.WOODCUTTING, "max-double-chance") > 0) items.forEach(i -> grow(i, i.getItemStack().getAmount()));
            }
            case HERBALISM -> {
                if (skills.buildUp(p.player(), Skill.HERBALISM, "max-double-chance") > 0) items.forEach(i -> grow(i, i.getItemStack().getAmount()));
                if (p.replant() != null) takeOneSeed(items, SEEDS.get(p.replant()));
            }
            default -> { }
        }
    }

    private void maybeFellTree(Player player, Block start) {
        if (skills.level(player, Skill.WOODCUTTING) < skills.setting(Skill.WOODCUTTING, "tree-feller-level")) return;
        if (skills.buildUp(player, Skill.WOODCUTTING, "max-tree-feller-chance") == 0) return;
        int limit = (int) skills.setting(Skill.WOODCUTTING, "tree-feller-max-logs");
        ItemStack tool = player.getInventory().getItemInMainHand();
        Set<Block> seen = new HashSet<>(List.of(start));
        ArrayDeque<Block> queue = new ArrayDeque<>(List.of(start));
        int felled = 0;
        while (!queue.isEmpty() && felled < limit) {
            Block b = queue.poll();
            for (int dx = -1; dx <= 1; dx++) for (int dy = 0; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                Block n = b.getRelative(dx, dy, dz);
                if (n.getType() != start.getType() || !seen.add(n) || placed.isPlaced(n)) continue;
                queue.add(n);
                n.breakNaturally(tool); // fires no events, so no XP loop
                skills.give(player, Skill.WOODCUTTING, blockXp.get(Skill.WOODCUTTING).getOrDefault(n.getType(), 0));
                felled++;
            }
        }
    }

    private void rollRareFind(Player player, Block block) {
        double scale = skills.progress(player, Skill.EXCAVATION);
        for (var find : rareFinds.entrySet()) {
            if (skills.buildUp(player, "excavation.find." + find.getKey(), find.getValue() * scale) > 0) { // each find has its own meter
                block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5), ItemStack.of(find.getKey()));
                player.sendRichMessage("<color:#ffa95e>Excavation: you dug up something rare!");
            }
        }
    }

    private static void grow(Item item, int extra) {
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

    // ---- Falls and damage: acrobatics, endurance ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFall(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player) || event.getCause() != EntityDamageEvent.DamageCause.FALL) return;
        if (skills.buildUp(player, Skill.ACROBATICS, "max-roll-chance") > 0) {
            event.setCancelled(true);
            player.sendActionBar(net.kyori.adventure.text.Component.text("You rolled! No fall damage.", net.kyori.adventure.text.format.TextColor.color(0xFFA95E)));
            return;
        }
        event.setDamage(event.getDamage() * (1 - skills.scaled(player, Skill.ACROBATICS, "max-reduction")));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamageTaken(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player) || player.getGameMode() != GameMode.SURVIVAL) return;
        double damage = event.getFinalDamage();
        if (damage <= 0 || damage >= player.getHealth()) return; // no XP for deaths
        if (!enduranceIgnored.contains(event.getCause())) {
            skills.give(player, Skill.ENDURANCE, damage * skills.setting(Skill.ENDURANCE, "xp-per-damage"));
        }
        if (event.getCause() == EntityDamageEvent.DamageCause.FALL && damage >= 2 && freshFall(player)) {
            skills.give(player, Skill.ACROBATICS, damage * skills.setting(Skill.ACROBATICS, "xp-per-damage"));
        }
    }

    /** Fall XP needs a cooldown and a new spot, so jumping off the same ledge repeatedly doesn't work. */
    private boolean freshFall(Player player) {
        long now = System.currentTimeMillis();
        Location last = lastFallXp.get(player.getUniqueId());
        boolean cooled = now - lastFallTime.getOrDefault(player.getUniqueId(), 0L) >= skills.setting(Skill.ACROBATICS, "cooldown-seconds") * 1000;
        double minDistance = skills.setting(Skill.ACROBATICS, "min-distance");
        boolean moved = last == null || !last.getWorld().equals(player.getWorld()) || last.distanceSquared(player.getLocation()) >= minDistance * minDistance;
        if (!cooled || !moved) return false;
        lastFallXp.put(player.getUniqueId(), player.getLocation());
        lastFallTime.put(player.getUniqueId(), now);
        return true;
    }

    // ---- Fighting: unarmed, swords, axes, archery ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof LivingEntity target) || target instanceof ArmorStand) return;
        double spawnerFactor = fromSpawner(target) ? skills.config().getDouble("spawner-mob-xp-multiplier", 0.5) : 1;

        if (event.getDamager() instanceof Player player && event.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK) {
            ItemStack hand = player.getInventory().getItemInMainHand();
            if (hand.isEmpty()) {
                event.setDamage(event.getDamage() + skills.scaled(player, Skill.UNARMED, "max-bonus-damage"));
                skills.give(player, Skill.UNARMED, event.getFinalDamage() * skills.setting(Skill.UNARMED, "xp-per-damage") * spawnerFactor);
            } else if (weaponSkill(hand.getType()) != null) {
                event.setDamage(event.getDamage() * (1 + skills.scaled(player, weaponSkill(hand.getType()), "max-bonus-damage")));
            }
        } else if (event.getDamager() instanceof AbstractArrow arrow && arrow.getShooter() instanceof Player player) {
            event.setDamage(event.getDamage() * (1 + skills.scaled(player, Skill.ARCHERY, "max-bonus-damage")));
            skills.give(player, Skill.ARCHERY, event.getFinalDamage() * skills.setting(Skill.ARCHERY, "xp-per-damage") * spawnerFactor);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onKill(EntityDeathEvent event) {
        LivingEntity dead = event.getEntity();
        Player killer = dead.getKiller();
        Skill weapon = killer == null ? null : weaponSkill(killer.getInventory().getItemInMainHand().getType());
        if (weapon == null || dead instanceof Player) return;
        var maxHealth = dead.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
        Double single = MobStacks.singleHealth(plugin, dead); // a stack's health is scaled up; XP scales by stack size below instead
        double xp = (single != null ? single : maxHealth == null ? 10 : maxHealth.getValue()) * skills.setting(weapon, "xp-per-max-health");
        if (fromSpawner(dead)) xp *= skills.config().getDouble("spawner-mob-xp-multiplier", 0.5);
        int stack = MobStacks.count(plugin, dead);
        if (stack > 1) xp *= Math.pow(stack, skills.config().getDouble("stacked-mob-xp-exponent", 0.75)); // bigger stacks give more, but far less than per mob
        skills.give(killer, weapon, xp);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (skills.buildUp(player, Skill.ARCHERY, "max-save-arrow-chance") > 0) {
            event.setConsumeItem(false);
            // The arrow wasn't paid for, so it can't be picked up (otherwise it would duplicate arrows).
            if (event.getProjectile() instanceof AbstractArrow arrow) arrow.setPickupStatus(AbstractArrow.PickupStatus.CREATIVE_ONLY);
        }
    }

    // ---- Fishing ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFish(PlayerFishEvent event) {
        Player player = event.getPlayer();
        switch (event.getState()) {
            case FISHING -> {
                double faster = 1 - skills.scaled(player, Skill.FISHING, "max-faster-bite");
                var hook = event.getHook();
                hook.setWaitTime((int) (hook.getMinWaitTime() * faster), (int) (hook.getMaxWaitTime() * faster));
            }
            case CAUGHT_FISH -> {
                Material caught = event.getCaught() instanceof Item item ? item.getItemStack().getType() : null;
                double xp = caught == null ? 0 : skills.config().getDouble("fishing.xp." + caught.name(), skills.setting(Skill.FISHING, "xp-per-catch"));
                skills.give(player, Skill.FISHING, xp);
                if (event.getCaught() instanceof Item item && skills.buildUp(player, Skill.FISHING, "max-double-chance") > 0) {
                    grow(item, 1);
                }
            }
            default -> { }
        }
    }

    /** The skill a weapon trains: Swords for blades and stabbing weapons, Axes for heavy ones; null if it isn't a weapon. */
    private static Skill weaponSkill(Material type) {
        String name = type.name();
        if (name.endsWith("_SWORD") || name.endsWith("_SPEAR") || type == Material.TRIDENT) return Skill.SWORDS;
        if (name.endsWith("_AXE") || type == Material.MACE) return Skill.AXES;
        return null;
    }

    private static boolean fromSpawner(LivingEntity entity) {
        return entity.getEntitySpawnReason() == CreatureSpawnEvent.SpawnReason.SPAWNER;
    }
}
