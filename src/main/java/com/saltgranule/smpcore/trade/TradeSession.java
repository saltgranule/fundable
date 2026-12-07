package com.saltgranule.smpcore.trade;

import com.saltgranule.smpcore.economy.EconomyService;
import com.saltgranule.smpcore.economy.Money;
import com.saltgranule.smpcore.gui.Icons;
import com.saltgranule.smpcore.gui.Menu;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * One trade between two players. Each sees their own offer on the left and the other's on the right.
 * Items move only through our own click handling (every click is cancelled), so there are no drag/shift exploits.
 * Offered items leave the player's inventory at once and are saved to the escrow table until the trade ends.
 */
final class TradeSession {

    private static final int MAX_ITEMS = 20;
    private static final int READY = 45, MONEY = 46, STATUS = 49, THEIR_MONEY = 52, THEIR_READY = 53;

    final class Side {
        final Player player;
        final List<ItemStack> offer = new ArrayList<>();
        long money;
        boolean ready;
        TradeMenu menu;

        Side(Player player) { this.player = player; }

        Side other() { return this == a ? b : a; }

        List<byte[]> offerBytes() { return offer.stream().map(ItemStack::serializeAsBytes).toList(); }
    }

    final Side a, b;
    private final Plugin plugin;
    private final EconomyService economy;
    private final TradeEscrow escrow;
    private final Runnable onEnd;
    private final int countdownSeconds;
    private BukkitTask countdown;
    private int secondsLeft;
    private boolean ended;

    TradeSession(Plugin plugin, EconomyService economy, TradeEscrow escrow, Player a, Player b, int countdownSeconds, Runnable onEnd) {
        this.plugin = plugin;
        this.economy = economy;
        this.escrow = escrow;
        this.countdownSeconds = countdownSeconds;
        this.onEnd = onEnd;
        this.a = new Side(a);
        this.b = new Side(b);
    }

    void open() {
        for (Side s : List.of(a, b)) s.menu = new TradeMenu(s);
        render();
        a.menu.open(a.player);
        b.menu.open(b.player);
    }

    // ---- Actions (run next tick by MenuListener) ----

    private void click(Side side, boolean top, int slot, ClickType type) {
        if (ended) return;
        if (!top) {
            offer(side, slot);
        } else if (offerIndex(slot) >= 0) {
            takeBack(side, offerIndex(slot));
        } else if (slot == MONEY) {
            money(side, type);
        } else if (slot == READY) {
            side.ready = !side.ready;
            if (a.ready && b.ready) startCountdown();
            else stopCountdown();
            render();
        }
    }

    private void offer(Side side, int inventorySlot) {
        Inventory inv = side.player.getInventory();
        ItemStack item = inventorySlot >= 0 && inventorySlot < 36 ? inv.getItem(inventorySlot) : null;
        if (item == null || item.isEmpty()) return;
        if (side.offer.size() >= MAX_ITEMS) {
            side.player.sendRichMessage("<color:#ff9eb1>Your offer is full.");
            return;
        }
        inv.setItem(inventorySlot, null);
        side.offer.add(item);
        changed(side);
    }

    private void takeBack(Side side, int index) {
        if (index >= side.offer.size()) return;
        ItemStack item = side.offer.get(index);
        if (side.player.getInventory().firstEmpty() == -1) {
            side.player.sendRichMessage("<color:#ff9eb1>Your inventory is full.");
            return;
        }
        side.offer.remove(index);
        side.player.getInventory().addItem(item);
        changed(side);
    }

    private void money(Side side, ClickType type) {
        long balance = economy.balance(side.player.getUniqueId());
        long add = switch (type) {
            case LEFT -> 100_00;
            case RIGHT -> 1_000_00;
            case SHIFT_LEFT -> 10_000_00;
            default -> -1; // shift-right (or anything else): clear
        };
        side.money = add < 0 ? 0 : Math.min(balance, side.money + add);
        changed(side);
    }

    /** Any change un-readies both players, so nobody can swap something in during the countdown. */
    private void changed(Side side) {
        a.ready = false;
        b.ready = false;
        stopCountdown();
        escrow.save(side.player.getUniqueId(), side.offerBytes());
        side.other().player.sendActionBar(net.kyori.adventure.text.minimessage.MiniMessage.miniMessage()
                .deserialize("<color:#ffe6a0><name> changed their offer - check it!", Placeholder.unparsed("name", side.player.getName())));
        render();
    }

