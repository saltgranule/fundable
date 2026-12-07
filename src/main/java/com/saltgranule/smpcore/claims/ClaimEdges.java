package com.saltgranule.smpcore.claims;

import com.saltgranule.smpcore.claims.ClaimStore.Claim;
import com.saltgranule.smpcore.claims.ClaimStore.Perm;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.type.Door;
import org.bukkit.block.data.type.Gate;
import org.bukkit.block.data.type.TrapDoor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;

import java.util.Set;

/**
 * Things that reach into a claim from outside it: pistons, flowing liquids, hoppers, dispensers and projectiles.
 * (Fire and explosions crossing the edge are handled by the claim's flags.)
 */
public final class ClaimEdges implements Listener {

    /** Blocks a projectile changes on hit, besides the ones a player could right-click. */
    private static final Set<Material> PROJECTILE_BREAKABLE = Set.of(Material.TNT, Material.CHORUS_FLOWER, Material.CHORUS_PLANT,
            Material.POINTED_DRIPSTONE, Material.DECORATED_POT, Material.BELL);

    private final ClaimProtection guard;
    private final ClaimStore store;

    public ClaimEdges(ClaimProtection guard, ClaimStore store) {
        this.guard = guard;
        this.store = store;
    }

    private Claim at(Block block) {
        return store.at(ClaimProtection.pos(block));
    }

    /** True if the block is in a claim other than {@code home} (null = the wild). */
    private boolean foreign(Claim home, Block block) {
        Claim c = at(block);
        return c != null && c != home;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        Claim home = at(event.getBlock());
        for (Block b : event.getBlocks()) {
            if (foreign(home, b) || foreign(home, b.getRelative(event.getDirection()))) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        Claim home = at(event.getBlock());
        for (Block b : event.getBlocks()) {
            // Both neighbours, since the moving direction differs between server versions; both are near the piston anyway.
            if (foreign(home, b) || foreign(home, b.getRelative(event.getDirection())) || foreign(home, b.getRelative(event.getDirection().getOppositeFace()))) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) { // water, lava, and dragon eggs teleporting
        Block from = event.getBlock(), to = event.getToBlock();
        if (from.getX() >> 4 == to.getX() >> 4 && from.getZ() >> 4 == to.getZ() >> 4) return; // most flow stays in its chunk
        if (foreign(at(from), to)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHopper(InventoryMoveItemEvent event) {
        Location source = event.getSource().getLocation(), dest = event.getDestination().getLocation();
        if (source == null || dest == null || (source.getBlockX() >> 4 == dest.getBlockX() >> 4 && source.getBlockZ() >> 4 == dest.getBlockZ() >> 4)) return;
        Claim from = at(source.getBlock());
        if (from != null && from != at(dest.getBlock())) event.setCancelled(true); // pulling out of a claim into anywhere else
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent event) { // liquids, fire, TNT or blocks placed across the edge
        if (event.getBlock().getBlockData() instanceof Directional d && foreign(at(event.getBlock()), event.getBlock().getRelative(d.getFacing()))) {
            event.setCancelled(true);
        }
    }

    @SuppressWarnings("deprecation") // see ClaimProtection.rightClick
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onProjectileHit(ProjectileHitEvent event) { // arrows on buttons, flaming arrows on TNT, wind charges on doors
        Block block = event.getHitBlock();
        if (block == null || !(event.getEntity().getShooter() instanceof Player shooter)) return;
        Material type = block.getType();
        var data = block.getBlockData();
        Perm perm;
        if (data instanceof Door || data instanceof TrapDoor || data instanceof Gate) perm = Perm.DOORS;
        else if (Tag.BUTTONS.isTagged(type) || type == Material.TARGET || type == Material.LEVER) perm = Perm.REDSTONE;
        else if (PROJECTILE_BREAKABLE.contains(type) || type.asBlockType().isInteractable()) perm = Perm.BREAK;
        else return;
        guard.check(shooter, block, perm, event);
    }
}
