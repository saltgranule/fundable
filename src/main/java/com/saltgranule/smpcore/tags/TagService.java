package com.saltgranule.smpcore.tags;

import com.saltgranule.smpcore.core.Inventories;
import com.saltgranule.smpcore.economy.Money;
import com.saltgranule.smpcore.gui.Icons;
import com.saltgranule.smpcore.gui.Menu;
import com.saltgranule.smpcore.tags.TagStore.Style;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.List;

/**
 * /tag: design a name style (icon, bold, gradient) and buy it as a name tag item. Right-click the item
 * to wear it; your previous tag comes back as an item. Worn tags show in chat, the tab list and the scoreboard. Tags can be traded and auctioned like anything else.
 */
public final class TagService implements CommandExecutor, Listener {

    private final TagStore store;
    private final NamespacedKey styleKey;
    private final long price;
    private final List<String> icons;
    private final List<String> gradients;
    private final YamlConfiguration cfg;

    public TagService(Plugin plugin, TagStore store, YamlConfiguration cfg) {
        this.store = store;
        this.cfg = cfg;
        this.styleKey = new NamespacedKey(plugin, "tag_style");
        this.price = Money.parse(cfg.getString("price", "25000"));
        this.icons = keys(cfg, "icons");
        this.gradients = keys(cfg, "gradients");
    }

    private static List<String> keys(YamlConfiguration cfg, String section) {
        var s = cfg.getConfigurationSection(section);
        return s == null ? List.of() : List.copyOf(s.getKeys(false));
    }

    public boolean tagged(Player player) {
        return store.worn(player.getUniqueId()) != null;
    }

    /** The player's name with their worn tag, for the scoreboard and tab list. */
    public Component name(Player player) {
        Style style = store.worn(player.getUniqueId());
        return style == null ? Component.text(player.getName()) : render(style, player.getName());
    }

    /** Puts the worn tag on the player's chat name (Paper's chat uses the display name) and tab list name. */
    public void apply(Player player) {
        Component name = name(player);
        player.displayName(name);
        player.playerListName(name);
    }

    private Component render(Style style, String name) {
        String colors = style.gradient() == null ? null : cfg.getString("gradients." + style.gradient());
        String symbol = style.icon() == null ? null : cfg.getString("icons." + style.icon());
        String iconColor = colors == null ? "#ffa95e" : colors.split(":")[0];
        StringBuilder mm = new StringBuilder();
        if (symbol != null) mm.append("<color:").append(iconColor).append("><symbol></color> ");
        if (style.bold()) mm.append("<bold>");
        mm.append(colors == null ? "<name>" : "<gradient:" + colors + "><name></gradient>");
        return MiniMessage.miniMessage().deserialize(mm.toString(),
                Placeholder.unparsed("symbol", symbol == null ? "" : symbol), Placeholder.unparsed("name", name));
    }

    // ---- tag items ----

