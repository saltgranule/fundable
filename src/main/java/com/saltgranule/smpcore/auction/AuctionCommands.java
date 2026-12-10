package com.saltgranule.smpcore.auction;

import com.saltgranule.smpcore.auction.AuctionHouse.AuctionException;
import com.saltgranule.smpcore.auction.AuctionHouse.Listing;
import com.saltgranule.smpcore.auction.AuctionHouse.Status;
import com.saltgranule.smpcore.economy.Money;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.List;

/** /ah, /ah list <price>; also expires listings every minute and reminds sellers about claims. */
public final class AuctionCommands implements TabExecutor, Listener {

    private final AuctionHouse house;
    private final AuctionGui gui;
    private final java.util.function.ToLongFunction<ItemStack> sellValue; // what /sell pays for it now, 0 if unsellable
    // a listing below the /sell value waits here for the same command again, so a typo like 1k for 1m isn't sniped
    private final java.util.Map<java.util.UUID, String> unconfirmed = new java.util.HashMap<>();

    public AuctionCommands(AuctionHouse house, AuctionGui gui, java.util.function.ToLongFunction<ItemStack> sellValue) {
        this.sellValue = sellValue;
        this.house = house;
        this.gui = gui;
    }

    public void start(Plugin plugin) {
        plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            for (Listing l : house.expire(System.currentTimeMillis())) {
                Player seller = Bukkit.getPlayer(l.seller());
                if (seller != null) seller.sendRichMessage("<color:#ffcf9e>One of your auction listings expired. Claim it in <white>/ah</white>.");
            }
        }, 20, 1200);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendRichMessage("<color:#ff6e6e>Only players can use this.");
            return true;
        }
        if (args.length == 0) {
            gui.openMarket(player, 0, AuctionGui.Sort.NEWEST);
            return true;
        }
        if (!args[0].equalsIgnoreCase("list") || args.length != 2) {
            player.sendRichMessage("<color:#ff6e6e>Usage: /ah or /ah list <price>");
            return true;
        }
        long price;
        try {
            price = Money.parse(args[1]);
        } catch (IllegalArgumentException e) {
            player.sendRichMessage("<color:#ff6e6e>Not a valid price: <input>", Placeholder.unparsed("input", args[1]));
            return true;
        }
        ItemStack hand = player.getInventory().getItemInMainHand().clone(); // the original mirrors the slot and empties when cleared
        if (hand.isEmpty()) {
            player.sendRichMessage("<color:#ff6e6e>Hold the item you want to sell.");
            return true;
        }
        long worth = sellValue.applyAsLong(hand);
        String key = price + " " + hand.getType() + " " + hand.getAmount();
        if (price < worth && !key.equals(unconfirmed.remove(player.getUniqueId()))) {
            unconfirmed.put(player.getUniqueId(), key);
            player.sendRichMessage("<color:#ff6e6e>That's less than /sell pays for it (<color:#ffa95e><worth></color>). <color:#b5b5b5>Run the same command again to list it anyway.",
                    Placeholder.unparsed("worth", Money.format(worth)));
            return true;
        }
        try {
            house.create(player.getUniqueId(), player.getName(), hand.serializeAsBytes(), price, System.currentTimeMillis());
        } catch (AuctionException e) {
            player.sendRichMessage("<color:#ff6e6e><reason>", Placeholder.unparsed("reason", e.getMessage()));
            return true;
        }
        player.getInventory().setItemInMainHand(null); // same tick as create(): the item is now held by the auction house
        player.sendRichMessage("<color:#ececec>Listed <white><amount>x <item></white> for <color:#ffa95e><price></color> (fee paid: <fee>).",
                Placeholder.unparsed("amount", String.valueOf(hand.getAmount())),
                Placeholder.component("item", hand.effectiveName()),
                Placeholder.unparsed("price", Money.format(price)),
                Placeholder.unparsed("fee", Money.format(house.fee(price))));
        return true;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        long claimable = house.ofSeller(event.getPlayer().getUniqueId()).stream().filter(l -> l.status() == Status.EXPIRED).count();
        if (claimable > 0) event.getPlayer().sendRichMessage("<color:#ffcf9e>You have <white><count></white> expired auction item(s) to claim in <white>/ah</white>.",
                Placeholder.unparsed("count", String.valueOf(claimable)));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        return args.length == 1 ? List.of("list") : List.of();
    }
}
