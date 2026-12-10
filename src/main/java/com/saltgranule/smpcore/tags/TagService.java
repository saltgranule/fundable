package com.saltgranule.smpcore.tags;

import com.saltgranule.smpcore.core.Inventories;
import com.saltgranule.smpcore.economy.Money;
import com.saltgranule.smpcore.gui.Icons;
import com.saltgranule.smpcore.gui.Menu;
import com.saltgranule.smpcore.tags.TagStore.Style;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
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
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.regex.Pattern;

/**
 * /tag: design a tag (a name shown as "[name] player", an icon, bold, a gradient) and buy it as a name tag item.
 * Right-click the item to wear it; your previous tag comes back as an item. The worn tag can be edited for a fee.
 * Worn tags show in chat, the tab list and the scoreboard. Tags can be traded and auctioned like anything else.
 */
public final class TagService implements CommandExecutor, Listener {

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9 _\\-!?.'&+]{1,16}");

    /** The tag being designed; {@code editing} is the worn tag it started from, or null when creating a new one. */
    private record Draft(Style style, Style editing) { }

    private final Plugin plugin;
    private final TagStore store;
    private final NamespacedKey styleKey;
    private final long price;
    private final long editPrice;
    private final List<String> icons;
    private final List<String> gradients;
    private final YamlConfiguration cfg;
    /** Players typing a tag name in chat, with the draft to return to. */
    private final Map<UUID, Draft> naming = new ConcurrentHashMap<>();

    public TagService(Plugin plugin, TagStore store, YamlConfiguration cfg) {
        this.plugin = plugin;
        this.store = store;
        this.cfg = cfg;
        this.styleKey = new NamespacedKey(plugin, "tag_style");
        this.price = Money.parse(cfg.getString("price", "25000"));
        this.editPrice = Money.parse(cfg.getString("edit-price", "5000"));
        this.icons = keys(cfg, "icons");
        this.gradients = keys(cfg, "gradients");
    }

    private static List<String> keys(YamlConfiguration cfg, String section) {
        var s = cfg.getConfigurationSection(section);
        return s == null ? List.of() : List.copyOf(s.getKeys(false));
    }

    /** The player's name with their worn tag, for the scoreboard and tab list. */
    public Component name(Player player) {
        Style style = store.worn(player.getUniqueId());
        return style == null ? Component.text(player.getName()) : render(style, player.getName());
    }

    /** Takes off and destroys the player's worn tag (moderation: it isn't handed back). Returns false if they wore none. */
    public boolean strip(java.util.UUID id) {
        if (store.wear(id, null) == null) return false;
        Player online = org.bukkit.Bukkit.getPlayer(id);
        if (online != null) apply(online);
        return true;
    }

    /** Puts the worn tag on the player's chat name (Paper's chat uses the display name) and tab list name. */
    public void apply(Player player) {
        Component name = name(player);
        player.displayName(name);
        player.playerListName(name);
    }

    /** With a tag name: "[icon name] player", styled inside the brackets. Without: the style goes on the player's name. */
    private Component render(Style style, String player) {
        String colors = style.gradient() == null ? null : cfg.getString("gradients." + style.gradient());
        String symbol = style.icon() == null ? null : cfg.getString("icons." + style.icon());
        String iconColor = colors == null ? "#ffa95e" : colors.split(":")[0];
        boolean named = style.name() != null;
        String icon = symbol == null ? "" : "<color:" + iconColor + "><symbol></color> ";
        String bold = style.bold() ? "<bold>" : "";
        String unbold = style.bold() ? "</bold>" : "";
        String mm;
        if (!named) {
            mm = icon + bold + (colors == null ? "<player>" : "<gradient:" + colors + "><player></gradient>") + unbold;
        } else if (colors != null) { // one gradient across the whole "[icon name] player"
            mm = "<gradient:" + colors + ">[" + (symbol == null ? "" : "<symbol> ") + bold + "<label>" + unbold + "] <player></gradient>";
        } else {
            mm = "<color:#b5b5b5>[</color>" + icon + bold + "<color:#ffa95e><label></color>" + unbold + "<color:#b5b5b5>]</color> <player>";
        }
        return MiniMessage.miniMessage().deserialize(mm, Placeholder.unparsed("symbol", symbol == null ? "" : symbol),
                Placeholder.unparsed("label", named ? style.name() : ""), Placeholder.unparsed("player", player));
    }

