package com.saltgranule.smpcore.claims;

import com.saltgranule.smpcore.claims.ClaimStore.Perm;
import com.saltgranule.smpcore.claims.ClaimStore.Pos;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Door;
import org.bukkit.block.data.type.Gate;
import org.bukkit.block.data.type.TrapDoor;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Projectile;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import com.saltgranule.smpcore.claims.ClaimStore.Flag;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Block and container protection (every action in a claim needs the matching permission for the player's role)
 * and the claim-wide flags: PvP, explosions, fire and mob griefing.
 */
public final class ClaimProtection implements Listener {

    private static final Set<Material> STATIONS = Set.of(Material.CRAFTING_TABLE, Material.ENCHANTING_TABLE, Material.GRINDSTONE,
            Material.STONECUTTER, Material.LOOM, Material.CARTOGRAPHY_TABLE, Material.SMITHING_TABLE);
    /** Items that change the block they're used on (tilling, stripping, waxing, lighting, re-typing a spawner...). */
    private static final Set<Material> BLOCK_CHANGING_ITEMS = Set.of(Material.BONE_MEAL, Material.FLINT_AND_STEEL, Material.FIRE_CHARGE,
            Material.HONEYCOMB, Material.BRUSH, Material.SHEARS, Material.GLASS_BOTTLE, Material.ARMOR_STAND, Material.END_CRYSTAL);

    private final ClaimStore store;
    private final Map<UUID, Long> lastWarning = new HashMap<>();

    public ClaimProtection(ClaimStore store) {
        this.store = store;
    }

    public static Pos pos(Block block) {
        return new Pos(block.getWorld().getName(), block.getX() >> 4, block.getZ() >> 4);
    }

    /** Cancels the event if the player may not do {@code perm} at {@code block}. */
    void check(Player player, Block block, Perm perm, Cancellable event) {
        if (store.allowed(player.getUniqueId(), pos(block), perm) || player.hasPermission("smpcore.claims.bypass")) return;
        event.setCancelled(true);
        long now = System.currentTimeMillis();
        if (now - lastWarning.getOrDefault(player.getUniqueId(), 0L) > 3000) { // mining against a claim wall shouldn't flood chat
            lastWarning.put(player.getUniqueId(), now);
            player.sendRichMessage("<color:#ff6e6e>You can't do that in <white>" + store.at(pos(block)).name + "</white>.");
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        check(event.getPlayer(), event.getBlock(), Perm.BREAK, event);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        check(event.getPlayer(), event.getBlock(), Perm.PLACE, event);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        check(event.getPlayer(), event.getBlock(), Perm.PLACE, event);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent event) {
        check(event.getPlayer(), event.getBlock(), Perm.BREAK, event);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSign(SignChangeEvent event) {
        check(event.getPlayer(), event.getBlock(), Perm.PLACE, event);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntityPlace(EntityPlaceEvent event) { // boats, minecarts, armour stands
        if (event.getPlayer() != null) check(event.getPlayer(), event.getBlock(), Perm.PLACE, event);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHangingPlace(HangingPlaceEvent event) { // item frames, paintings
        if (event.getPlayer() != null) check(event.getPlayer(), event.getBlock(), Perm.PLACE, event);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (block == null || event.useInteractedBlock() == org.bukkit.event.Event.Result.DENY) return; // already handled, e.g. a chest shop
        Perm perm = event.getAction() == Action.PHYSICAL ? physical(block)
                : event.getAction() == Action.RIGHT_CLICK_BLOCK ? rightClick(block, event.getItem(), event.getPlayer().isSneaking()) : null;
        if (perm != null) check(event.getPlayer(), block, perm, event);
    }

    // ---- flags ----

    private static Player attacker(org.bukkit.entity.Entity damager) {
        if (damager instanceof Player p) return p;
        return damager instanceof Projectile proj && proj.getShooter() instanceof Player p ? p : null;
    }

    private boolean pvpAllowed(Player a, Player b) {
        return store.flag(pos(a.getLocation().getBlock()), Flag.PVP) && store.flag(pos(b.getLocation().getBlock()), Flag.PVP);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPvp(EntityDamageByEntityEvent event) {
        Player attacker = attacker(event.getDamager());
        if (!(event.getEntity() instanceof Player victim) || attacker == null || attacker.equals(victim) || pvpAllowed(attacker, victim)) return;
        event.setCancelled(true);
        attacker.sendActionBar(net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().deserialize("<color:#ff6e6e>PvP is off here."));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSplash(PotionSplashEvent event) {
        if (!(event.getPotion().getShooter() instanceof Player thrower)) return;
        for (var hit : event.getAffectedEntities()) {
            if (hit instanceof Player victim && !victim.equals(thrower) && !pvpAllowed(thrower, victim)) event.setIntensity(victim, 0);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(b -> !store.flag(pos(b), Flag.EXPLOSIONS));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) { // beds and respawn anchors
        event.blockList().removeIf(b -> !store.flag(pos(b), Flag.EXPLOSIONS));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        if (!store.flag(pos(event.getBlock()), Flag.FIRE)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFireSpread(BlockSpreadEvent event) {
        Material source = event.getSource().getType();
        if ((source == Material.FIRE || source == Material.SOUL_FIRE) && !store.flag(pos(event.getBlock()), Flag.FIRE)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent event) {
        // Players lighting fires are covered by permissions; this stops lava, lightning, spread and mob fireballs.
        if (!(event.getIgnitingEntity() instanceof Player) && !store.flag(pos(event.getBlock()), Flag.FIRE)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onMobGrief(EntityChangeBlockEvent event) { // endermen, zombies breaking doors, ravagers, withers, silverfish
        if (event.getEntity() instanceof Monster && !store.flag(pos(event.getBlock()), Flag.MOB_GRIEFING)) event.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastWarning.remove(event.getPlayer().getUniqueId());
    }

    private static Perm physical(Block block) {
        Material type = block.getType();
        if (type == Material.FARMLAND || type == Material.TURTLE_EGG || type == Material.SNIFFER_EGG) return Perm.BREAK;
        if (Tag.PRESSURE_PLATES.isTagged(type) || type == Material.TRIPWIRE) return Perm.REDSTONE;
        return null;
    }

    @SuppressWarnings("deprecation") // isInteractable has no replacement; it over-matches a little, which only errs on the safe side
    private static Perm rightClick(Block block, ItemStack item, boolean sneaking) {
        boolean holding = item != null && !item.isEmpty();
        // Sneaking with an item in hand uses the item instead of the block, as in vanilla.
        if (!(sneaking && holding)) {
            Material type = block.getType();
            var data = block.getBlockData();
            if (data instanceof Door || data instanceof TrapDoor || data instanceof Gate) return Perm.DOORS;
            if (Tag.BUTTONS.isTagged(type) || type == Material.LEVER) return Perm.REDSTONE;
            if (STATIONS.contains(type) || Tag.ANVIL.isTagged(type)) return Perm.STATIONS;
            if (block.getState(false) instanceof InventoryHolder) return Perm.CONTAINERS;
            if (type.asBlockType().isInteractable()) return Perm.BREAK; // repeaters, note blocks, signs, cake, cauldrons, beds...
        }
        if (!holding) return null;
        Material i = item.getType();
        String n = i.name();
        if (BLOCK_CHANGING_ITEMS.contains(i) || n.endsWith("_HOE") || n.endsWith("_SHOVEL") || n.endsWith("_AXE") || n.endsWith("_SPAWN_EGG")) {
            return Perm.BREAK;
        }
        return null;
    }
}
