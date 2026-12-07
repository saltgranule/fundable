package com.saltgranule.smpcore.gui;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * A chest GUI. By default nothing can be moved in or out; clicking a button returns its action,
 * which MenuListener runs on the next tick (opening another inventory inside a click event is unsafe).
 */
public class Menu implements InventoryHolder {

    private static final TextColor TITLE_COLOR = TextColor.color(0x5A4880);

    private final Inventory inventory;
    private final Map<Integer, Consumer<Player>> actions = new HashMap<>();

    public Menu(int rows, String miniMessageTitle) {
        // Titles sit on the light inventory background where pastels vanish, so they get one dark colour.
        String plain = PlainTextComponentSerializer.plainText().serialize(MiniMessage.miniMessage().deserialize(miniMessageTitle));
        inventory = Bukkit.createInventory(this, rows * 9, Component.text(plain, TITLE_COLOR, TextDecoration.BOLD));
    }

    public void button(int slot, ItemStack icon, Consumer<Player> action) {
        inventory.setItem(slot, icon);
        if (action == null) actions.remove(slot);
        else actions.put(slot, action);
    }

    public void open(Player player) {
        player.openInventory(inventory);
    }

    /** Returns the action to run next tick, or null. */
    public Consumer<Player> click(InventoryClickEvent event) {
        event.setCancelled(true);
        return event.getClickedInventory() == inventory ? actions.get(event.getSlot()) : null;
    }

    public Consumer<Player> drag(InventoryDragEvent event) {
        event.setCancelled(true);
        return null;
    }

    public void close(Player player) { }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
