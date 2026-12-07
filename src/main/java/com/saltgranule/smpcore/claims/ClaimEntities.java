package com.saltgranule.smpcore.claims;

import com.saltgranule.smpcore.claims.ClaimStore.Flag;
import com.saltgranule.smpcore.claims.ClaimStore.Perm;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.Allay;
import org.bukkit.entity.Animals;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Golem;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Vehicle;
import org.bukkit.entity.WaterMob;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBucketEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.inventory.InventoryHolder;

/**
 * Entities in claims: spawner mobs (so nobody drains a farm), animals, villagers and pets, and decorations
 * (item frames, armour stands, paintings, boats, minecarts). Natural hostile mobs can always be killed.
 */
public final class ClaimEntities implements Listener {

    private final ClaimProtection guard;
    private final ClaimStore store;

    public ClaimEntities(ClaimProtection guard, ClaimStore store) {
        this.guard = guard;
        this.store = store;
    }

    /** The player behind an attack: directly, by projectile, or by their tamed pet. */
    private static Player attacker(Entity damager) {
        if (damager instanceof Player p) return p;
        if (damager instanceof Projectile proj && proj.getShooter() instanceof Player p) return p;
        return damager instanceof Tameable pet && pet.getOwner() instanceof Player p ? p : null;
    }

    /** What hurting or breaking this entity needs, or null if anyone may. */
    private static Perm perm(Entity e) {
        if (e instanceof Player) return null;
        if (e instanceof Hanging || e instanceof ArmorStand || e instanceof EnderCrystal || (e instanceof Vehicle && !(e instanceof LivingEntity))) {
            return Perm.BREAK;
        }
        if (e.fromMobSpawner()) return Perm.SPAWNER_MOBS;
        if (e instanceof Animals || e instanceof AbstractVillager || e instanceof WaterMob || e instanceof Allay
                || (e instanceof Golem && !(e instanceof Enemy)) || (e instanceof Tameable t && t.isTamed())) {
            return Perm.ANIMALS;
        }
        return null;
    }

    private void check(Player player, Entity target, Perm perm, Cancellable event) {
        if (perm != null) guard.check(player, target.getLocation().getBlock(), perm, event);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        Player attacker = attacker(event.getDamager());
        if (attacker != null && !attacker.equals(event.getEntity())) check(attacker, event.getEntity(), perm(event.getEntity()), event);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onExplosionDamage(EntityDamageEvent event) {
        var cause = event.getCause();
        if ((cause == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION || cause == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION)
                && perm(event.getEntity()) == Perm.BREAK && !store.flag(ClaimProtection.pos(event.getEntity().getLocation().getBlock()), Flag.EXPLOSIONS)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHangingBreak(HangingBreakEvent event) {
        if (event instanceof HangingBreakByEntityEvent byEntity) {
            Player remover = byEntity.getRemover() == null ? null : attacker(byEntity.getRemover());
            if (remover != null) check(remover, event.getEntity(), Perm.BREAK, event);
        } else if (event.getCause() == HangingBreakEvent.RemoveCause.EXPLOSION
                && !store.flag(ClaimProtection.pos(event.getEntity().getLocation().getBlock()), Flag.EXPLOSIONS)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onVehicleDamage(VehicleDamageEvent event) {
        Player attacker = event.getAttacker() == null ? null : attacker(event.getAttacker());
        if (attacker != null) check(attacker, event.getVehicle(), perm(event.getVehicle()), event);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onVehicleDestroy(VehicleDestroyEvent event) {
        Player attacker = event.getAttacker() == null ? null : attacker(event.getAttacker());
        if (attacker != null) check(attacker, event.getVehicle(), perm(event.getVehicle()), event);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Entity e = event.getRightClicked();
        if (e instanceof AbstractVillager) return; // trading is fine, so trading halls can be public
        Perm perm;
        if (e instanceof ItemFrame || (e instanceof InventoryHolder && !(e instanceof LivingEntity))) perm = Perm.CONTAINERS; // chest boats, chest minecarts
        else perm = perm(e) == Perm.BREAK ? null : perm(e); // riding boats and minecarts is fine
        check(event.getPlayer(), e, perm, event);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent event) {
        check(event.getPlayer(), event.getRightClicked(), Perm.CONTAINERS, event);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBucketEntity(PlayerBucketEntityEvent event) { // fish and axolotls
        check(event.getPlayer(), event.getEntity(), Perm.ANIMALS, event);
    }
}