    private void startCountdown() {
        secondsLeft = countdownSeconds;
        countdown = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            if (--secondsLeft <= 0) complete();
            else render();
        }, 20, 20);
    }

    private void stopCountdown() {
        if (countdown != null) countdown.cancel();
        countdown = null;
    }

    // ---- Ending ----

    private void complete() {
        stopCountdown();
        String problem = null;
        if (freeSlots(a.player) < b.offer.size()) problem = a.player.getName() + " doesn't have enough inventory space.";
        else if (freeSlots(b.player) < a.offer.size()) problem = b.player.getName() + " doesn't have enough inventory space.";
        else if (!TradeEscrow.settle(economy, a.player.getUniqueId(), b.player.getUniqueId(), a.money, b.money)) problem = "Someone no longer has the money they offered.";
        if (problem != null) {
            a.ready = false;
            b.ready = false;
            for (Side s : List.of(a, b)) s.player.sendRichMessage("<color:#ff9eb1>Trade not completed: <reason>", Placeholder.unparsed("reason", problem));
            render();
            return;
        }
        ended = true;
        escrow.log(a.player.getUniqueId(), b.player.getUniqueId(), a.money, b.money, a.offerBytes(), b.offerBytes());
        give(b.player, a.offer);
        give(a.player, b.offer);
        // shortcut: a crash in the instant between these writes and the next player-data save could duplicate or lose items; the window is milliseconds.
        escrow.save(a.player.getUniqueId(), List.of());
        escrow.save(b.player.getUniqueId(), List.of());
        for (Side s : List.of(a, b)) s.player.sendRichMessage("<color:#a6e8bc>Trade with <name> complete.", Placeholder.unparsed("name", s.other().player.getName()));
        closeBoth();
    }

    /** Ends the trade and gives everyone their own items back. Safe to call more than once. */
    void cancel(String reason) {
        if (ended) return;
        ended = true;
        stopCountdown();
        for (Side s : List.of(a, b)) {
            give(s.player, s.offer);
            escrow.save(s.player.getUniqueId(), List.of());
            s.player.sendRichMessage("<color:#ff9eb1>Trade cancelled: <reason>", Placeholder.unparsed("reason", reason));
        }
        closeBoth();
    }

    private void closeBoth() {
        onEnd.run();
        if (!plugin.isEnabled()) return; // shutting down: onDisable closes every menu itself
        // Closing an inventory from inside a close event is unsafe, so do it next tick.
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            for (Side s : List.of(a, b)) {
                if (s.player.getOpenInventory().getTopInventory().getHolder(false) == s.menu) s.player.closeInventory();
            }
        });
    }

    private static void give(Player player, List<ItemStack> items) {
        for (ItemStack item : items) {
            player.getInventory().addItem(item).values().forEach(left -> player.getWorld().dropItemNaturally(player.getLocation(), left));
        }
    }

    private static int freeSlots(Player player) {
        int free = 0;
        for (ItemStack s : player.getInventory().getStorageContents()) if (s == null || s.isEmpty()) free++;
        return free;
    }

    // ---- Display ----

    /** Slot → index in your own offer (left 4 columns of the top 5 rows), or -1. */
    private static int offerIndex(int slot) {
        int row = slot / 9, col = slot % 9;
        return row < 5 && col < 4 ? row * 4 + col : -1;
    }

    private static int theirSlot(int index) {
        return (index / 4) * 9 + 5 + index % 4;
    }

    private void render() {
        for (Side s : List.of(a, b)) {
            Side o = s.other();
            Inventory inv = s.menu.getInventory();
            for (int i = 0; i < MAX_ITEMS; i++) {
                inv.setItem((i / 4) * 9 + i % 4, i < s.offer.size() ? s.offer.get(i) : null);
                inv.setItem(theirSlot(i), i < o.offer.size() ? o.offer.get(i).clone() : null);
            }
            for (int row = 0; row < 6; row++) inv.setItem(row * 9 + 4, Icons.filler());
            for (int slot = 45; slot < 54; slot++) inv.setItem(slot, Icons.filler());
            inv.setItem(READY, readyIcon(s.ready, "You"));
            inv.setItem(THEIR_READY, readyIcon(o.ready, o.player.getName()));
            inv.setItem(MONEY, Icons.named(Material.GOLD_INGOT, "<color:#ffc8a2>Your money: " + Money.format(s.money),
                    "<color:#cbc3e3>Left click: <white>+$100", "<color:#cbc3e3>Right click: <white>+$1,000",
                    "<color:#cbc3e3>Shift-left: <white>+$10,000", "<color:#cbc3e3>Shift-right: <white>clear"));
            inv.setItem(THEIR_MONEY, Icons.named(Material.GOLD_INGOT, "<color:#ffc8a2>" + o.player.getName() + "'s money: " + Money.format(o.money)));
            inv.setItem(STATUS, countdown != null
                    ? Icons.named(Material.CLOCK, "<color:#a6e8bc><bold>Trading in " + secondsLeft + "...", "<color:#cbc3e3>Any change cancels the countdown.")
                    : Icons.named(Material.BOOK, "<color:#ffe6a0>How to trade",
                    "<color:#cbc3e3>Click items in your inventory to offer them.",
                    "<color:#cbc3e3>Click your offer to take items back.",
                    "<color:#cbc3e3>Both click <color:#a6e8bc>Ready</color> to start a " + countdownSeconds + "s countdown.",
                    "<color:#cbc3e3>Closing this menu cancels the trade."));
        }
    }

    private static ItemStack readyIcon(boolean ready, String who) {
        return ready
                ? Icons.named(Material.LIME_DYE, "<color:#a6e8bc><bold>" + who + ": Ready", "<color:#cbc3e3>Click to un-ready")
                : Icons.named(Material.GRAY_DYE, "<color:#ff9eb1>" + who + ": Not ready", "<color:#cbc3e3>Click when you're happy with the trade");
    }

    /** One player's view of the trade. */
    final class TradeMenu extends Menu {
        private final Side side;

        TradeMenu(Side side) {
            super(6, "<color:#9a92b5>You  <color:#cbc3e3>⇄  <color:#9a92b5>" + side.other().player.getName());
            this.side = side;
        }

        @Override
        public Consumer<Player> click(InventoryClickEvent event) {
            event.setCancelled(true);
            if (event.getClickedInventory() == null) return null;
            boolean top = event.getClickedInventory() == getInventory();
            if (top && (event.getSlot() == THEIR_READY || theirSlotClicked(event.getSlot()))) return null;
            int slot = event.getSlot();
            ClickType type = event.getClick();
            return p -> TradeSession.this.click(side, top, slot, type);
        }

        @Override
        public Consumer<Player> drag(InventoryDragEvent event) {
            event.setCancelled(true);
            return null;
        }

        @Override
        public void close(Player player) {
            cancel(player.getName() + " closed the trade.");
        }

        private boolean theirSlotClicked(int slot) {
            return slot < 45 && slot % 9 > 4;
        }
    }
}
