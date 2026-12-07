package com.saltgranule.smpcore.tags;

import net.kyori.adventure.text.Component;
import org.bukkit.GameMode;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Shows a tagged player's styled name above their head. Vanilla name tags can't show gradients, so the
 * vanilla one is hidden (scoreboard team) and a text display follows the player every tick instead.
 * It's not a passenger, because players with passengers can't be teleported by other plugins.
 */
public final class Nameplates implements Listener {

    private static final String TEAM = "smpcore_tags";

    private final Plugin plugin;
    private final TagService tags;
    private final Map<UUID, TextDisplay> plates = new HashMap<>();
    private final Map<UUID, Component> shown = new HashMap<>();

    public Nameplates(Plugin plugin, TagService tags) {
        this.plugin = plugin;
        this.tags = tags;
    }

    public void start() {
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::follow, 1, 1);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::syncTeams, 1, 20);
    }

    private boolean wanted(Player p) {
        return tags.tagged(p) && !p.isDead() && p.getGameMode() != GameMode.SPECTATOR && !p.hasPotionEffect(PotionEffectType.INVISIBILITY);
    }

    private void follow() {
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            TextDisplay plate = plates.get(p.getUniqueId());
            if (!wanted(p)) {
                remove(p.getUniqueId());
                continue;
            }
            var at = p.getLocation().add(0, p.getHeight() + 0.35, 0);
            if (plate == null || !plate.isValid() || plate.getWorld() != p.getWorld()) {
                remove(p.getUniqueId());
                plate = p.getWorld().spawn(at, TextDisplay.class, d -> {
                    d.setPersistent(false); // never saved with the chunk, so a crash can't leave one behind
                    d.setBillboard(Display.Billboard.CENTER);
                    d.setTeleportDuration(2); // smooths movement between ticks
                });
                p.hideEntity(plugin, plate); // you don't see your own name tag
                plates.put(p.getUniqueId(), plate);
            } else {
                plate.teleport(at);
            }
            Component name = tags.name(p);
            if (!name.equals(shown.get(p.getUniqueId()))) {
                plate.text(name);
                shown.put(p.getUniqueId(), name);
            }
            plate.setSeeThrough(!p.isSneaking()); // like vanilla: sneaking hides your name behind walls
        }
    }

    /** Hides the vanilla name tag of tagged players on every scoreboard in use (each player has their own sidebar board). */
    private void syncTeams() {
        Set<String> tagged = new HashSet<>();
        Set<Scoreboard> boards = new HashSet<>();
        boards.add(plugin.getServer().getScoreboardManager().getMainScoreboard());
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            boards.add(p.getScoreboard());
            if (plates.containsKey(p.getUniqueId())) tagged.add(p.getName());
        }
        for (Scoreboard board : boards) {
            Team team = board.getTeam(TEAM);
            if (team == null) {
                team = board.registerNewTeam(TEAM);
                team.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.NEVER);
            }
            for (String entry : Set.copyOf(team.getEntries())) if (!tagged.contains(entry)) team.removeEntry(entry);
            for (String name : tagged) if (!team.hasEntry(name)) team.addEntry(name);
        }
    }

    private void remove(UUID player) {
        TextDisplay plate = plates.remove(player);
        if (plate != null) plate.remove();
        shown.remove(player);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        remove(event.getPlayer().getUniqueId());
    }

    /** Shutdown: remove every plate and the team from the saved main scoreboard. */
    public void clear() {
        Set.copyOf(plates.keySet()).forEach(this::remove);
        Team team = plugin.getServer().getScoreboardManager().getMainScoreboard().getTeam(TEAM);
        if (team != null) team.unregister();
    }
}
