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
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Action bar when crossing into or out of a claim, and the /claim show particle outlines (toggled on and off). */
public final class ClaimBorders implements Listener {

    private static final int RADIUS = 4; // chunks around the player outlined by /claim show

    private final Plugin plugin;
    private final ClaimStore store;
    private final Map<UUID, BukkitTask> showing = new HashMap<>();

    public ClaimBorders(Plugin plugin, ClaimStore store) {
        this.plugin = plugin;
        this.store = store;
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

    /** Turns nearby claim outlines on or off for this player; they follow the player until turned off. */
    public void show(Player player) {
        BukkitTask task = showing.remove(player.getUniqueId());
        if (task != null) {
            task.cancel();
            player.sendRichMessage("<color:#ececec>Claim borders <color:#ff6e6e>off</color>.");
            return;
        }
        showing.put(player.getUniqueId(), Bukkit.getScheduler().runTaskTimer(plugin, () -> draw(player), 0, 20));
        player.sendRichMessage("<color:#ececec>Claim borders <color:#6fdc8c>on</color>. <color:#b5b5b5>Green: yours, orange: you're a member, red: someone else's. /claim show again to hide.");
    }

    public boolean showing(Player player) {
        return showing.containsKey(player.getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        BukkitTask task = showing.remove(event.getPlayer().getUniqueId());
        if (task != null) task.cancel();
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
                var dust = new Particle.DustOptions(switch (store.role(claim, player.getUniqueId())) {
                    case OWNER -> Color.fromRGB(0x6fdc8c);
                    case MEMBER -> Color.fromRGB(0xffa95e);
                    case VISITOR -> Color.fromRGB(0xff6e6e);
                }, 1.5f);
                int x0 = p.x() * 16, z0 = p.z() * 16;
                // Only edges where this claim ends, so a big claim shows its outline, not a grid.
                if (store.at(new Pos(p.world(), p.x(), p.z() - 1)) != claim) line(player, dust, x0, z0, 1, 0, y);
                if (store.at(new Pos(p.world(), p.x(), p.z() + 1)) != claim) line(player, dust, x0, z0 + 16, 1, 0, y);
                if (store.at(new Pos(p.world(), p.x() - 1, p.z())) != claim) line(player, dust, x0, z0, 0, 1, y);
                if (store.at(new Pos(p.world(), p.x() + 1, p.z())) != claim) line(player, dust, x0 + 16, z0, 0, 1, y);
            }
        }
    }

    private static void line(Player player, Particle.DustOptions dust, double x, double z, int stepX, int stepZ, double y) {
        for (int i = 0; i <= 16; i++) {
            player.spawnParticle(Particle.DUST, x + i * stepX, y, z + i * stepZ, 1, dust);
        }
    }
}
