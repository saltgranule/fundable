package com.saltgranule.smpcore.scoreboard;

import com.saltgranule.smpcore.economy.EconomyService;
import com.saltgranule.smpcore.economy.EconomyService.Account;
import com.saltgranule.smpcore.economy.Money;
import com.saltgranule.smpcore.gui.Icons;
import com.saltgranule.smpcore.gui.Menu;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.List;

/** /lb (top 10 GUI) and /sb (toggle the sidebar). */
public final class LeaderboardCommands implements TabExecutor {

    private static final int[] SLOTS = {4, 12, 13, 14, 20, 21, 22, 23, 24, 31}; // podium shape: #1 on top
    private final EconomyService economy;
    private final ScoreboardService scoreboard;

    public LeaderboardCommands(EconomyService economy, ScoreboardService scoreboard) {
        this.economy = economy;
        this.scoreboard = scoreboard;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendRichMessage("<color:#ff9eb1>Only players can use this.");
            return true;
        }
        if (command.getName().equals("scoreboard")) {
            boolean shown = scoreboard.toggle(player);
            player.sendRichMessage(shown ? "<color:#cbc3e3>Scoreboard <color:#a6e8bc>shown" : "<color:#cbc3e3>Scoreboard <color:#ff9eb1>hidden");
            return true;
        }
        openLeaderboard(player);
        return true;
    }

    private void openLeaderboard(Player player) {
        Menu menu = new Menu(5, "<color:#9a92b5>Richest players");
        List<Account> top = economy.top();
        for (int i = 0; i < SLOTS.length && i < top.size(); i++) menu.button(SLOTS[i], head(top.get(i), i + 1), null);
        int rank = scoreboard.rank(player.getUniqueId());
        menu.button(40, Icons.named(Material.GOLD_INGOT, "<color:#ffe6a0>Your rank: <white>#" + (rank == 0 ? "-" : rank),
                "<color:#cbc3e3>Balance: <color:#ffc8a2>" + Money.format(economy.balance(player.getUniqueId()))), null);
        menu.open(player);
    }

    private static ItemStack head(Account account, int rank) {
        ItemStack head = ItemStack.of(Material.PLAYER_HEAD);
        head.editMeta(SkullMeta.class, meta -> {
            meta.setPlayerProfile(Bukkit.createProfile(account.id(), account.name()));
            TextColor color = switch (rank) {
                case 1 -> TextColor.color(0xFFD59E); // gold
                case 2 -> TextColor.color(0xE3E3F0); // silver
                case 3 -> TextColor.color(0xF0B89A); // bronze
                default -> TextColor.color(0xCBC3E3);
            };
            meta.displayName(Component.text("#" + rank + " " + account.name(), color).decorate(TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(Component.text(Money.format(account.balance()), TextColor.color(0xFFC8A2)).decoration(TextDecoration.ITALIC, false)));
        });
        return head;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        return List.of();
    }
}
