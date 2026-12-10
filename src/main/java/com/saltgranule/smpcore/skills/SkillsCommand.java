package com.saltgranule.smpcore.skills;

import com.saltgranule.smpcore.gui.Icons;
import com.saltgranule.smpcore.gui.Menu;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.ToIntFunction;

/** /skills [player]: every skill with level and progress, a page per skill with its sub-skills; /skills top [skill]. */
public final class SkillsCommand implements TabExecutor {

    private static final int[] SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 23, 24, 25};
    private static final int TOP = 10;
    private final SkillService skills;

    /** One bonus of a skill: unlocked from {@code level}; {@code value} is what it gives the player now. */
    private record Sub(String name, int level, String what, String value) { }

    public SkillsCommand(SkillService skills) {
        this.skills = skills;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length >= 1 && args[0].equalsIgnoreCase("top")) {
            top(sender, args.length >= 2 ? args[1] : null);
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendRichMessage("<color:#ff6e6e>Only players can open the skills menu. Use /skills top [skill].");
            return true;
        }
        if (args.length == 0) {
            openMain(player, player.getUniqueId(), player.getName());
            return true;
        }
        if (args[0].equalsIgnoreCase("abilities")) {
            player.sendRichMessage(skills.toggleAbilities(player)
                    ? "<color:#6fdc8c>Abilities on:</color> <color:#ececec>right-click with a tool to ready it."
                    : "<color:#ff6e6e>Abilities off:</color> <color:#ececec>right-clicking with tools won't ready them. <color:#b5b5b5>/skills abilities to turn them back on");
            return true;
        }
        var target = Bukkit.getOfflinePlayerIfCached(args[0]);
        if (target == null || !skills.players().contains(target.getUniqueId())) {
            player.sendRichMessage("<color:#ff6e6e>No skills found for <name>.", Placeholder.unparsed("name", args[0]));
            return true;
        }
        openMain(player, target.getUniqueId(), target.getName());
        return true;
    }

    private void openMain(Player viewer, UUID id, String name) {
        boolean own = viewer.getUniqueId().equals(id);
        Menu menu = new Menu(4, "<color:#b5b5b5>" + (own ? "Your skills" : name + "'s skills"));
        menu.button(4, Icons.named(Material.NETHER_STAR, "<color:#ffa95e><bold>Power level <white>" + skills.power(id),
                "<color:#ececec>Every skill's level added up.",
                "<color:#b5b5b5>/skills top for the leaderboard"), null);
        Skill[] all = Skill.values();
        for (int i = 0; i < all.length; i++) {
            Skill s = all[i];
            int level = skills.level(id, s);
            SkillCurve curve = skills.curve();
            long into = skills.xp(id, s) - curve.start(level);
            long span = Math.max(1, curve.next(level) - curve.start(level));
            List<String> lore = new ArrayList<>(List.of(
                    bar((double) into / span) + String.format(Locale.US, " <color:#ececec>%,d/%,d XP", into, span)
                            + (level >= curve.bonusLevel() ? " <color:#ffa95e>(bonuses maxed)" : ""),
                    "",
                    "<color:#ececec>Train: <white>" + s.howToTrain));
            if (s.ability != null) lore.add("<color:#ececec>" + s.ability + ": <white>" + abilityState(id, s));
            lore.add("<color:#ffcf9e>Click to see its bonuses");
            menu.button(SLOTS[i], Icons.named(s.icon, "<color:#ffa95e><bold>" + s.displayName + " <color:#ffffff>" + level,
                    lore.toArray(String[]::new)), p -> openSkill(p, id, name, s));
        }
        menu.open(viewer);
    }

    private void openSkill(Player viewer, UUID id, String name, Skill s) {
        int level = skills.level(id, s);
        Menu menu = new Menu(3, "<color:#b5b5b5>" + s.displayName + (viewer.getUniqueId().equals(id) ? "" : " (" + name + ")"));
        menu.button(4, Icons.named(s.icon, "<color:#ffa95e><bold>" + s.displayName + " <color:#ffffff>" + level,
                "<color:#ececec>Train: <white>" + s.howToTrain,
                "<color:#b5b5b5>Bonuses grow until level " + skills.curve().bonusLevel()), null);
        List<Sub> subs = subs(id, s);
        int start = 13 - subs.size() / 2;
        for (int i = 0; i < subs.size(); i++) {
            Sub sub = subs.get(i);
            boolean open = level >= sub.level();
            menu.button(start + i, Icons.named(open ? Material.LIME_DYE : Material.GRAY_DYE,
                    "<color:#ffa95e><bold>" + sub.name(),
                    "<color:#ececec>" + sub.what(),
                    "",
                    open ? "<color:#ececec>Now: <white>" + sub.value()
                            : "<color:#ff6e6e>Unlocks at level " + sub.level()), null);
        }
        menu.button(18, Icons.named(Material.ARROW, "<color:#ffcf9e>Back to skills"), p -> openMain(p, id, name));
        menu.open(viewer);
    }

    /** Every bonus a skill gives, read from the same settings the listeners use. */
    private List<Sub> subs(UUID p, Skill s) {
        return switch (s) {
            case MINING -> List.of(
                    ability(p, s, "a pickaxe", "mine: faster mining and more ore drops (x" + (int) skills.setting(s, "super-breaker-drops")
                            + " at level " + skills.curve().bonusLevel() + "); now " + times(p, s, "super-breaker-drops")),
                    new Sub("Double Drops", 0, "Extra drops from ores (not with Silk Touch)",
                            String.format(Locale.US, "+%.2f ore per ore", skills.scaled(p, s, "max-extra-drops"))),
                    new Sub("Blast Mining", (int) skills.setting(s, "blast-mining-level"), "TNT you light: ores drop double, stone vanishes, and it hurts you "
                            + pct(skills.setting(s, "blast-mining-damage")) + " less", "on"));
            case WOODCUTTING -> List.of(
                    ability(p, s, "an axe", "chop: whole trees fall, up to " + (int) skills.setting(s, "tree-feller-max-logs") + " logs"),
                    new Sub("Double Drops", 0, "Logs sometimes drop double", pct(skills.scaled(p, s, "max-double-chance")) + " of logs"),
                    new Sub("Leaf Blower", (int) skills.setting(s, "leaf-blower-level"), "Axes break leaves instantly", "on"),
                    new Sub("Knock on Wood", (int) skills.setting(s, "knock-on-wood-level"), "Tree Feller clears the leaves too, so saplings and apples drop", "on"));
            case EXCAVATION -> List.of(
                    ability(p, s, "a shovel", "dig: faster digging and more rare finds (x" + (int) skills.setting(s, "giga-drill-finds")
                            + " at level " + skills.curve().bonusLevel() + "); now " + times(p, s, "giga-drill-finds")),
                    new Sub("Archaeology", 0, "Dig up diamonds, emeralds, nuggets and name tags", pct(skills.progress(p, s)) + " of the max find rate"),
                    new Sub("Double Drops", (int) skills.setting(s, "double-drops-level"), "Dug blocks sometimes drop double",
                            pct(skills.scaled(p, s, "max-double-chance")) + " of blocks"));
            case HERBALISM -> List.of(
                    ability(p, s, "a hoe", "harvest: every crop replants and drops more (x" + (int) skills.setting(s, "green-terra-drops")
                            + " at level " + skills.curve().bonusLevel() + "); now " + times(p, s, "green-terra-drops")),
                    new Sub("Double Drops", 0, "Harvests sometimes drop double", pct(skills.scaled(p, s, "max-double-chance")) + " of harvests"),
                    new Sub("Green Thumb", (int) skills.setting(s, "green-thumb-level"), "Wheat, carrots, potatoes, beetroot and nether wart replant themselves",
                            pct(Math.min(1, skills.level(p, s) / Math.max(1, skills.setting(s, "green-thumb-full-level")))) + " of harvests"),
                    new Sub("Farmer's Diet", (int) skills.setting(s, "farmers-diet-level"), "Food from crops fills more hunger",
                            "+" + Math.round(skills.scaled(p, s, "max-diet-bonus")) + " hunger"),
                    new Sub("Hylian Luck", (int) skills.setting(s, "hylian-luck-level"), "Breaking grass, flowers and bushes sometimes finds something",
                            pct(skills.progress(p, s)) + " of the max find rate"));
            case FISHING -> List.of(
                    new Sub("Master Angler", 0, "Fish bite sooner", pct(skills.scaled(p, s, "max-faster-bite")) + " faster"),
                    new Sub("Double Catch", 0, "Catches sometimes come in doubled", pct(skills.scaled(p, s, "max-double-chance")) + " of catches"),
                    new Sub("Treasure Hunter", 0, "Catches sometimes bring up treasure; better treasure at levels 25, 50 and 75",
                            pct(skills.scaled(p, s, "max-treasure-chance")) + " of catches"),
                    new Sub("Shake", (int) skills.setting(s, "shake-level"), "Reeling in a hooked mob can shake one of its drops loose (not spawner mobs)",
                            pct(skills.scaled(p, s, "max-shake-chance")) + " of hooks"),
                    new Sub("Fisherman's Diet", (int) skills.setting(s, "fishermans-diet-level"), "Fish fill more hunger",
                            "+" + Math.round(skills.scaled(p, s, "max-diet-bonus")) + " hunger"),
                    new Sub("Ice Fishing", (int) skills.setting(s, "ice-fishing-level"), "Right-click ice over water with a rod to open a fishing hole", "on"));
            case SWORDS -> List.of(
                    ability(p, s, "a sword", "hit: hostile mobs (and players, where PvP is on) near your target are hit too and bleed"),
                    new Sub("Limit Break", 0, "More damage with swords, spears and tridents", "+" + pct(skills.scaled(p, s, "max-bonus-damage"))),
                    new Sub("Rupture", 0, "Some hits make the target bleed for " + (int) skills.setting(s, "rupture-ticks") + "s",
                            pct(skills.scaled(p, s, "max-rupture-chance")) + " of hits"),
                    new Sub("Counter Attack", (int) skills.setting(s, "counter-level"), "Holding a sword, some melee hits you take are "
                            + pct(skills.setting(s, "counter-share")) + " returned", pct(skills.scaled(p, s, "max-counter-chance")) + " of hits"),
                    new Sub("Stab", (int) skills.setting(s, "stab-level"), "Every sword hit does extra damage",
                            "+" + (int) skills.setting(s, "stab-damage") + " damage"));
            case AXES -> List.of(
                    ability(p, s, "an axe", "hit: hostile mobs (and players, where PvP is on) near your target are hit too"),
                    new Sub("Limit Break", 0, "More damage with axes and maces", "+" + pct(skills.scaled(p, s, "max-bonus-damage"))),
                    new Sub("Critical Strikes", 0, "Some axe hits do x" + skills.setting(s, "crit-multiplier") + " damage (x"
                            + skills.setting(s, "crit-multiplier-players") + " to players; not maces)", pct(skills.scaled(p, s, "max-crit-chance")) + " of hits"),
                    new Sub("Armor Impact", (int) skills.setting(s, "armor-impact-level"), "Some hits wear the target's armour faster",
                            pct(skills.scaled(p, s, "max-armor-impact-chance")) + " of hits"),
                    new Sub("Greater Impact", (int) skills.setting(s, "greater-impact-level"), "Some hits knock the target back hard and do extra damage",
                            pct(skills.scaled(p, s, "max-greater-impact-chance")) + " of hits"));
            case UNARMED -> List.of(
                    ability(p, s, "an empty hand", "punch: +" + pct(skills.setting(s, "berserk-damage")) + " fist damage, and dirt, sand, gravel, leaves, wool and glass break instantly"),
                    new Sub("Iron Arm", 0, "Your fists hit harder", String.format(Locale.US, "+%.1f damage", skills.scaled(p, s, "max-bonus-damage"))),
                    new Sub("Arrow Deflect", (int) skills.setting(s, "arrow-deflect-level"), "With an empty hand, some arrows bounce off you",
                            pct(skills.scaled(p, s, "max-deflect-chance")) + " of arrows"),
                    new Sub("Disarm", (int) skills.setting(s, "disarm-level"), "Punching a player can knock their held item into their inventory",
                            pct(skills.scaled(p, s, "max-disarm-chance")) + " of punches"),
                    new Sub("Iron Grip", (int) skills.setting(s, "iron-grip-level"), "You resist being disarmed",
                            pct(skills.scaled(p, s, "max-iron-grip-chance")) + " of the time"));
            case ARCHERY -> List.of(
                    new Sub("Skill Shot", 0, "Arrows hit harder, and long shots give more XP", "+" + pct(skills.scaled(p, s, "max-bonus-damage"))),
                    new Sub("Arrow Saver", 0, "Some shots don't use up the arrow", pct(skills.scaled(p, s, "max-save-arrow-chance")) + " of shots"),
                    new Sub("Daze", (int) skills.setting(s, "daze-level"), "Some arrows that hit a player daze them and do extra damage",
                            pct(skills.scaled(p, s, "max-daze-chance")) + " of hits"));
            case ACROBATICS -> List.of(
                    new Sub("Soft Landing", 0, "Less fall damage", pct(skills.scaled(p, s, "max-reduction")) + " less"),
                    new Sub("Roll", 0, "Some falls do no damage at all", pct(skills.scaled(p, s, "max-roll-chance")) + " of falls"),
                    new Sub("Graceful Roll", (int) skills.setting(s, "graceful-roll-level"), "Sneak as you land to roll twice as often",
                            pct(Math.min(1, skills.scaled(p, s, "max-roll-chance") * 2)) + " of falls"),
                    new Sub("Dodge", (int) skills.setting(s, "dodge-level"), "Some melee and arrow hits do half damage",
                            pct(skills.scaled(p, s, "max-dodge-chance")) + " of hits"));
            case REPAIR -> {
                double base = skills.setting(s, "arcane-forging-chance");
                yield List.of(
                        new Sub("Repair Mastery", 0, "Right-click an iron block holding damaged gear: each material restores more",
                                pct(skills.setting(s, "base-share") + skills.scaled(p, s, "max-mastery")) + " of its durability"),
                        new Sub("Super Repair", 0, "Some repairs count double", pct(skills.scaled(p, s, "max-super-repair-chance")) + " of repairs"),
                        new Sub("Arcane Forging", 0, "Enchanted gear keeps its enchantments more often when repaired",
                                pct(base - (base - skills.setting(s, "arcane-forging-min-chance")) * skills.progress(p, s)) + " chance one drops a level"));
            }
            case SALVAGE -> List.of(new Sub("Advanced Salvage", 0,
                    "Right-click a gold block holding plain gear (not enchanted, renamed or kit) to break it into its material",
                    pct(Math.min(1, skills.setting(s, "base-share") + skills.scaled(p, s, "max-advanced"))) + " of the recipe back"));
            case ENDURANCE -> List.of(new Sub("Toughness", 0, "Extra max health",
                    "+" + Math.min(skills.level(p, s), skills.curve().bonusLevel()) / Math.max(1, (int) skills.setting(s, "levels-per-heart")) + " hearts"));
        };
    }

    /** A skill's active ability as a sub-skill: how to use it, how long it lasts and whether it's cooling down. */
    private Sub ability(UUID p, Skill s, String tool, String effect) {
        return new Sub(s.ability, skills.config().getInt("abilities.unlock-level"),
                "Right-click with " + tool + " to ready it, then " + effect, abilityState(p, s));
    }

    private String times(UUID p, Skill s, String setting) {
        return String.format(Locale.US, "x%.1f", skills.abilityTimes(p, s, setting));
    }

    private String abilityState(UUID p, Skill s) {
        if (skills.level(p, s) < skills.config().getInt("abilities.unlock-level")) return "unlocks at level " + skills.config().getInt("abilities.unlock-level");
        long left = skills.abilities().cooldownLeft(p, s.key(), System.currentTimeMillis());
        String length = "lasts " + skills.abilities().length(skills.level(p, s)) / 1000 + "s";
        return left > 0 ? length + ", ready in " + (left / 60_000 > 0 ? left / 60_000 + "m " : "") + (left / 1000 % 60) + "s" : length + ", ready";
    }

    /** Top players by power level, or by one skill's level. Everyone's XP is already in memory. */
    private void top(CommandSender sender, String skillName) {
        Skill skill = skillName == null ? null : Arrays.stream(Skill.values()).filter(s -> s.key().equalsIgnoreCase(skillName)).findFirst().orElse(null);
        if (skillName != null && skill == null) {
            sender.sendRichMessage("<color:#ff6e6e>No skill called <name>.", Placeholder.unparsed("name", skillName));
            return;
        }
        ToIntFunction<UUID> score = skill == null ? skills::power : id -> skills.level(id, skill);
        List<UUID> ranked = new ArrayList<>(skills.players());
        ranked.sort(Comparator.comparingInt(score).reversed());
        sender.sendRichMessage("<color:#ffa95e><bold>Top " + (skill == null ? "power levels" : skill.displayName));
        for (int i = 0; i < Math.min(TOP, ranked.size()); i++) {
            UUID id = ranked.get(i);
            String name = Bukkit.getOfflinePlayer(id).getName();
            sender.sendRichMessage("<color:#ffcf9e>#<rank></color> <white><name></white> <color:#ececec>- <color:#ffa95e><score>",
                    Placeholder.unparsed("rank", String.valueOf(i + 1)),
                    Placeholder.unparsed("name", name == null ? "?" : name),
                    Placeholder.unparsed("score", String.valueOf(score.applyAsInt(id))));
        }
    }

    private static String pct(double fraction) {
        return Math.round(fraction * 100) + "%";
    }

    private static String bar(double fraction) {
        int filled = (int) Math.round(Math.max(0, Math.min(1, fraction)) * 20);
        return "<color:#ffa95e>" + "|".repeat(filled) + "<color:#b5b5b5>" + "|".repeat(20 - filled);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1) {
            List<String> options = new ArrayList<>(List.of("top", "abilities"));
            Bukkit.getOnlinePlayers().forEach(p -> options.add(p.getName()));
            return options;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("top")) return Arrays.stream(Skill.values()).map(Skill::key).toList();
        return List.of();
    }
}
