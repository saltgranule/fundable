package com.saltgranule.smpcore.coinflip;

import com.saltgranule.smpcore.coinflip.CoinflipTable.CoinflipException;
import com.saltgranule.smpcore.coinflip.CoinflipTable.Flip;
import com.saltgranule.smpcore.coinflip.CoinflipTable.Result;
import com.saltgranule.smpcore.economy.EconomyService;
import com.saltgranule.smpcore.economy.Money;
import com.saltgranule.smpcore.gui.Icons;
import com.saltgranule.smpcore.gui.Menu;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.Plugin;

import java.util.List;
import java.util.UUID;

/** /coinflip [amount|cancel]: GUI of open flips, joining plays a short animation. */
public final class CoinflipCommands implements TabExecutor {

    private static final int FRAMES = 12;
    private final Plugin plugin;
    private final CoinflipTable table;
    private final EconomyService economy;

    public CoinflipCommands(Plugin plugin, CoinflipTable table, EconomyService economy) {
        this.plugin = plugin;
        this.table = table;
        this.economy = economy;
    }

    /** Refunds flips nobody joined in time, checked every minute. */
    public void start() {
        plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            for (Flip f : table.expire(System.currentTimeMillis())) {
                Player p = Bukkit.getPlayer(f.creator());
                if (p != null) p.sendRichMessage("<color:#ffe6a0>Nobody took your <amount> coinflip, so it was refunded.",
                        Placeholder.unparsed("amount", Money.format(f.amount())));
            }
        }, 1200, 1200);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendRichMessage("<color:#ff9eb1>Only players can coinflip.");
            return true;
        }
        if (args.length == 0) {
            openList(player);
        } else if (args[0].equalsIgnoreCase("cancel")) {
            List<Flip> mine = table.open().stream().filter(f -> f.creator().equals(player.getUniqueId())).toList();
            mine.forEach(f -> table.cancel(player.getUniqueId(), f.id()));
            player.sendRichMessage(mine.isEmpty() ? "<color:#ff9eb1>You have no open coinflips." : "<color:#cbc3e3>Cancelled and refunded " + mine.size() + " coinflip(s).");
        } else {
            create(player, args[0]);
        }
        return true;
    }

    private void create(Player player, String input) {
        long amount;
        try {
            amount = Money.parse(input);
        } catch (IllegalArgumentException e) {
            player.sendRichMessage("<color:#ff9eb1>Usage: /coinflip <amount> | /coinflip | /coinflip cancel");
            return;
        }
        try {
            table.create(player.getUniqueId(), player.getName(), amount, System.currentTimeMillis());
        } catch (CoinflipException e) {
            player.sendRichMessage("<color:#ff9eb1><reason>", Placeholder.unparsed("reason", e.getMessage()));
            return;
        }
        Bukkit.getServer().sendRichMessage("<color:#ffc8a2><bold>Coinflip</bold></color> <color:#ffe6a0><name></color> <color:#cbc3e3>bet <color:#ffc8a2><amount></color>. <white><click:run_command:'/coinflip'><hover:show_text:'Open coinflips'>[Take them on]</hover></click>",
                Placeholder.unparsed("name", player.getName()), Placeholder.unparsed("amount", Money.format(amount)));
    }

    private void openList(Player player) {
        Menu menu = new Menu(6, "<color:#9a92b5>Coinflips");
        List<Flip> flips = table.open();
        for (int i = 0; i < 45 && i < flips.size(); i++) {
            Flip f = flips.get(i);
            boolean own = f.creator().equals(player.getUniqueId());
            ItemStack icon = head(f.creator(), "<color:#ffe6a0>" + f.creatorName(),
                    "<color:#cbc3e3>Bet: <color:#ffc8a2>" + Money.format(f.amount()),
                    "",
                    own ? "<color:#ff9eb1>Click to cancel (refund)" : "<color:#a6e8bc>Click to match and flip");
            menu.button(i, icon, own ? p -> {
                run(p, () -> table.cancel(p.getUniqueId(), f.id()));
                openList(p);
            } : p -> join(p, f));
        }
        for (int slot = 45; slot < 54; slot++) menu.button(slot, Icons.filler(), null);
        var s = table.stats(player.getUniqueId());
        menu.button(49, Icons.named(Material.GOLD_INGOT, "<color:#ffc8a2>Balance: " + Money.format(economy.balance(player.getUniqueId())),
                "<color:#cbc3e3>Wins: <color:#a6e8bc>" + s.wins() + " <color:#cbc3e3>Losses: <color:#ff9eb1>" + s.losses(),
                "<color:#cbc3e3>Wagered: <white>" + Money.format(s.wagered()),
                "<color:#cbc3e3>Net: " + (s.net() >= 0 ? "<color:#a6e8bc>" : "<color:#ff9eb1>") + Money.format(s.net()),
                "",
                "<color:#cbc3e3>Start one: <white>/coinflip <amount>"), null);
        menu.button(53, Icons.named(Material.SUNFLOWER, "<color:#ffe6a0>Refresh"), this::openList);
        menu.open(player);
    }

    private void join(Player player, Flip flip) {
        Result result = run(player, () -> table.join(player.getUniqueId(), player.getName(), flip.id()));
        if (result != null) animate(player, result);
    }

    /** Purely cosmetic: the winner was already picked and paid in join(). */
    private void animate(Player viewer, Result r) {
        Menu menu = new Menu(3, "<color:#9a92b5>Flipping " + Money.format(r.flip().amount() * 2) + "...");
        for (int slot = 0; slot < 27; slot++) menu.button(slot, Icons.filler(), null);
        menu.open(viewer);
        int[] frame = {0};
        plugin.getServer().getScheduler().runTaskTimer(plugin, task -> {
            if (frame[0] < FRAMES) {
                boolean creatorSide = frame[0] % 2 == 0;
                menu.button(13, creatorSide ? head(r.flip().creator(), "<color:#ffe6a0>" + r.flip().creatorName()) : head(r.joiner(), "<color:#ffe6a0>" + r.joinerName()), null);
                viewer.playSound(viewer.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1 + frame[0] * 0.05f);
                frame[0]++;
                return;
            }
            task.cancel();
            String winnerName = r.creatorWon() ? r.flip().creatorName() : r.joinerName();
            String loserName = r.creatorWon() ? r.joinerName() : r.flip().creatorName();
            menu.button(13, head(r.winner(), "<color:#a6e8bc><bold>" + winnerName + " wins!", "<color:#ffc8a2>+" + Money.format(r.payout())), null);
            viewer.playSound(viewer.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1, 1);
            var resolvers = new net.kyori.adventure.text.minimessage.tag.resolver.TagResolver[]{
                    Placeholder.unparsed("winner", winnerName), Placeholder.unparsed("loser", loserName),
                    Placeholder.unparsed("amount", Money.format(r.payout()))};
            for (UUID id : List.of(r.flip().creator(), r.joiner())) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) p.sendRichMessage("<color:#ffc8a2><bold>Coinflip</bold></color> <color:#ffe6a0><winner></color> <color:#cbc3e3>beat <color:#ffe6a0><loser></color> <color:#cbc3e3>and won <color:#ffc8a2><amount></color>!", resolvers);
            }
        }, 0, 4);
    }

    private static <T> T run(Player player, java.util.function.Supplier<T> action) {
        try {
            return action.get();
        } catch (CoinflipException e) {
            player.sendRichMessage("<color:#ff9eb1><reason>", Placeholder.unparsed("reason", e.getMessage()));
            return null;
        }
    }

    private static ItemStack head(UUID owner, String name, String... lore) {
        ItemStack head = Icons.named(Material.PLAYER_HEAD, name, lore);
        head.editMeta(SkullMeta.class, meta -> meta.setOwningPlayer(Bukkit.getOfflinePlayer(owner)));
        return head;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        return args.length == 1 ? List.of("cancel", "100", "1000") : List.of();
    }
}
