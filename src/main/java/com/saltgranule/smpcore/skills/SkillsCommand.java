package com.saltgranule.smpcore.skills;

import com.saltgranule.smpcore.gui.Icons;
import com.saltgranule.smpcore.gui.Menu;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

/** /skills: every skill with level, progress bar and current bonuses. */
public final class SkillsCommand implements TabExecutor {

    private static final int[] SLOTS = {11, 12, 13, 14, 15, 20, 21, 22, 23, 24};
    private final SkillService skills;

    public SkillsCommand(SkillService skills) {
        this.skills = skills;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendRichMessage("<color:#ff6e6e>Only players have skills.");
            return true;
        }
        Menu menu = new Menu(4, "<color:#b5b5b5>Your skills");
        Skill[] all = Skill.values();
        for (int i = 0; i < all.length; i++) {
            Skill s = all[i];
            int level = skills.level(player, s);
            SkillCurve curve = skills.curve();
            long into = skills.xp(player, s) - curve.start(level);
            long span = Math.max(1, curve.next(level) - curve.start(level));
            boolean maxed = level >= curve.maxLevel();
            menu.button(SLOTS[i], Icons.named(s.icon, "<color:#ffa95e><bold>" + s.displayName + " <color:#ffcf9e>" + level + "<color:#ececec>/" + curve.maxLevel(),
                    bar(maxed ? 1 : (double) into / span) + (maxed ? " <color:#ffa95e>MAX" : String.format(Locale.US, " <color:#ececec>%,d/%,d XP", into, span)),
                    "",
                    "<color:#ececec>Train: <white>" + s.howToTrain,
                    "<color:#ececec>Bonus now: <color:#ffa95e>" + bonus(player, s)), null);
        }
        menu.open(player);
        return true;
    }

    private String bonus(Player p, Skill s) {
        return switch (s) {
            case ACROBATICS -> pct(skills.scaled(p, s, "max-reduction")) + " less fall damage, " + pct(skills.scaled(p, s, "max-roll-chance")) + " roll chance";
            case BRAWLER -> String.format(Locale.US, "+%.1f fist damage", skills.scaled(p, s, "max-bonus-damage"));
            case MINING -> pct(skills.scaled(p, s, "max-extra-drop-chance")) + " chance per roll of extra ore";
            case WOODCUTTING -> pct(skills.scaled(p, s, "max-double-chance")) + " double logs"
                    + (skills.level(p, s) >= skills.setting(s, "tree-feller-level") ? ", " + pct(skills.scaled(p, s, "max-tree-feller-chance")) + " tree feller" : "");
            case FARMING -> pct(skills.scaled(p, s, "max-double-chance")) + " double crops"
                    + (skills.level(p, s) >= skills.setting(s, "replant-level") ? ", auto-replant" : "");
            case COMBAT -> "+" + pct(skills.scaled(p, s, "max-bonus-damage")) + " weapon damage";
            case ARCHERY -> "+" + pct(skills.scaled(p, s, "max-bonus-damage")) + " arrow damage, " + pct(skills.scaled(p, s, "max-save-arrow-chance")) + " arrows saved";
            case FISHING -> pct(skills.scaled(p, s, "max-faster-bite")) + " faster bites, " + pct(skills.scaled(p, s, "max-double-chance")) + " double catches";
            case EXCAVATION -> pct(skills.progress(p, s)) + " of max rare-find chance";
            case ENDURANCE -> "+" + skills.level(p, s) / Math.max(1, (int) skills.setting(s, "levels-per-heart")) + " max hearts";
        };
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
        return List.of();
    }
}
