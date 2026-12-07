package com.saltgranule.smpcore.auction;

import com.saltgranule.smpcore.auction.AuctionHouse.AuctionException;
import com.saltgranule.smpcore.auction.AuctionHouse.Listing;
import com.saltgranule.smpcore.auction.AuctionHouse.Status;
import com.saltgranule.smpcore.economy.EconomyService;
import com.saltgranule.smpcore.economy.Money;
import com.saltgranule.smpcore.gui.Icons;
import com.saltgranule.smpcore.gui.Menu;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** /ah screens: market (paged, sortable) → confirm purchase; your head → your listings and claims. */
public final class AuctionGui {

    public enum Sort {
        NEWEST("Newest", Comparator.comparingLong(Listing::id).reversed()),
        CHEAPEST("Cheapest", Comparator.comparingLong(Listing::price)),
        PRICIEST("Most expensive", Comparator.comparingLong(Listing::price).reversed());

        final String label;
        final Comparator<Listing> order;

        Sort(String label, Comparator<Listing> order) {
            this.label = label;
            this.order = order;
        }

        Sort next() { return values()[(ordinal() + 1) % values().length]; }
    }

    private static final int PAGE_SIZE = 45;
    private final AuctionHouse house;
    private final EconomyService economy;

    public AuctionGui(AuctionHouse house, EconomyService economy) {
        this.house = house;
        this.economy = economy;
    }

