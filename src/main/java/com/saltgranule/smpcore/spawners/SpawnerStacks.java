package com.saltgranule.smpcore.spawners;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Display;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.List;

/**
 * Stacked spawners: placing a spawner item touching a spawner of the same mob merges into it.
 * The stack size lives in the spawner block's own data; a floating text shows "Zombie Spawner x5".
 */
public final class SpawnerStacks implements Listener {

    private static final List<BlockFace> TOUCHING = List.of(BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST);

    private final SpawnerItems items;
    private final NamespacedKey stackKey;
    private final NamespacedKey holoKey;
    private final int maxStack;
    private final boolean requireSilk;
    private final boolean naturalSilk;

    public SpawnerStacks(Plugin plugin, SpawnerItems items, YamlConfiguration cfg) {
        this.items = items;
        this.stackKey = new NamespacedKey(plugin, "spawner_stack");
        this.holoKey = new NamespacedKey(plugin, "spawner_hologram");
        this.maxStack = Math.max(1, cfg.getInt("max-stack", 64));
        this.requireSilk = cfg.getBoolean("require-silk-touch", true);
        this.naturalSilk = cfg.getBoolean("natural-spawners-silk-touch", true);
    }

    /** Stack size of a spawner block: 0 for natural (dungeon) spawners, 1+ for ones players placed. */
    public int size(CreatureSpawner spawner) {
        return spawner.getPersistentDataContainer().getOrDefault(stackKey, PersistentDataType.INTEGER, 0);
    }

    // An egg would turn any spawner into any mob: a $1,500 chicken spawner into a $30,000 iron golem one.
    @EventHandler(priority = EventPriority.LOW)
    public void onEgg(org.bukkit.event.player.PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        var item = event.getItem();
        if (event.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK || block == null || item == null
                || block.getType() != org.bukkit.Material.SPAWNER && block.getType() != org.bukkit.Material.TRIAL_SPAWNER
                || !item.getType().name().endsWith("_SPAWN_EGG") || event.getPlayer().getGameMode() == GameMode.CREATIVE) return;
        event.setUseItemInHand(org.bukkit.event.Event.Result.DENY);
        event.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
        event.getPlayer().sendRichMessage("<color:#ff6e6e>Spawn eggs can't change a spawner's mob.");
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        EntityType type = items.type(event.getItemInHand());
        if (type == null) return;
        Player player = event.getPlayer();

        for (BlockFace face : TOUCHING) {
            Block neighbour = event.getBlockPlaced().getRelative(face);
            if (!(neighbour.getState() instanceof CreatureSpawner other) || other.getSpawnedType() != type) continue;
            int size = size(other);
            if (size == 0 || size >= maxStack) continue; // natural spawners don't stack; full stacks are skipped
            event.setCancelled(true); // merge instead of placing a second block
            if (player.getGameMode() != GameMode.CREATIVE) {
                ItemStack hand = player.getInventory().getItem(event.getHand());
                hand.setAmount(hand.getAmount() - 1);
                player.getInventory().setItem(event.getHand(), hand.getAmount() > 0 ? hand : null);
            }
            setSize(other, size + 1);
            player.sendActionBar(Component.text("Stacked: " + (size + 1) + "/" + maxStack, TextColor.color(0x6FDC8C)));
            return;
        }

        CreatureSpawner spawner = (CreatureSpawner) event.getBlockPlaced().getState();
        spawner.setSpawnedType(type);
        setSize(spawner, 1);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (!(event.getBlock().getState() instanceof CreatureSpawner spawner)) return;
        Player player = event.getPlayer();
        EntityType type = spawner.getSpawnedType();
        int size = size(spawner);
        boolean silk = player.getInventory().getItemInMainHand().containsEnchantment(Enchantment.SILK_TOUCH);
        boolean creative = player.getGameMode() == GameMode.CREATIVE;

        if (size == 0) { // natural dungeon spawner: vanilla behaviour, plus Silk Touch pickup if enabled
            if (naturalSilk && silk && type != null && !creative) {
                event.setExpToDrop(0);
                drop(event.getBlock(), type, 1);
            }
            return;
        }
        if (requireSilk && !silk && !creative) {
            event.setCancelled(true); // never let a stack be destroyed by accident
            player.sendRichMessage("<color:#ff6e6e>Use a Silk Touch pickaxe to pick up spawners.");
            return;
        }
        event.setExpToDrop(0);
        event.setDropItems(false);
        int taken = player.isSneaking() ? 1 : size; // sneak-break takes one, normal break takes the whole stack
        if (taken < size) {
            event.setCancelled(true);
            setSize(spawner, size - taken);
        } else {
            removeHologram(event.getBlock());
        }
        if (!creative && type != null) drop(event.getBlock(), type, taken);
    }

    private void drop(Block block, EntityType type, int amount) {
        ItemStack item = items.create(type);
        Location at = block.getLocation().add(0.5, 0.5, 0.5);
        for (int left = amount; left > 0; left -= item.getMaxStackSize()) {
            ItemStack stack = item.clone();
            stack.setAmount(Math.min(left, item.getMaxStackSize()));
            block.getWorld().dropItemNaturally(at, stack);
        }
    }

    private void setSize(CreatureSpawner spawner, int size) {
        spawner.getPersistentDataContainer().set(stackKey, PersistentDataType.INTEGER, size);
        spawner.update(true, false);
        updateHologram(spawner.getBlock(), spawner.getSpawnedType(), size);
    }

    private void updateHologram(Block block, EntityType type, int size) {
        removeHologram(block);
        if (type == null) return;
        block.getWorld().spawn(hologramSpot(block), TextDisplay.class, display -> {
            display.text(SpawnerItems.name(type).append(Component.text(" x" + size, TextColor.color(0xFFFFFF)).decoration(TextDecoration.BOLD, false)));
            display.setBillboard(Display.Billboard.CENTER);
            display.getPersistentDataContainer().set(holoKey, PersistentDataType.BOOLEAN, true);
        });
    }

    private void removeHologram(Block block) {
        block.getWorld().getNearbyEntitiesByType(TextDisplay.class, hologramSpot(block), 0.5).stream()
                .filter(d -> d.getPersistentDataContainer().has(holoKey))
                .forEach(TextDisplay::remove);
    }

    private static Location hologramSpot(Block block) {
        return block.getLocation().add(0.5, 1.3, 0.5);
    }
}
