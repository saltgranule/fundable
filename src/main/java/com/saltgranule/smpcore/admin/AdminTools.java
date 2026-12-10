package com.saltgranule.smpcore.admin;

import com.saltgranule.smpcore.auction.AuctionHouse;
import com.saltgranule.smpcore.chestshops.ChestShops;
import com.saltgranule.smpcore.core.Inventories;
import com.saltgranule.smpcore.orders.OrderStore;
import com.saltgranule.smpcore.quests.QuestStore;
import com.saltgranule.smpcore.skills.Skill;
import com.saltgranule.smpcore.skills.SkillService;
import com.saltgranule.smpcore.spawners.SpawnerItems;
import com.saltgranule.smpcore.tags.TagService;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.logging.Logger;

/** The /admin areas for moderating and fixing mistakes: tags, the auction house, orders, chest shops, skills, spawners and quests. */
public final class AdminTools {

    private static final List<String> MOBS = Arrays.stream(EntityType.values())
            .filter(t -> t.isSpawnable() && t.isAlive()).map(t -> t.name().toLowerCase(Locale.ROOT)).sorted().toList();

    private AdminTools() { }

    public static void register(AdminCommand admin, Logger log, TagService tags, AuctionHouse auctions, OrderStore orders,
                                ChestShops chestShops, SkillService skills, SpawnerItems spawners, QuestStore quests) {
        admin.add("tag", "tag remove <player>", (s, a) -> {
            if (!is(a, 1, "remove")) {
                AdminCommand.usage(s, "tag remove <player>");
                return;
            }
            UUID id = admin.player(s, a, 2);
            if (id == null) return;
            if (!tags.strip(id)) s.sendRichMessage("<color:#ff6e6e>" + a[2] + " isn't wearing a tag.");
            else done(s, log, "Removed " + a[2] + "'s tag. Copies of it as items still exist.");
        }, a -> a.length == 2 ? List.of("remove") : a.length == 3 ? null : List.of());

        admin.add("ah", "ah cancel <player>", (s, a) -> {
            if (!is(a, 1, "cancel")) {
                AdminCommand.usage(s, "ah cancel <player>");
                return;
            }
            UUID id = admin.player(s, a, 2);
            if (id == null) return;
            int count = 0;
            for (var l : auctions.ofSeller(id)) {
                if (l.status() != AuctionHouse.Status.ACTIVE) continue;
                auctions.cancel(id, l.id());
                count++;
            }
            done(s, log, "Took down " + count + " of " + a[2] + "'s listings. The items wait in their /ah claims.");
        }, a -> a.length == 2 ? List.of("cancel") : a.length == 3 ? null : List.of());

        admin.add("order", "order cancel <player>", (s, a) -> {
            if (!is(a, 1, "cancel")) {
                AdminCommand.usage(s, "order cancel <player>");
                return;
            }
            UUID id = admin.player(s, a, 2);
            if (id == null) return;
            int count = 0;
            for (var o : orders.mine(id)) if (orders.cancel(o.id, id) == OrderStore.Result.OK) count++;
            done(s, log, "Cancelled " + count + " of " + a[2] + "'s buy orders. Unspent money is refunded; delivered items stay collectable.");
        }, a -> a.length == 2 ? List.of("cancel") : a.length == 3 ? null : List.of());

        if (chestShops != null) admin.add("chestshop", "chestshop remove <player>", (s, a) -> {
            if (!is(a, 1, "remove")) {
                AdminCommand.usage(s, "chestshop remove <player>");
                return;
            }
            UUID id = admin.player(s, a, 2);
            if (id != null) done(s, log, "Closed " + chestShops.closeAll(id) + " of " + a[2] + "'s chest shops. The chests keep their items.");
        }, a -> a.length == 2 ? List.of("remove") : a.length == 3 ? null : List.of());

        String skillUsage = "skill set <player> <skill> <level> | skill reset <player>";
        admin.add("skill", skillUsage, (s, a) -> {
            UUID id = is(a, 1, "set") || is(a, 1, "reset") ? admin.player(s, a, 2) : null;
            if (id == null) {
                if (!is(a, 1, "set") && !is(a, 1, "reset")) AdminCommand.usage(s, skillUsage);
                return;
            }
            if (is(a, 1, "reset")) {
                for (Skill skill : Skill.values()) skills.setLevel(id, skill, 0);
                done(s, log, "Reset all of " + a[2] + "'s skills to level 0.");
                return;
            }
            Skill skill = a.length > 3 ? Arrays.stream(Skill.values()).filter(k -> k.key().equalsIgnoreCase(a[3])).findFirst().orElse(null) : null;
            int level = a.length > 4 ? number(a[4]) : -1;
            if (skill == null || level < 0 || level > 1000) {
                AdminCommand.usage(s, "skill set <player> <skill> <level 0-1000>");
                return;
            }
            skills.setLevel(id, skill, level);
            done(s, log, "Set " + a[2] + "'s " + skill.displayName + " to level " + level + ".");
        }, a -> switch (a.length) {
            case 2 -> List.of("set", "reset");
            case 3 -> null;
            case 4 -> is(a, 1, "set") ? Arrays.stream(Skill.values()).map(Skill::key).toList() : List.of();
            default -> List.of();
        });

        admin.add("spawner", "spawner give <player> <mob> [amount]", (s, a) -> {
            Player target = a.length > 2 ? Bukkit.getPlayerExact(a[2]) : null;
            EntityType type = a.length > 3 && MOBS.contains(a[3].toLowerCase(Locale.ROOT)) ? EntityType.valueOf(a[3].toUpperCase(Locale.ROOT)) : null;
            int amount = a.length > 4 ? number(a[4]) : 1;
            if (!is(a, 1, "give") || target == null || type == null || amount < 1 || amount > 64) {
                AdminCommand.usage(s, "spawner give <online player> <mob> [amount 1-64]");
                return;
            }
            Inventories.give(target, spawners.create(type), amount);
            done(s, log, "Gave " + target.getName() + " " + amount + "x " + a[3].toLowerCase(Locale.ROOT) + " spawner.");
        }, a -> switch (a.length) {
            case 2 -> List.of("give");
            case 3 -> null;
            case 4 -> MOBS;
            default -> List.of();
        });

        admin.add("quest", "quest reset <player>", (s, a) -> {
            if (!is(a, 1, "reset")) {
                AdminCommand.usage(s, "quest reset <player>");
                return;
            }
            UUID id = admin.player(s, a, 2);
            if (id == null) return;
            quests.reset(id);
            done(s, log, "Reset " + a[2] + "'s quests for this period: they can do every quest again.");
        }, a -> a.length == 2 ? List.of("reset") : a.length == 3 ? null : List.of());
    }

    private static boolean is(String[] args, int index, String word) {
        return args.length > index && args[index].equalsIgnoreCase(word);
    }

    private static int number(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Tells the admin and writes it to the console log, so every admin action leaves a trace. */
    private static void done(CommandSender sender, Logger log, String what) {
        log.info(sender.getName() + ": " + what);
        sender.sendRichMessage("<color:#6fdc8c><what>", net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed("what", what));
    }
}
