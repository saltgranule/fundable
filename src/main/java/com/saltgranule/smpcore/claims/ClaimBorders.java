package com.saltgranule.smpcore.claims;

import com.saltgranule.smpcore.claims.ClaimStore.Claim;
import com.saltgranule.smpcore.claims.ClaimStore.Pos;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Action bar when crossing into or out of a claim, particle walls along claim edges near each player
 * (green for your own claims, orange for anyone else's), and /claim show outlines.
 */
public final class ClaimBorders implements Listener {

    private static final int RADIUS = 4; // chunks around the player outlined by /claim show
    private static final Particle.DustOptions YOURS = new Particle.DustOptions(Color.fromRGB(0x6fdc8c), 1.5f);
    private static final Particle.DustOptions OTHERS = new Particle.DustOptions(Color.fromRGB(0xffa95e), 1.5f);

    private final Plugin plugin;
    private final ClaimStore store;
    private final boolean walls;
    private final double distance;
    private final long interval;

    public ClaimBorders(Plugin plugin, ClaimStore store, ConfigurationSection borders) {
        this.plugin = plugin;
        this.store = store;
        this.walls = borders == null || borders.getBoolean("enabled", true);
        this.distance = borders == null ? 8 : borders.getDouble("distance", 8);
        this.interval = borders == null ? 10 : Math.max(1, borders.getLong("interval-ticks", 10));
    }

    /** Starts the edge walls; each player sees only the edges within distance of them. */
    public void start() {
        if (!walls) return;
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player player : Bukkit.getOnlinePlayers()) walls(player);
        }, interval, interval);
    }

    private static Pos pos(Location loc) {
        return new Pos(loc.getWorld().getName(), loc.getBlockX() >> 4, loc.getBlockZ() >> 4);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Location from = event.getFrom(), to = event.getTo();
        // Most move events stay inside one chunk; skip those before any map lookups.
        if (from.getWorld() == to.getWorld() && from.getBlockX() >> 4 == to.getBlockX() >> 4 && from.getBlockZ() >> 4 == to.getBlockZ() >> 4) return;
        Claim before = store.at(pos(from)), after = store.at(pos(to));
        if (before == after) return;
        Player player = event.getPlayer();
        if (after == null) {
            player.sendActionBar(MiniMessage.miniMessage().deserialize("<color:#b5b5b5>Entering the wild"));
        } else if (after.owner.equals(player.getUniqueId())) {
            player.sendActionBar(MiniMessage.miniMessage().deserialize("<color:#ececec>Entering your <white>" + after.name));
        } else {
            player.sendActionBar(after.owner.equals(ClaimStore.SERVER)
                    ? MiniMessage.miniMessage().deserialize("<color:#ececec>Entering <white>" + after.name)
                    : MiniMessage.miniMessage().deserialize("<color:#ececec>Entering <white><owner>'s " + after.name,
                            Placeholder.unparsed("owner", ClaimMenus.ownerName(after))));
        }
    }

    /** {@code <claim>}: the land the player stands in, in the claim's colour if it has one, for the scoreboard and tab list. */
    public TagResolver placeholder(Player player) {
        Claim claim = store.at(pos(player.getLocation()));
        String text = claim == null ? "Wilderness"
                : claim.owner.equals(ClaimStore.SERVER) ? claim.name
                : claim.owner.equals(player.getUniqueId()) ? "Your " + claim.name
                : ClaimMenus.ownerName(claim) + "'s " + claim.name;
        return Placeholder.component("claim", Component.text(text, claim == null || claim.color < 0 ? null : TextColor.color(claim.color)));
    }

    /** Outlines nearby claim edges for 10 seconds, visible only to this player. */
    public void show(Player player) {
        player.sendRichMessage("<color:#ececec>Showing claim borders for 10 seconds.");
        var runs = new int[]{0};
        var task = new BukkitTask[1];
        task[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!player.isOnline() || runs[0]++ >= 10) {
                task[0].cancel();
                return;
            }
            draw(player);
        }, 0, 20);
    }

    private void draw(Player player) {
        Location loc = player.getLocation();
        Pos center = pos(loc);
        double y = loc.getY() + 1;
        for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                Pos p = new Pos(center.world(), center.x() + dx, center.z() + dz);
                Claim claim = store.at(p);
                if (claim == null) continue;
                var dust = claim.owner.equals(player.getUniqueId()) ? YOURS : OTHERS;
                int x0 = p.x() * 16, z0 = p.z() * 16;
                // Only edges where this claim ends, so a big claim shows its outline, not a grid.
                if (store.at(new Pos(p.world(), p.x(), p.z() - 1)) != claim) line(player, dust, x0, z0, 1, 0, y);
                if (store.at(new Pos(p.world(), p.x(), p.z() + 1)) != claim) line(player, dust, x0, z0 + 16, 1, 0, y);
                if (store.at(new Pos(p.world(), p.x() - 1, p.z())) != claim) line(player, dust, x0, z0, 0, 1, y);
                if (store.at(new Pos(p.world(), p.x() + 1, p.z())) != claim) line(player, dust, x0 + 16, z0, 0, 1, y);
            }
        }
    }

    /** A wall 3 blocks high along every claim edge within distance of the player, in the 3x3 chunks around them. */
    private void walls(Player player) {
        Location loc = player.getLocation();
        Pos center = pos(loc);
        double px = loc.getX(), pz = loc.getZ(), max = distance * distance;
        int y = loc.getBlockY();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                Pos p = center.offset(dx, dz);
                Claim claim = store.at(p);
                if (claim == null) continue;
                var dust = claim.owner.equals(player.getUniqueId()) ? YOURS : OTHERS;
                int x0 = p.x() * 16, z0 = p.z() * 16;
                for (int[] edge : new int[][]{{0, -1, x0, z0, 1, 0}, {0, 1, x0, z0 + 16, 1, 0}, {-1, 0, x0, z0, 0, 1}, {1, 0, x0 + 16, z0, 0, 1}}) {
                    if (store.at(p.offset(edge[0], edge[1])) == claim) continue;
                    for (int i = 0; i <= 16; i++) {
                        double x = edge[2] + i * edge[4], z = edge[3] + i * edge[5];
                        if ((x - px) * (x - px) + (z - pz) * (z - pz) > max) continue;
                        for (int h = 0; h < 3; h++) player.spawnParticle(Particle.DUST, x, y + h + 0.5, z, 1, dust);
                    }
                }
            }
        }
    }

    private static void line(Player player, Particle.DustOptions dust, double x, double z, int stepX, int stepZ, double y) {
        for (int i = 0; i <= 16; i++) {
            player.spawnParticle(Particle.DUST, x + i * stepX, y, z + i * stepZ, 1, dust);
        }
    }
}