    public void openMarket(Player player, int page, Sort sort) {
        List<Listing> listings = house.active(System.currentTimeMillis()).stream().sorted(sort.order).toList();
        int pages = Math.max(1, (listings.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        int p = Math.min(page, pages - 1);
        Menu menu = new Menu(6, "<color:#9a92b5>Auction House <color:#cbc3e3>(" + (p + 1) + "/" + pages + ")");
        for (int i = 0; i < PAGE_SIZE && p * PAGE_SIZE + i < listings.size(); i++) {
            Listing l = listings.get(p * PAGE_SIZE + i);
            boolean own = l.seller().equals(player.getUniqueId());
            menu.button(i, icon(l, own ? "<color:#cbc3e3>Your listing" : "<color:#ffe6a0>Click to buy"),
                    own ? this::openMine : viewer -> openConfirm(viewer, l, p, sort));
        }
        for (int slot = 45; slot < 54; slot++) menu.button(slot, Icons.filler(), null);
        menu.button(45, ownHead(player), this::openMine);
        menu.button(47, Icons.named(Material.HOPPER, "<color:#ffe6a0>Sort: <white>" + sort.label, "<color:#cbc3e3>Click to change"),
                viewer -> openMarket(viewer, 0, sort.next()));
        if (p > 0) menu.button(48, Icons.named(Material.PAPER, "<color:#ffe6a0>Previous page"), viewer -> openMarket(viewer, p - 1, sort));
        menu.button(49, Icons.named(Material.GOLD_INGOT, "<color:#ffc8a2>Balance: " + Money.format(economy.balance(player.getUniqueId())),
                "<color:#cbc3e3>Sell the item in your hand:", "<white>/ah list <price>"), null);
        if (p + 1 < pages) menu.button(50, Icons.named(Material.PAPER, "<color:#ffe6a0>Next page"), viewer -> openMarket(viewer, p + 1, sort));
        menu.button(53, Icons.named(Material.SUNFLOWER, "<color:#ffe6a0>Refresh"), viewer -> openMarket(viewer, p, sort));
        menu.open(player);
    }

    private void openConfirm(Player player, Listing listing, int page, Sort sort) {
        Menu menu = new Menu(3, "<color:#9a92b5>Confirm purchase");
        menu.button(13, icon(listing, ""), null);
        menu.button(11, Icons.named(Material.LIME_CONCRETE, "<color:#a6e8bc><bold>Buy for " + Money.format(listing.price())), viewer -> {
            buy(viewer, listing);
            openMarket(viewer, page, sort);
        });
        menu.button(15, Icons.named(Material.RED_CONCRETE, "<color:#ff9eb1><bold>Cancel"), viewer -> openMarket(viewer, page, sort));
        menu.open(player);
    }

    public void openMine(Player player) {
        Menu menu = new Menu(6, "<color:#9a92b5>Your listings");
        List<Listing> mine = house.ofSeller(player.getUniqueId());
        for (int i = 0; i < PAGE_SIZE && i < mine.size(); i++) {
            Listing l = mine.get(i);
            if (l.status() == Status.ACTIVE) {
                menu.button(i, icon(l, "<color:#ff9eb1>Click to cancel <color:#cbc3e3>(item goes to your claims)"), viewer -> {
                    run(viewer, () -> house.cancel(viewer.getUniqueId(), l.id()));
                    openMine(viewer);
                });
            } else {
                menu.button(i, icon(l, "<color:#a6e8bc><bold>Expired - click to claim"), viewer -> {
                    claim(viewer, l);
                    openMine(viewer);
                });
            }
        }
        for (int slot = 45; slot < 54; slot++) menu.button(slot, Icons.filler(), null);
        menu.button(45, Icons.named(Material.ARROW, "<color:#ffe6a0>Back to market"), viewer -> openMarket(viewer, 0, Sort.NEWEST));
        menu.open(player);
    }

    private void buy(Player player, Listing listing) {
        if (player.getInventory().firstEmpty() == -1) {
            player.sendRichMessage("<color:#ff9eb1>Free up an inventory slot first.");
            return;
        }
        Listing sold = run(player, () -> house.buy(player.getUniqueId(), listing.id(), System.currentTimeMillis()));
        if (sold == null) return;
        ItemStack item = ItemStack.deserializeBytes(sold.item());
        player.getInventory().addItem(item);
        player.sendRichMessage("<color:#cbc3e3>Bought <white><item></white> for <color:#ffc8a2><price>",
                Placeholder.component("item", item.effectiveName()), Placeholder.unparsed("price", Money.format(sold.price())));
        Player seller = Bukkit.getPlayer(sold.seller());
        if (seller != null) seller.sendRichMessage("<color:#cbc3e3><buyer> bought your <white><item></white>. You got <color:#ffc8a2><payout></color> after tax.",
                Placeholder.unparsed("buyer", player.getName()),
                Placeholder.component("item", item.effectiveName()),
                Placeholder.unparsed("payout", Money.format(sold.price() - house.tax(sold.price()))));
    }

    private void claim(Player player, Listing listing) {
        if (player.getInventory().firstEmpty() == -1) {
            player.sendRichMessage("<color:#ff9eb1>Free up an inventory slot first.");
            return;
        }
        Listing claimed = run(player, () -> house.claim(player.getUniqueId(), listing.id()));
        if (claimed != null) player.getInventory().addItem(ItemStack.deserializeBytes(claimed.item()));
    }

    /** Runs an auction action, showing the rule that was broken if it fails. */
    private static Listing run(Player player, java.util.function.Supplier<Listing> action) {
        try {
            return action.get();
        } catch (AuctionException e) {
            player.sendRichMessage("<color:#ff9eb1><reason>", Placeholder.unparsed("reason", e.getMessage()));
            return null;
        }
    }

    private ItemStack ownHead(Player player) {
        List<Listing> mine = house.ofSeller(player.getUniqueId());
        long active = mine.stream().filter(l -> l.status() == Status.ACTIVE).count();
        long claimable = mine.size() - active;
        ItemStack head = Icons.named(Material.PLAYER_HEAD, "<color:#ffe6a0>Your listings",
                "<color:#cbc3e3>Active: <white>" + active,
                "<color:#cbc3e3>To claim: " + (claimable > 0 ? "<color:#a6e8bc>" : "<white>") + claimable,
                "", "<color:#ffe6a0>Click to view");
        head.editMeta(SkullMeta.class, meta -> meta.setOwningPlayer(player));
        return head;
    }

    /** The listed item with price, seller and time left added under its own lore. */
    private static ItemStack icon(Listing listing, String action) {
        ItemStack item = ItemStack.deserializeBytes(listing.item());
        List<String> extra = new ArrayList<>(List.of(
                "<color:#9a92b5>──────────",
                "<color:#cbc3e3>Price: <color:#ffc8a2>" + Money.format(listing.price()),
                "<color:#cbc3e3>Seller: <white>" + listing.sellerName(),
                listing.status() == Status.ACTIVE ? "<color:#cbc3e3>Ends in: <white>" + timeLeft(listing.expires() - System.currentTimeMillis()) : "<color:#ff9eb1>Expired"));
        if (!action.isEmpty()) extra.add(action);
        item.editMeta(meta -> {
            List<Component> lore = meta.hasLore() ? new ArrayList<>(meta.lore()) : new ArrayList<>();
            for (String line : extra) {
                // Seller names are plain player names, safe to put inside MiniMessage.
                lore.add(MiniMessage.miniMessage().deserialize(line).decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lore);
        });
        return item;
    }

    private static String timeLeft(long ms) {
        long minutes = Math.max(0, ms / 60_000);
        if (minutes >= 1440) return (minutes / 1440) + "d " + (minutes % 1440 / 60) + "h";
        if (minutes >= 60) return (minutes / 60) + "h " + (minutes % 60) + "m";
        return minutes + "m";
    }
}
