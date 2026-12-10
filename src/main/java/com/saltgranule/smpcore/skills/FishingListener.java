package com.saltgranule.smpcore.skills;

import com.saltgranule.smpcore.core.Materials;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.loot.LootContext;
import org.bukkit.loot.Lootable;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/** Fishing: XP, Master Angler, Double Catch, Treasure Hunter, Shake, Fisherman's Diet and Ice Fishing. Numbers from skills.yml. */
public final class FishingListener implements Listener {

    /** Treasures unlocked at {@code level}, by weight. */
    private record Tier(int level, Map<Material, Integer> weights) { }

    private final SkillService skills;
    private final List<Tier> tiers = new ArrayList<>();
    private final Set<Material> dietFoods = EnumSet.noneOf(Material.class);

    public FishingListener(JavaPlugin plugin, SkillService skills) {
        this.skills = skills;
        var log = plugin.getLogger();
        var section = skills.config().getConfigurationSection("fishing.treasures");
        if (section != null) for (String level : section.getKeys(false)) {
            Map<Material, Integer> weights = new EnumMap<>(Material.class);
            var tier = section.getConfigurationSection(level);
            for (String item : tier.getKeys(false)) for (Material m : Materials.items(item, log)) weights.put(m, tier.getInt(item));
            tiers.add(new Tier(Integer.parseInt(level), weights));
        }
        for (String pattern : skills.config().getStringList("fishing.diet-foods")) dietFoods.addAll(Materials.items(pattern, log));
    }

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
                    GatheringListener.grow(item, 1);
                }
                treasure(player);
            }
            case CAUGHT_ENTITY -> {
                if (event.getCaught() instanceof LivingEntity mob && !(mob instanceof Player) && !(mob instanceof ArmorStand)) shake(player, mob);
            }
            default -> { }
        }
    }

    /** Treasure Hunter: now and then a catch brings up a treasure from the tiers the player has reached. */
    private void treasure(Player player) {
        if (skills.buildUp(player, Skill.FISHING, "max-treasure-chance") == 0) return;
        int level = skills.level(player, Skill.FISHING);
        Map<Material, Integer> pool = new EnumMap<>(Material.class);
        for (Tier t : tiers) if (t.level() <= level) pool.putAll(t.weights());
        int total = pool.values().stream().mapToInt(Integer::intValue).sum();
        if (total <= 0) return;
        int roll = ThreadLocalRandom.current().nextInt(total);
        for (var e : pool.entrySet()) {
            roll -= e.getValue();
            if (roll >= 0) continue;
            ItemStack prize = ItemStack.of(e.getKey());
            player.getInventory().addItem(prize).values().forEach(left -> player.getWorld().dropItemNaturally(player.getLocation(), left));
            player.sendRichMessage("<color:#ffa95e>Treasure Hunter: <color:#ececec>you fished up <white><item></white>!",
                    Placeholder.component("item", prize.effectiveName()));
            return;
        }
    }

    /** Shake: reeling in a hooked mob hurts it and shakes one of its normal drops loose. Not spawner mobs: farms would be milked without killing. */
    private void shake(Player player, LivingEntity mob) {
        if (skills.level(player, Skill.FISHING) < skills.setting(Skill.FISHING, "shake-level")) return;
        if (mob.getEntitySpawnReason() == CreatureSpawnEvent.SpawnReason.SPAWNER || !(mob instanceof Lootable lootable) || lootable.getLootTable() == null) return;
        if (skills.buildUp(player, Skill.FISHING, "max-shake-chance") == 0) return;
        double before = mob.getHealth();
        mob.damage(skills.setting(Skill.FISHING, "shake-damage"), player);
        if (!mob.isDead() && mob.getHealth() >= before) return; // the hit was refused (a claim, or the mob can't be hurt)
        List<ItemStack> loot;
        try {
            loot = new ArrayList<>(lootable.getLootTable().populateLoot(ThreadLocalRandom.current(),
                    new LootContext.Builder(mob.getLocation()).lootedEntity(mob).killer(player).build()));
        } catch (IllegalArgumentException e) {
            return; // a loot table that needs more than a kill to roll
        }
        loot.removeIf(ItemStack::isEmpty);
        if (loot.isEmpty()) return;
        ItemStack drop = loot.get(ThreadLocalRandom.current().nextInt(loot.size())).asOne();
        player.getWorld().dropItemNaturally(player.getLocation(), drop);
        skills.give(player, Skill.FISHING, skills.setting(Skill.FISHING, "shake-xp"));
        player.sendActionBar(SkillService.text("<color:#ffa95e>Shake! <color:#ececec>Something fell off."));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEat(FoodLevelChangeEvent event) { // Fisherman's Diet
        if (!(event.getEntity() instanceof Player player) || event.getItem() == null || !dietFoods.contains(event.getItem().getType())) return;
        if (event.getFoodLevel() <= player.getFoodLevel() || skills.level(player, Skill.FISHING) < skills.setting(Skill.FISHING, "fishermans-diet-level")) return;
        event.setFoodLevel(Math.min(20, event.getFoodLevel() + (int) Math.round(skills.scaled(player, Skill.FISHING, "max-diet-bonus"))));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onIceFishing(PlayerInteractEvent event) {
        Block ice = event.getClickedBlock();
        Player player = event.getPlayer();
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND || ice == null || ice.getType() != Material.ICE) return;
        if (player.getInventory().getItemInMainHand().getType() != Material.FISHING_ROD || ice.getRelative(BlockFace.DOWN).getType() != Material.WATER) return;
        if (skills.level(player, Skill.FISHING) < skills.setting(Skill.FISHING, "ice-fishing-level") || !GatheringListener.mayBreak(player, ice)) return;
        ice.setType(Material.WATER);
        event.setCancelled(true); // the click opened the hole; casting is the next click
    }
}