    private ItemStack item(Style style) {
        ItemStack item = Icons.named(Material.NAME_TAG, "", "<color:#ececec>Right-click to wear this style.",
                "<color:#b5b5b5>Your current tag comes back to you.", "<color:#b5b5b5>Tradeable on /ah and /trade.");
        item.editMeta(meta -> {
            meta.displayName(render(style, "Name Tag").decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
            meta.getPersistentDataContainer().set(styleKey, PersistentDataType.STRING,
                    dash(style.icon()) + ";" + style.bold() + ";" + dash(style.gradient()));
        });
        return item;
    }

    /** The style on one of our tag items, or null for anything else (including styles removed from tags.yml). */
    private Style style(ItemStack item) {
        if (item == null || item.getType() != Material.NAME_TAG || !item.hasItemMeta()) return null;
        String raw = item.getItemMeta().getPersistentDataContainer().get(styleKey, PersistentDataType.STRING);
        if (raw == null) return null;
        String[] p = raw.split(";", -1);
        if (p.length != 3) return null;
        String icon = p[0].equals("-") ? null : p[0];
        String gradient = p[2].equals("-") ? null : p[2];
        if ((icon != null && !icons.contains(icon)) || (gradient != null && !gradients.contains(gradient))) return null;
        return new Style(icon, Boolean.parseBoolean(p[1]), gradient);
    }

    private static String dash(String s) {
        return s == null ? "-" : s;
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onUse(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (event.getHand() == null) return;
        Player player = event.getPlayer();
        ItemStack hand = player.getInventory().getItem(event.getHand());
        Style style = style(hand);
        if (style == null) return;
        event.setCancelled(true);
        hand.setAmount(hand.getAmount() - 1); // used up first, so the tag can't exist twice
        player.getInventory().setItem(event.getHand(), hand.getAmount() > 0 ? hand : null);
        Style before = store.wear(player.getUniqueId(), style);
        if (before != null) Inventories.give(player, item(before), 1);
        apply(player);
        player.sendRichMessage("<color:#6fdc8c>You're now wearing <tag>", Placeholder.component("tag", name(player)));
    }

    /** Our tags never rename mobs. */
    @EventHandler(priority = EventPriority.LOW)
    public void onNameMob(PlayerInteractEntityEvent event) {
        if (style(event.getPlayer().getInventory().getItem(event.getHand())) != null) event.setCancelled(true);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        apply(event.getPlayer());
    }

    // ---- /tag designer ----

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (sender instanceof Player player) openDesigner(player, -1, false, -1);
        else sender.sendRichMessage("<color:#ff6e6e>Only players have tags.");
        return true;
    }

    /** iconIdx / gradientIdx of -1 mean none. Clicking an option cycles to the next one. */
    private void openDesigner(Player player, int iconIdx, boolean bold, int gradientIdx) {
        Style style = new Style(iconIdx < 0 ? null : icons.get(iconIdx), bold, gradientIdx < 0 ? null : gradients.get(gradientIdx));
        Menu menu = new Menu(3, "Name tags");

        ItemStack preview = Icons.named(Material.NAME_TAG, "", "<color:#b5b5b5>Preview");
        preview.editMeta(meta -> meta.displayName(render(style, player.getName()).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE)));
        menu.button(4, preview, null);

        menu.button(11, Icons.named(Material.NETHER_STAR, "<color:#ffa95e>Icon: <white>" + (style.icon() == null ? "none" : cfg.getString("icons." + style.icon())),
                "<color:#ffcf9e>Click for the next icon"), p -> openDesigner(p, next(iconIdx, icons.size()), bold, gradientIdx));
        menu.button(13, Icons.named(bold ? Material.LIME_DYE : Material.GRAY_DYE, "<color:#ffa95e>Bold: <white>" + (bold ? "on" : "off"),
                "<color:#ffcf9e>Click to toggle"), p -> openDesigner(p, iconIdx, !bold, gradientIdx));
        menu.button(15, Icons.named(Material.PINK_DYE, "<color:#ffa95e>Gradient: <white>" + (style.gradient() == null ? "none" : style.gradient()),
                "<color:#ffcf9e>Click for the next gradient"), p -> openDesigner(p, iconIdx, bold, next(gradientIdx, gradients.size())));

        if (store.worn(player.getUniqueId()) != null) {
            menu.button(18, Icons.named(Material.SHEARS, "<color:#ffcf9e>Take off your tag", "<color:#ececec>It goes back in your inventory"), p -> {
                Style before = store.wear(p.getUniqueId(), null);
                if (before != null) Inventories.give(p, item(before), 1);
                apply(p);
                openDesigner(p, iconIdx, bold, gradientIdx);
            });
        }
        menu.button(26, Icons.named(Material.EMERALD, "<color:#6fdc8c>Buy for " + Money.format(price),
                "<color:#ececec>You get it as a name tag item.", "<color:#ececec>Right-click it to wear it."), p -> {
            if (style.icon() == null && !style.bold() && style.gradient() == null) {
                p.sendRichMessage("<color:#ff6e6e>Pick at least one: an icon, bold or a gradient.");
                return;
            }
            if (!store.buy(p.getUniqueId(), style, price)) {
                p.sendRichMessage("<color:#ff6e6e>A tag costs " + Money.format(price) + ".");
                return;
            }
            Inventories.give(p, item(style), 1);
            p.sendRichMessage("<color:#6fdc8c>Bought a tag. Right-click it to wear it.");
        });
        menu.open(player);
    }

    /** -1 (none) → 0 → … → size-1 → -1. */
    private static int next(int idx, int size) {
        return idx + 1 >= size ? -1 : idx + 1;
    }
}
