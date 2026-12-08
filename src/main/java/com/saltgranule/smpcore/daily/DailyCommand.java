package com.saltgranule.smpcore.daily;

import com.saltgranule.smpcore.core.Period;
import com.saltgranule.smpcore.economy.Money;
import com.saltgranule.smpcore.gui.Icons;
import com.saltgranule.smpcore.gui.Menu;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/** /daily: a week of upcoming rewards with today's to claim, and a reminder on join while it's unclaimed. */
public final class DailyCommand implements CommandExecutor, Listener {

    private final DailyStore store;
    private final Period day = Period.hours(24);

    public DailyCommand(DailyStore store) {
        this.store = store;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (sender instanceof Player player) open(player);
        else sender.sendRichMessage("<color:#ff6e6e>Only players can claim daily rewards.");
        return true;
    }

    private void open(Player player) {
        long today = day.current();
        boolean claimed = store.claimed(player.getUniqueId(), today);
        int streak = store.nextStreak(player.getUniqueId(), today);
        var menu = new Menu(3, "Daily reward");
        for (int s = 0; s < 27; s++) menu.button(s, Icons.filler(), null);
        for (int i = 0; i < 7; i++) {
            int n = streak + i;
            String reward = "<color:#ececec>Reward: <color:#ffa95e>" + Money.format(store.reward(n));
            if (i == 0 && claimed) {
                menu.button(10, Icons.named(Material.LIME_STAINED_GLASS_PANE, "<color:#6fdc8c>Day " + n + " claimed", reward,
                        "", "<color:#b5b5b5>Next reward in " + day.timeLeft()), null);
            } else if (i == 0) {
                menu.button(10, Icons.named(Material.SUNFLOWER, "<color:#ffcf9e>Day " + n, reward, "", "<color:#ffcf9e>Click to claim"), p -> {
                    long paid = store.claim(p.getUniqueId(), day.current());
                    if (paid > 0) p.sendRichMessage("<color:#6fdc8c>Daily reward claimed: <color:#ffa95e>" + Money.format(paid)
                            + "</color>. <color:#ececec>Streak: <white>" + store.nextStreak(p.getUniqueId(), day.current()) + " days");
                    open(p);
                });
            } else {
                menu.button(10 + i, Icons.named(Material.PAPER, "<color:#ececec>Day " + n, reward, "<color:#b5b5b5>In " + i + (i == 1 ? " day" : " days")), null);
            }
        }
        menu.button(22, Icons.named(Material.CLOCK, "<color:#ffa95e>Streak: " + (claimed ? streak : streak - 1) + " days",
                "<color:#ececec>Each day in a row pays more:", "<color:#ececec>day 1 " + Money.format(store.reward(1)) + ", day 4 "
                        + Money.format(store.reward(4)) + ", day 9 " + Money.format(store.reward(9)) + "...",
                "<color:#ececec>Miss a day and it starts over.", "", "<color:#b5b5b5>A new day starts at midnight (in " + day.timeLeft() + ")."), null);
        menu.open(player);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        long today = day.current();
        if (store.claimed(p.getUniqueId(), today)) return;
        int streak = store.nextStreak(p.getUniqueId(), today);
        p.sendRichMessage("<color:#ececec>Your daily reward of <color:#ffa95e>" + Money.format(store.reward(streak)) + "</color> is ready"
                + (streak > 1 ? " (day " + streak + " of your streak)" : "") + ". <color:#ffcf9e><click:run_command:'/daily'>[Claim]</click>");
    }
}
