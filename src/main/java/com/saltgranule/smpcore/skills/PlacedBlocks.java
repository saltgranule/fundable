package com.saltgranule.smpcore.skills;

import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.Arrays;
import java.util.List;

/**
 * Remembers player-placed blocks (saved in each chunk's data), so placing and re-mining
 * ores or logs gives no skill XP or bonus drops. Pistons carry the mark along.
 */
public final class PlacedBlocks implements Listener {

    private final NamespacedKey key;

    public PlacedBlocks(Plugin plugin) {
        this.key = new NamespacedKey(plugin, "placed");
    }

    public boolean isPlaced(Block block) {
        long packed = pack(block);
        return Arrays.stream(read(block)).anyMatch(p -> p == packed);
    }

    /** Forgets the block; returns true if it had been placed by a player. */
    public boolean remove(Block block) {
        long packed = pack(block);
        long[] current = read(block);
        long[] kept = Arrays.stream(current).filter(p -> p != packed).toArray();
        if (kept.length == current.length) return false;
        write(block, kept);
        return true;
    }

    public void add(Block block) {
        if (isPlaced(block)) return;
        long[] current = read(block);
        long[] grown = Arrays.copyOf(current, current.length + 1);
        grown[current.length] = pack(block);
        write(block, grown);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        add(event.getBlockPlaced());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        move(event.getBlocks(), event.getDirection());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        move(event.getBlocks(), event.getDirection());
    }

    /** Pushed blocks count as placed wherever they end up (moving natural ore with a piston shouldn't make it re-minable for XP). */
    private void move(List<Block> blocks, BlockFace direction) {
        for (Block b : blocks) remove(b);
        for (Block b : blocks) add(b.getRelative(direction));
    }

    // shortcut: one long[] per chunk, scanned linearly; fine for normal builds, switch to a per-chunk set cache if huge builds lag.
    private long[] read(Block block) {
        long[] data = block.getChunk().getPersistentDataContainer().get(key, PersistentDataType.LONG_ARRAY);
        return data == null ? new long[0] : data;
    }

    private void write(Block block, long[] data) {
        var pdc = block.getChunk().getPersistentDataContainer();
        if (data.length == 0) pdc.remove(key);
        else pdc.set(key, PersistentDataType.LONG_ARRAY, data);
    }

    private static long pack(Block b) {
        return ((long) b.getY() << 8) | ((b.getX() & 15) << 4) | (b.getZ() & 15);
    }
}
