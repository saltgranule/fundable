package com.saltgranule.smpcore.teleport;

import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * /spawn and /rtp, both in the main overworld. /rtp loads or generates each candidate chunk with getChunkAtAsync,
 * so the main thread never waits on disk or world generation; it only reads the already-loaded heightmap.
 */
public final class WorldTeleports implements CommandExecutor {

    private static final Set<Material> HARMFUL = Set.of(Material.MAGMA_BLOCK, Material.CACTUS, Material.CAMPFIRE,
            Material.SOUL_CAMPFIRE, Material.POINTED_DRIPSTONE);

    private final JavaPlugin plugin;
    private final Teleporter teleporter;
    private final Predicate<Block> claimed;
    private final int minRadius, maxRadius, attempts;
    private final long cooldownMs;
    private final Map<UUID, Long> lastRtp = new HashMap<>();
    private final Set<UUID> searching = new HashSet<>();

    public WorldTeleports(JavaPlugin plugin, Predicate<Block> claimed, Teleporter teleporter) {
        this.teleporter = teleporter;
        this.plugin = plugin;
        this.claimed = claimed;
        var cfg = plugin.getConfig();
        this.minRadius = cfg.getInt("rtp.min-radius", 500);
        this.maxRadius = Math.max(minRadius + 1, cfg.getInt("rtp.max-radius", 5000));
        this.attempts = cfg.getInt("rtp.attempts", 10);
        this.cooldownMs = cfg.getLong("rtp.cooldown-seconds", 300) * 1000;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendRichMessage("<color:#ff6e6e>Only players can teleport.");
            return true;
        }
        World world = Bukkit.getWorlds().getFirst();
        if (command.getName().equals("spawn")) {
            teleporter.teleport(player, () -> world.getSpawnLocation().toCenterLocation().subtract(0, 0.5, 0),
                    () -> player.sendRichMessage("<color:#6fdc8c>Teleported to spawn."));
            return true;
        }
        UUID id = player.getUniqueId();
        if (searching.contains(id)) {
            player.sendRichMessage("<color:#ff6e6e>Already looking for a spot.");
            return true;
        }
        long wait = lastRtp.getOrDefault(id, 0L) + cooldownMs - System.currentTimeMillis();
        if (wait > 0) {
            player.sendRichMessage("<color:#ff6e6e>You can use /rtp again in <white>" + (wait / 1000 + 1) + "s</white>.");
            return true;
        }
        searching.add(id);
        player.sendRichMessage("<color:#ececec>Finding a safe spot...");
        search(player, world, attempts);
        return true;
    }

    private void search(Player player, World world, int left) {
        UUID id = player.getUniqueId();
        if (!player.isOnline()) {
            searching.remove(id);
            return;
        }
        if (left == 0) {
            searching.remove(id);
            player.sendRichMessage("<color:#ff6e6e>Couldn't find a safe spot. Try again.");
            return;
        }
        var rnd = ThreadLocalRandom.current();
        double angle = rnd.nextDouble(Math.PI * 2);
        // sqrt spreads spots evenly by area instead of bunching them near the inner radius
        double dist = Math.sqrt(rnd.nextDouble((double) maxRadius * maxRadius - (double) minRadius * minRadius) + (double) minRadius * minRadius);
        Location center = world.getSpawnLocation();
        int x = center.getBlockX() + (int) (Math.cos(angle) * dist);
        int z = center.getBlockZ() + (int) (Math.sin(angle) * dist);
        if (!world.getWorldBorder().isInside(new Location(world, x, 0, z))) {
            search(player, world, left - 1);
            return;
        }
        // Paper completes this future on the main thread once the chunk is ready.
        world.getChunkAtAsync(x >> 4, z >> 4).whenComplete((chunk, error) -> {
            if (error != null) {
                plugin.getLogger().log(Level.WARNING, "rtp chunk load failed", error);
                searching.remove(id);
                return;
            }
            Block ground = world.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            if (!safe(ground) || claimed.test(ground)) {
                search(player, world, left - 1);
                return;
            }
            searching.remove(id);
            if (!player.isOnline()) return;
            teleporter.teleport(player, () -> ground.getLocation().add(0.5, 1, 0.5), () -> {
                lastRtp.put(id, System.currentTimeMillis());
                player.sendRichMessage("<color:#6fdc8c>Teleported to <white>" + x + ", " + z + "</white>.");
            });
        });
    }

    /** Solid, harmless ground (not water, lava or leaves) with two free blocks above it. */
    private static boolean safe(Block ground) {
        return ground.getType().isSolid() && !HARMFUL.contains(ground.getType())
                && ground.getRelative(0, 1, 0).isPassable() && !ground.getRelative(0, 1, 0).isLiquid()
                && ground.getRelative(0, 2, 0).isPassable();
    }
}
