package com.saltgranule.smpcore.skills;

import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.UUID;

/**
 * Readying tools and starting abilities, shared by every skill with one. An axe readies both Tree Feller and
 * Skull Splitter: what you do next (chop a log or hit a mob) decides which starts.
 */
public final class AbilityListener implements Listener {

    private final JavaPlugin plugin;
    private final SkillService skills;

    public AbilityListener(JavaPlugin plugin, SkillService skills) {
        this.plugin = plugin;
        this.skills = skills;
    }

    /** The tool an item counts as for abilities, or null. Spears and tridents are left out: right-click is their attack. */
    public static String tool(Material item) {
        String name = item.name();
        if (name.endsWith("_PICKAXE")) return "pickaxe";
        if (name.endsWith("_AXE")) return "axe";
        if (name.endsWith("_SHOVEL")) return "shovel";
        if (name.endsWith("_HOE")) return "hoe";
        if (name.endsWith("_SWORD")) return "sword";
        if (item.isAir()) return "fist";
        return null;
    }

    private static List<Skill> skillsFor(String tool) {
        return switch (tool) {
            case "pickaxe" -> List.of(Skill.MINING);
            case "axe" -> List.of(Skill.WOODCUTTING, Skill.AXES);
            case "shovel" -> List.of(Skill.EXCAVATION);
            case "hoe" -> List.of(Skill.HERBALISM);
            case "sword" -> List.of(Skill.SWORDS);
            default -> List.of(Skill.UNARMED);
        };
    }

    private boolean unlocked(Player player, Skill skill) {
        return skills.level(player, skill) >= skills.config().getInt("abilities.unlock-level");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onReady(PlayerInteractEvent event) {
        boolean air = event.getAction() == Action.RIGHT_CLICK_AIR;
        boolean plainBlock = event.getAction() == Action.RIGHT_CLICK_BLOCK && !event.getClickedBlock().getType().isInteractable();
        Player player = event.getPlayer();
        if (event.useItemInHand() == org.bukkit.event.Event.Result.DENY) return; // the click was used for something else (a repair station)
        if (event.getHand() != org.bukkit.inventory.EquipmentSlot.HAND || !(air || plainBlock) || player.isSneaking() || !skills.abilitiesOn(player)) return;
        String tool = tool(player.getInventory().getItemInMainHand().getType());
        if (tool == null) return;
        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        List<Skill> usable = skillsFor(tool).stream().filter(s -> unlocked(player, s)).toList();
        if (usable.isEmpty() || usable.stream().anyMatch(s -> skills.abilities().active(id, s.key(), now))) return;
        Skill fresh = usable.stream().filter(s -> skills.abilities().cooldownLeft(id, s.key(), now) == 0).findFirst().orElse(null);
        if (fresh == null) {
            Skill soonest = usable.stream().min((a, b) -> Long.compare(skills.abilities().cooldownLeft(id, a.key(), now), skills.abilities().cooldownLeft(id, b.key(), now))).get();
            player.sendActionBar(SkillService.text("<color:#ff6e6e>Too tired for " + soonest.ability + " again <color:#b5b5b5>("
                    + seconds(skills.abilities().cooldownLeft(id, soonest.key(), now)) + ")"));
            return;
        }
        if (skills.abilities().ready(id, tool, fresh.key(), now) == Abilities.Ready.READIED) {
            player.sendActionBar(SkillService.text("<color:#ffcf9e>You ready your " + tool + "."));
        }
    }

    /**
     * Starts {@code skill}'s ability if the player readied the tool in their hand; returns its length in ms, or 0.
     * Tells the player it started, when it wore off, and when it's ready again (if they're still online).
     */
    public long start(Player player, Skill skill) {
        String tool = tool(player.getInventory().getItemInMainHand().getType());
        if (tool == null || !skillsFor(tool).contains(skill) || !unlocked(player, skill)) return 0;
        UUID id = player.getUniqueId();
        long length = skills.abilities().activate(id, tool, skill.key(), skills.level(player, skill), System.currentTimeMillis());
        if (length == 0) return 0;
        player.sendActionBar(SkillService.text("<color:#ffa95e><bold>" + skill.ability + "</bold> <color:#ececec>activated for <white>" + seconds(length)));
        player.playSound(player.getLocation(), Sound.BLOCK_BEACON_POWER_SELECT, 0.6f, 1.5f);
        long cooldown = skills.abilities().cooldownLeft(id, skill.key(), System.currentTimeMillis());
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            Player p = plugin.getServer().getPlayer(id);
            if (p != null) p.sendActionBar(SkillService.text("<color:#b5b5b5>" + skill.ability + " wore off."));
        }, length / 50);
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            Player p = plugin.getServer().getPlayer(id);
            if (p != null) p.sendRichMessage("<color:#ffcf9e>Your <bold>" + skill.ability + "</bold> is ready again.");
        }, cooldown / 50);
        return length;
    }

    public boolean active(Player player, Skill skill) {
        return skills.abilities().active(player.getUniqueId(), skill.key(), System.currentTimeMillis());
    }

    static String seconds(long ms) {
        return (ms + 999) / 1000 + "s";
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        skills.abilities().forgetReady(event.getPlayer().getUniqueId());
    }
}