    private Component preview(Style style, String player) {
        return render(style, player).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private static boolean empty(Style s) {
        return s.name() == null && s.icon() == null && !s.bold() && s.gradient() == null;
    }

    private static String pretty(String key) {
        return key == null ? "none" : key.replace('_', ' ');
    }

    // ---- tag items ----

    private ItemStack item(Style style) {
        ItemStack item = Icons.named(Material.NAME_TAG, "", "<color:#ececec>Right-click to wear this tag.",
                "<color:#b5b5b5>Your current tag comes back to you.", "<color:#b5b5b5>Tradeable on /ah and /trade.");
        item.editMeta(meta -> {
            meta.displayName(preview(style, "Name Tag"));
            meta.getPersistentDataContainer().set(styleKey, PersistentDataType.STRING,
                    dash(style.icon()) + ";" + style.bold() + ";" + dash(style.gradient()) + ";" + dash(style.name()));
        });
        return item;
    }

    /** The style on one of our tag items, or null for anything else (including styles removed from tags.yml). */
    private Style style(ItemStack item) {
        if (item == null || item.getType() != Material.NAME_TAG || !item.hasItemMeta()) return null;
        String raw = item.getItemMeta().getPersistentDataContainer().get(styleKey, PersistentDataType.STRING);
        if (raw == null) return null;
        String[] p = raw.split(";", -1);
        if (p.length != 3 && p.length != 4) return null; // 3 fields: made before tags had names
        String icon = undash(p[0]);
        String gradient = undash(p[2]);
        String name = p.length == 4 ? undash(p[3]) : null;
        if ((icon != null && !icons.contains(icon)) || (gradient != null && !gradients.contains(gradient))
                || (name != null && !NAME.matcher(name).matches())) return null;
        return new Style(name, icon, Boolean.parseBoolean(p[1]), gradient);
    }

    private static String dash(String s) {
        return s == null ? "-" : s;
    }

    private static String undash(String s) {
        return s.equals("-") ? null : s;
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

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        naming.remove(event.getPlayer().getUniqueId());
    }

    /** The tag name typed after clicking "Name" in the designer. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        Draft draft = naming.remove(player.getUniqueId());
        if (draft == null) return;
        event.setCancelled(true);
        String text = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) return;
            if (text.equalsIgnoreCase("cancel")) {
                openDesigner(player, draft);
            } else if (!NAME.matcher(text).matches()) {
                player.sendRichMessage("<color:#ff6e6e>Names are 1-16 letters, numbers, spaces or _-!?.'&+ <color:#b5b5b5>Try again, or type <white>cancel</white>.");
                naming.put(player.getUniqueId(), draft);
            } else {
                Style s = draft.style();
                openDesigner(player, new Draft(new Style(text, s.icon(), s.bold(), s.gradient()), draft.editing()));
            }
        });
    }

    // ---- /tag menus ----

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (sender instanceof Player player) openMain(player);
        else sender.sendRichMessage("<color:#ff6e6e>Only players have tags.");
        return true;
    }

    private void openMain(Player player) {
        naming.remove(player.getUniqueId());
        Style worn = store.worn(player.getUniqueId());
        Menu menu = new Menu(3, "Name tags");
        ItemStack you = Icons.named(Material.PLAYER_HEAD, "", worn == null ? "<color:#b5b5b5>You aren't wearing a tag." : "<color:#b5b5b5>How you show in chat and tab.");
        you.editMeta(meta -> meta.displayName(preview(worn == null ? new Style(null, null, false, null) : worn, player.getName())));
        menu.button(4, you, null);

        menu.button(11, Icons.named(Material.ANVIL, "<color:#ffcf9e>Create a tag", "<color:#ececec>Pick a name, icon, bold and gradient,",
                "<color:#ececec>then buy it for <color:#ffa95e>" + Money.format(price) + "</color>."), p -> openDesigner(p, new Draft(new Style(null, null, false, null), null)));
        if (worn != null) {
            menu.button(13, Icons.named(Material.WRITABLE_BOOK, "<color:#ffcf9e>Edit your tag", "<color:#ececec>Change the tag you're wearing",
                    "<color:#ececec>for <color:#ffa95e>" + (editPrice > 0 ? Money.format(editPrice) : "free") + "</color>."), p -> openDesigner(p, new Draft(worn, worn)));
            menu.button(15, Icons.named(Material.SHEARS, "<color:#ffcf9e>Take off your tag", "<color:#ececec>It goes back in your inventory."), p -> {
                Style before = store.wear(p.getUniqueId(), null);
                if (before != null) Inventories.give(p, item(before), 1);
                apply(p);
                openMain(p);
            });
        } else {
            menu.button(13, Icons.named(Material.BOOK, "<color:#b5b5b5>Edit your tag", "<color:#b5b5b5>Wear a tag to edit it."), null);
        }
        menu.button(22, Icons.named(Material.PAPER, "<color:#ffa95e>How tags work", "<color:#ececec>Tags are name tag items.",
                "<color:#ececec>Right-click one to wear it; the tag you", "<color:#ececec>had on comes back as an item.",
                "<color:#ececec>Sell or swap them on /ah and /trade."), null);
        menu.open(player);
    }

    private void openDesigner(Player player, Draft draft) {
        naming.remove(player.getUniqueId());
        Style s = draft.style();
        boolean editing = draft.editing() != null;
        Menu menu = new Menu(4, editing ? "Edit your tag" : "Create a tag");

        ItemStack preview = Icons.named(Material.NAME_TAG, "", "<color:#b5b5b5>Preview");
        preview.editMeta(meta -> meta.displayName(preview(s, player.getName())));
        menu.button(4, preview, null);

        menu.button(10, Icons.named(Material.OAK_SIGN, "<color:#ffa95e>Name: <white>" + (s.name() == null ? "none" : escape(s.name())),
                "<color:#ffcf9e>Click to type a name in chat", "<color:#b5b5b5>Shown as [name] before yours"), p -> {
            p.closeInventory();
            naming.put(p.getUniqueId(), draft);
            p.sendRichMessage("<color:#ffcf9e>Type your tag name in chat <color:#b5b5b5>(1-16 characters), or <white>cancel</white>.");
        });
        if (s.name() != null) {
            menu.button(19, Icons.named(Material.BARRIER, "<color:#ffcf9e>Remove the name", "<color:#b5b5b5>The style goes on your own name instead"),
                    p -> openDesigner(p, new Draft(new Style(null, s.icon(), s.bold(), s.gradient()), draft.editing())));
        }
        menu.button(12, Icons.named(Material.NETHER_STAR, "<color:#ffa95e>Icon: <white>" + (s.icon() == null ? "none" : escape(cfg.getString("icons." + s.icon()))),
                "<color:#ffcf9e>Click to pick an icon"), p -> openPicker(p, draft, icons, "Pick an icon",
                (st, key) -> new Style(st.name(), key, st.bold(), st.gradient()), Style::icon));
        menu.button(14, Icons.named(s.bold() ? Material.LIME_DYE : Material.GRAY_DYE, "<color:#ffa95e>Bold: " + (s.bold() ? "<color:#6fdc8c>on" : "<color:#ff6e6e>off"),
                "<color:#ffcf9e>Click to toggle"), p -> openDesigner(p, new Draft(new Style(s.name(), s.icon(), !s.bold(), s.gradient()), draft.editing())));
        menu.button(16, Icons.named(Material.PINK_DYE, "<color:#ffa95e>Gradient: <white>" + pretty(s.gradient()),
                "<color:#ffcf9e>Click to pick a gradient"), p -> openPicker(p, draft, gradients, "Pick a gradient",
                (st, key) -> new Style(st.name(), st.icon(), st.bold(), key), Style::gradient));

        menu.button(27, Icons.named(Material.ARROW, "<color:#ffcf9e>Back"), this::openMain);
        if (editing) {
            menu.button(35, Icons.named(Material.EMERALD, "<color:#6fdc8c>Save" + (editPrice > 0 ? " for " + Money.format(editPrice) : ""),
                    "<color:#ececec>Updates the tag you're wearing."), p -> save(p, draft));
        } else {
            menu.button(35, Icons.named(Material.EMERALD, "<color:#6fdc8c>Buy for " + Money.format(price),
                    "<color:#ececec>You get it as a name tag item.", "<color:#ececec>Right-click it to wear it."), p -> buy(p, s));
        }
        menu.open(player);
    }

    private void buy(Player player, Style style) {
        if (empty(style)) {
            player.sendRichMessage("<color:#ff6e6e>Pick at least one: a name, an icon, bold or a gradient.");
            return;
        }
        if (!store.buy(player.getUniqueId(), style, price)) {
            player.sendRichMessage("<color:#ff6e6e>A tag costs " + Money.format(price) + ".");
            return;
        }
        Inventories.give(player, item(style), 1);
        player.closeInventory();
        player.sendRichMessage("<color:#6fdc8c>Bought a tag. Right-click it to wear it.");
    }

    private void save(Player player, Draft draft) {
        if (draft.style().equals(draft.editing())) {
            player.sendRichMessage("<color:#b5b5b5>Nothing changed.");
            return;
        }
        if (empty(draft.style())) {
            player.sendRichMessage("<color:#ff6e6e>Keep at least one: a name, an icon, bold or a gradient. <color:#b5b5b5>To remove the tag, take it off.");
            return;
        }
        if (!draft.editing().equals(store.worn(player.getUniqueId()))) {
            player.sendRichMessage("<color:#ff6e6e>You're no longer wearing that tag.");
            openMain(player);
            return;
        }
        if (!store.restyle(player.getUniqueId(), draft.editing(), draft.style(), editPrice)) {
            player.sendRichMessage("<color:#ff6e6e>Editing a tag costs " + Money.format(editPrice) + ".");
            return;
        }
        apply(player);
        player.closeInventory();
        player.sendRichMessage("<color:#6fdc8c>Saved. You're now wearing <tag>", Placeholder.component("tag", name(player)));
    }

    /** One option per config key plus "None"; each shows the draft with that option applied. */
    private void openPicker(Player player, Draft draft, List<String> keys, String title,
                            BiFunction<Style, String, Style> with, java.util.function.Function<Style, String> current) {
        List<String> shown = keys.subList(0, Math.min(keys.size(), 44)); // shortcut: 44 options fit one page, page it if tags.yml grows past that
        int rows = Math.min(6, (shown.size() + 1 + 8) / 9 + 1);
        Menu menu = new Menu(rows, title);
        for (int i = -1; i < shown.size(); i++) {
            String key = i < 0 ? null : shown.get(i);
            Style option = with.apply(draft.style(), key);
            ItemStack icon = Icons.named(key == null ? Material.BARRIER : Material.NAME_TAG, "",
                    "<color:#b5b5b5>" + pretty(key), "<color:#ffcf9e>Click to pick");
            boolean picked = java.util.Objects.equals(key, current.apply(draft.style()));
            icon.editMeta(meta -> {
                meta.displayName(preview(option, player.getName()));
                if (picked) meta.setEnchantmentGlintOverride(true);
            });
            menu.button(i + 1, icon, p -> openDesigner(p, new Draft(option, draft.editing())));
        }
        menu.button((rows - 1) * 9, Icons.named(Material.ARROW, "<color:#ffcf9e>Back"), p -> openDesigner(p, draft));
        menu.open(player);
    }

    private static String escape(String s) {
        return MiniMessage.miniMessage().escapeTags(s);
    }
}
