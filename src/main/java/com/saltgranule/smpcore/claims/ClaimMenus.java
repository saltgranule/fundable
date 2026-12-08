package com.saltgranule.smpcore.claims;

import com.saltgranule.smpcore.claims.ClaimStore.Claim;
import com.saltgranule.smpcore.claims.ClaimStore.Flag;
import com.saltgranule.smpcore.claims.ClaimStore.Perm;
import com.saltgranule.smpcore.claims.ClaimStore.Pos;
import com.saltgranule.smpcore.claims.ClaimStore.Role;
import com.saltgranule.smpcore.economy.Money;
import com.saltgranule.smpcore.gui.Icons;
import com.saltgranule.smpcore.gui.Menu;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/** The /claim chunk map, the claims list, claim settings and members. Every click re-checks ownership. */
public final class ClaimMenus implements Listener {

    /** Claim colours, in dye-wheel order: pastel versions of each dye so names stay readable on the dark sidebar. */
    static final Map<Material, Integer> DYES = dyes(
            Material.WHITE_DYE, 0xffffff, Material.LIGHT_GRAY_DYE, 0xdedede, Material.GRAY_DYE, 0xb8b8b8, Material.BLACK_DYE, 0x8a8a8a,
            Material.BROWN_DYE, 0xc9a27e, Material.RED_DYE, 0xff8a8a, Material.ORANGE_DYE, 0xffb37a, Material.YELLOW_DYE, 0xffe680,
            Material.LIME_DYE, 0xb5f07a, Material.GREEN_DYE, 0x8fcf8f, Material.CYAN_DYE, 0x7fd6d6, Material.LIGHT_BLUE_DYE, 0x9fd4ff,
            Material.BLUE_DYE, 0x8fa8ff, Material.PURPLE_DYE, 0xc49bff, Material.MAGENTA_DYE, 0xf59cf0, Material.PINK_DYE, 0xffb3d1);

    private static Map<Material, Integer> dyes(Object... pairs) {
        var map = new java.util.LinkedHashMap<Material, Integer>();
        for (int i = 0; i < pairs.length; i += 2) map.put((Material) pairs[i], (Integer) pairs[i + 1]);
        return java.util.Collections.unmodifiableMap(map);
    }

    private static String hex(int rgb) {
        return String.format("#%06x", rgb);
    }


    /** Letters, numbers, spaces and a little punctuation; no < or >, since names go straight into MiniMessage text. */
    static final Pattern NAME = Pattern.compile("[A-Za-z0-9 _!?.'&+-]{1,20}");

    private static final Map<Perm, Material> PERM_ICONS = Map.of(Perm.BREAK, Material.CRACKED_STONE_BRICKS, Perm.PLACE, Material.BRICKS,
            Perm.CONTAINERS, Material.CHEST, Perm.DOORS, Material.OAK_DOOR, Perm.REDSTONE, Material.STONE_BUTTON,
            Perm.STATIONS, Material.CRAFTING_TABLE, Perm.ANIMALS, Material.WHEAT, Perm.SPAWNER_MOBS, Material.SPAWNER, Perm.HOMES, Material.RED_BED);
    private static final Map<Perm, String> PERM_NAMES = Map.of(Perm.BREAK, "Break blocks", Perm.PLACE, "Place blocks",
            Perm.CONTAINERS, "Open containers", Perm.DOORS, "Doors and gates", Perm.REDSTONE, "Buttons, levers and plates",
            Perm.STATIONS, "Crafting stations", Perm.ANIMALS, "Hurt animals", Perm.SPAWNER_MOBS, "Kill spawner mobs", Perm.HOMES, "Set homes and warps");
    private static final Map<Flag, Material> FLAG_ICONS = Map.of(Flag.PVP, Material.BOW, Flag.EXPLOSIONS, Material.TNT,
            Flag.FIRE, Material.FLINT_AND_STEEL, Flag.MOB_GRIEFING, Material.ZOMBIE_HEAD);
    private static final Map<Flag, String[]> FLAG_TEXT = Map.of(Flag.PVP, new String[]{"PvP", "Players can hurt each other here."},
            Flag.EXPLOSIONS, new String[]{"Explosions", "TNT and creepers break blocks here."},
            Flag.FIRE, new String[]{"Fire spread", "Fire spreads and burns blocks here."},
            Flag.MOB_GRIEFING, new String[]{"Mob griefing", "Endermen take blocks and zombies break doors."});

    private final Plugin plugin;
    private final ClaimStore store;
    private final ClaimBorders borders;
    private final int spawnRadius;
    private final Map<UUID, Claim> renaming = new ConcurrentHashMap<>(); // read on the async chat thread

    public ClaimMenus(Plugin plugin, ClaimStore store, ClaimBorders borders, int spawnRadius) {
        this.plugin = plugin;
        this.store = store;
        this.borders = borders;
        this.spawnRadius = spawnRadius;
    }

    // ---- actions (also used by /claim subcommands) ----

    boolean nearSpawn(Pos pos) {
        var spawn = Bukkit.getWorlds().getFirst().getSpawnLocation();
        return pos.world().equals(spawn.getWorld().getName())
                && Math.max(Math.abs(pos.x() - (spawn.getBlockX() >> 4)), Math.abs(pos.z() - (spawn.getBlockZ() >> 4))) < spawnRadius;
    }

    void claim(Player player, Pos pos) {
        if (nearSpawn(pos)) {
            player.sendRichMessage("<color:#ff6e6e>You can't claim this close to spawn.");
            return;
        }
        UUID id = player.getUniqueId();
        String message = switch (store.claim(id, pos)) {
            case CLAIMED -> "<color:#6fdc8c>Claimed a chunk as <white>" + store.at(pos).name + "</white>.";
            case EXTENDED -> "<color:#6fdc8c>Added a chunk to <white>" + store.at(pos).name + "</white>.";
            case TAKEN -> store.at(pos).owner.equals(id) ? "<color:#ff6e6e>You already own this chunk." : "<color:#ff6e6e>This chunk is already claimed.";
            case NO_CHUNKS -> "<color:#ff6e6e>You have no chunks left. Buy one in /claim or unclaim one first.";
            case MAX_CLAIMS -> "<color:#ff6e6e>You already have " + store.claims(id).size() + " claims. New chunks must touch one of them.";
            case TOO_CLOSE -> "<color:#ff6e6e>Too close to someone else's claim.";
            default -> throw new IllegalStateException();
        };
        player.sendRichMessage(message + " <color:#b5b5b5>(" + store.chunksLeft(id) + " chunks left)");
    }

    void unclaim(Player player, Pos pos) {
        UUID id = player.getUniqueId();
        Claim claim = store.at(pos);
        String message = switch (store.unclaim(id, pos)) {
            case NOT_YOURS -> "<color:#ff6e6e>You don't own this chunk.";
            case SPLITS -> "<color:#ff6e6e>Unclaiming this chunk would split <white>" + claim.name + "</white> in two.";
            case UNCLAIMED -> "<color:#6fdc8c>Unclaimed a chunk.";
            case REMOVED -> "<color:#6fdc8c>Unclaimed a chunk. <white>" + claim.name + "</white> is gone.";
            default -> throw new IllegalStateException();
        };
        player.sendRichMessage(message + " <color:#b5b5b5>(" + store.chunksLeft(id) + " chunks left)");
    }

    /** Adds or removes a member; the owner check happens here. */
    void member(Player owner, Claim claim, OfflinePlayer target, boolean add) {
        if (!owns(owner, claim)) return;
        if (!store.setMember(claim, target.getUniqueId(), add)) {
            owner.sendRichMessage("<color:#ff6e6e><name> " + (add ? "is already a member" : "isn't a member") + " of " + claim.name + ".",
                    Placeholder.unparsed("name", String.valueOf(target.getName())));
            return;
        }
        owner.sendRichMessage("<color:#6fdc8c>" + (add ? "Added <white><name></white> to " : "Removed <white><name></white> from ") + claim.name + ".",
                Placeholder.unparsed("name", String.valueOf(target.getName())));
        if (target.getPlayer() != null) {
            target.getPlayer().sendRichMessage("<color:#ececec>" + (add ? "You're now a member of " : "You're no longer a member of ")
                    + "<white><owner></white>'s " + claim.name + ".", Placeholder.unparsed("owner", owner.getName()));
        }
    }

    /** The owner's name, or "Server" for spawn. */
    static String ownerName(Claim claim) {
        if (claim.owner.equals(ClaimStore.SERVER)) return "Server";
        String name = Bukkit.getOfflinePlayer(claim.owner).getName();
        return name == null ? "?" : name;
    }

    private boolean owns(Player player, Claim claim) {
        // Admins can manage any claim, including the server's spawn claim.
        if (store.exists(claim) && (claim.owner.equals(player.getUniqueId()) || player.hasPermission("smpcore.claims.admin"))) return true;
        player.sendRichMessage("<color:#ff6e6e>That claim isn't yours any more.");
        player.closeInventory();
        return false;
    }

    // ---- chunk map ----

    public void map(Player player) {
        var menu = new Menu(6, "Claims");
        var center = player.getChunk();
        String world = center.getWorld().getName();
        for (int row = 0; row < 5; row++) {
            for (int col = 0; col < 9; col++) {
                Pos pos = new Pos(world, center.getX() + col - 4, center.getZ() + row - 2);
                menu.button(row * 9 + col, chunkIcon(player, pos, col == 4 && row == 2), p -> clickChunk(p, pos));
            }
        }
        for (int slot = 45; slot < 54; slot++) menu.button(slot, Icons.filler(), null);
        UUID id = player.getUniqueId();
        menu.button(45, Icons.named(Material.GRASS_BLOCK, "<color:#ffcf9e>Your claims",
                "<color:#ececec>Settings, permissions and members", "<color:#ececec>for each of your claims.", "", "<color:#ffcf9e>Click to open"), this::claims);
        menu.button(48, Icons.named(Material.MAP, "<color:#ffa95e>Chunks",
                "<color:#ececec>Chunks left: <white>" + store.chunksLeft(id), "<color:#ececec>Claims: <white>" + store.claims(id).size(),
                "", "<color:#b5b5b5>All your claims share these chunks.", "<color:#b5b5b5>Unclaiming gives the chunk back."), null);
        menu.button(49, Icons.named(Material.EMERALD, "<color:#ffcf9e>Buy a chunk",
                "<color:#ececec>Price: <color:#ffa95e>" + Money.format(store.price(id)), "<color:#b5b5b5>Each extra chunk costs a bit more.",
                "", "<color:#ffcf9e>Click to buy"), p -> {
            switch (store.buy(p.getUniqueId())) {
                case BOUGHT -> p.sendRichMessage("<color:#6fdc8c>Bought a chunk. <color:#b5b5b5>(" + store.chunksLeft(p.getUniqueId()) + " chunks left)");
                default -> p.sendRichMessage("<color:#ff6e6e>You need " + Money.format(store.price(p.getUniqueId())) + " to buy a chunk.");
            }
            map(p);
        });
        boolean on = borders.showing(player);
        menu.button(50, Icons.named(Material.GLOWSTONE_DUST, "<color:#ffcf9e>Show borders",
                "<color:#ececec>Outlines nearby claims with particles", "<color:#ececec>until you turn it off.",
                "<color:#ececec>Now: " + (on ? "<color:#6fdc8c>On" : "<color:#ff6e6e>Off"), "", "<color:#ffcf9e>Click to turn " + (on ? "off" : "on")), p -> {
            p.closeInventory();
            borders.show(p);
        });
        menu.button(53, Icons.named(Material.BOOK, "<color:#ffa95e>Key",
                "<color:#6fdc8c>Green<color:#ececec>: your land", "<color:#ffa95e>Orange<color:#ececec>: you're a member",
                "<color:#ff6e6e>Red<color:#ececec>: someone else's land", "<color:#b5b5b5>Gray: the wild", "", "<color:#b5b5b5>North is up."), null);
        menu.open(player);
    }

    private ItemStack chunkIcon(Player player, Pos pos, boolean here) {
        Claim claim = store.at(pos);
        String coords = "<color:#b5b5b5>Blocks " + pos.x() * 16 + ", " + pos.z() * 16 + (here ? " (you are here)" : "");
        ItemStack icon;
        if (claim == null) {
            icon = nearSpawn(pos)
                    ? Icons.named(Material.LIGHT_GRAY_STAINED_GLASS_PANE, "<color:#ececec>Spawn", coords, "", "<color:#b5b5b5>Can't be claimed.")
                    : Icons.named(Material.LIGHT_GRAY_STAINED_GLASS_PANE, "<color:#ececec>Wild", coords, "", "<color:#ffcf9e>Click to claim");
        } else {
            Role role = store.role(claim, player.getUniqueId());
            String owner = ownerName(claim);
            icon = switch (role) {
                case OWNER -> Icons.named(Material.LIME_STAINED_GLASS_PANE, "<color:#ffffff>" + claim.name, coords, "",
                        "<color:#ffcf9e>Click to unclaim");
                case MEMBER -> Icons.named(Material.ORANGE_STAINED_GLASS_PANE, "<color:#ffffff>" + owner + "'s " + claim.name, coords, "",
                        "<color:#ececec>You're a member here.");
                case VISITOR -> Icons.named(Material.RED_STAINED_GLASS_PANE, "<color:#ffffff>" + owner + "'s " + claim.name, coords);
            };
        }
        if (here) icon.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
        return icon;
    }

    private void clickChunk(Player player, Pos pos) {
        var now = player.getChunk();
        // The map was drawn around where the player stood; ignore clicks if they've since moved far or changed world.
        if (!now.getWorld().getName().equals(pos.world()) || Math.abs(now.getX() - pos.x()) > 6 || Math.abs(now.getZ() - pos.z()) > 6) {
            map(player);
            return;
        }
        Claim claim = store.at(pos);
        if (claim == null) claim(player, pos);
        else if (claim.owner.equals(player.getUniqueId())) unclaim(player, pos);
        map(player);
    }

    // ---- claims list ----

    public void claims(Player player) {
        var menu = new Menu(3, "Your claims");
        for (int slot = 0; slot < 27; slot++) menu.button(slot, Icons.filler(), null);
        List<Claim> mine = store.claims(player.getUniqueId());
        int[] slots = {11, 13, 15};
        for (int i = 0; i < slots.length; i++) {
            if (i >= mine.size()) {
                menu.button(slots[i], Icons.named(Material.LIGHT_GRAY_STAINED_GLASS_PANE, "<color:#ececec>Empty claim slot",
                        "<color:#b5b5b5>Claim a chunk that doesn't touch", "<color:#b5b5b5>your other claims to start one."), null);
                continue;
            }
            Claim claim = mine.get(i);
            Pos any = store.chunks(claim).iterator().next();
            menu.button(slots[i], Icons.named(Material.GRASS_BLOCK, "<color:#ffa95e>" + claim.name,
                    "<color:#ececec>Chunks: <white>" + store.size(claim), "<color:#ececec>Members: <white>" + store.members(claim).size(),
                    "<color:#ececec>Near: <white>" + (any.x() * 16 + 8) + ", " + (any.z() * 16 + 8) + " <color:#b5b5b5>(" + any.world() + ")",
                    "", "<color:#ffcf9e>Click for settings"), p -> settings(p, claim));
        }
        menu.button(18, Icons.named(Material.ARROW, "<color:#ffcf9e>Back"), this::map);
        menu.open(player);
    }

    // ---- settings ----

    void settings(Player player, Claim claim) {
        if (!owns(player, claim)) return;
        var menu = new Menu(6, claim.name + " settings");
        for (int slot = 0; slot < 54; slot++) menu.button(slot, Icons.filler(), null);
        menu.button(4, Icons.named(Material.ORANGE_STAINED_GLASS_PANE, "<color:#ffa95e>Members can...",
                "<color:#b5b5b5>Players you've added to this claim."), null);
        menu.button(22, Icons.named(Material.LIGHT_GRAY_STAINED_GLASS_PANE, "<color:#ffa95e>Visitors can...",
                "<color:#b5b5b5>Everyone else. Turn on Kill spawner mobs", "<color:#b5b5b5>and Buttons to open a public farm."), null);
        Perm[] perms = Perm.values();
        for (int i = 0; i < perms.length; i++) {
            menu.button(9 + i, permIcon(claim, Role.MEMBER, perms[i]), toggle(claim, Role.MEMBER, perms[i]));
            menu.button(27 + i, permIcon(claim, Role.VISITOR, perms[i]), toggle(claim, Role.VISITOR, perms[i]));
        }
        int[] flagSlots = {37, 39, 41, 43};
        for (Flag flag : Flag.values()) {
            boolean on = store.has(claim, flag);
            String[] text = FLAG_TEXT.get(flag);
            menu.button(flagSlots[flag.ordinal()], Icons.named(FLAG_ICONS.get(flag), (on ? "<color:#6fdc8c>" : "<color:#ff6e6e>") + text[0],
                    "<color:#ececec>" + text[1], "<color:#ececec>Now: " + (on ? "<color:#6fdc8c>On" : "<color:#ff6e6e>Off"), "", "<color:#ffcf9e>Click to toggle"), p -> {
                if (!owns(p, claim)) return;
                store.toggleFlag(claim, flag);
                settings(p, claim);
            });
        }
        menu.button(45, Icons.named(Material.ARROW, "<color:#ffcf9e>Back"), this::claims);
        menu.button(47, Icons.named(Material.NAME_TAG, "<color:#ffcf9e>Rename",
                "<color:#ececec>Now: <white>" + claim.name, "", "<color:#ffcf9e>Click, then type the name in chat"), p -> {
            if (!owns(p, claim)) return;
            p.closeInventory();
            renaming.put(p.getUniqueId(), claim);
            p.sendRichMessage("<color:#ececec>Type a new name for <white>" + claim.name + "</white> in chat, or <white>cancel</white>.");
        });
        menu.button(49, Icons.named(Material.PLAYER_HEAD, "<color:#ffcf9e>Members",
                "<color:#ececec>Members: <white>" + store.members(claim).size(), "", "<color:#ffcf9e>Click to add or remove"), p -> members(p, claim));
        Material dye = DYES.entrySet().stream().filter(e -> e.getValue() == claim.color).map(Map.Entry::getKey).findFirst().orElse(Material.WHITE_DYE);
        menu.button(51, Icons.named(dye, "<color:#ffcf9e>Colour",
                "<color:#ececec>Now: " + (claim.color < 0 ? "<white>None" : "<color:" + hex(claim.color) + ">" + claim.name),
                "<color:#b5b5b5>Shown on the scoreboard and tab list", "<color:#b5b5b5>while players are in this claim.", "", "<color:#ffcf9e>Click to choose"), p -> colors(p, claim));
        menu.open(player);
    }

    private void colors(Player player, Claim claim) {
        if (!owns(player, claim)) return;
        var menu = new Menu(3, claim.name + " colour");
        int i = 0;
        for (var e : DYES.entrySet()) {
            int rgb = e.getValue();
            int slot = i < 8 ? i : i + 1; // two rows of 8
            i++;
            menu.button(slot, Icons.named(e.getKey(), "<color:" + hex(rgb) + "><bold>" + claim.name,
                    rgb == claim.color ? "<color:#6fdc8c>Current colour" : "<color:#ffcf9e>Click to use"), p -> setColor(p, claim, rgb));
        }
        menu.button(18, Icons.named(Material.ARROW, "<color:#ffcf9e>Back"), p -> settings(p, claim));
        menu.button(22, Icons.named(Material.BARRIER, "<color:#ffcf9e>No colour", "<color:#b5b5b5>Back to plain white"), p -> setColor(p, claim, -1));
        menu.open(player);
    }

    private void setColor(Player player, Claim claim, int rgb) {
        if (!owns(player, claim)) return;
        store.setColor(claim, rgb);
        settings(player, claim);
    }

    private ItemStack permIcon(Claim claim, Role role, Perm perm) {
        boolean on = store.has(claim, role, perm);
        return Icons.named(PERM_ICONS.get(perm), (on ? "<color:#6fdc8c>" : "<color:#ff6e6e>") + PERM_NAMES.get(perm),
                "<color:#ececec>" + (role == Role.MEMBER ? "Members" : "Visitors") + ": " + (on ? "<color:#6fdc8c>Allowed" : "<color:#ff6e6e>Not allowed"),
                "", "<color:#ffcf9e>Click to toggle");
    }

    private java.util.function.Consumer<Player> toggle(Claim claim, Role role, Perm perm) {
        return p -> {
            if (!owns(p, claim)) return;
            store.togglePerm(claim, role, perm);
            settings(p, claim);
        };
    }

    /** Renames a claim the player owns (or any, for admins); false if the name isn't allowed. */
    boolean rename(Player player, Claim claim, String name) {
        if (!owns(player, claim)) return true;
        if (!NAME.matcher(name).matches()) {
            player.sendRichMessage("<color:#ff6e6e>Claim names are 1-20 letters, numbers, spaces or _-!?.'&+");
            return false;
        }
        String old = claim.name;
        store.rename(claim, name);
        player.sendRichMessage("<color:#6fdc8c>Renamed <white>" + old + "</white> to <white>" + name + "</white>.");
        return true;
    }

    @EventHandler
    public void onChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        Claim claim = renaming.remove(player.getUniqueId());
        if (claim == null) return;
        event.setCancelled(true);
        String text = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (text.equalsIgnoreCase("cancel")) player.sendRichMessage("<color:#ececec>Rename cancelled.");
            else if (rename(player, claim, text)) settings(player, claim);
            else renaming.put(player.getUniqueId(), claim); // let them try again
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        renaming.remove(event.getPlayer().getUniqueId());
    }

    // ---- members ----

    private void members(Player player, Claim claim) {
        if (!owns(player, claim)) return;
        var menu = new Menu(6, claim.name + " members");
        int slot = 0;
        for (UUID member : store.members(claim)) {
            if (slot == 45) break;
            OfflinePlayer target = Bukkit.getOfflinePlayer(member);
            menu.button(slot++, head(target, "<color:#ffffff>" + target.getName(), "<color:#ececec>Role: <white>Member", "", "<color:#ffcf9e>Click to remove"), p -> {
                member(p, claim, target, false);
                members(p, claim);
            });
        }
        for (int s = 45; s < 54; s++) menu.button(s, Icons.filler(), null);
        menu.button(45, Icons.named(Material.ARROW, "<color:#ffcf9e>Back"), p -> settings(p, claim));
        menu.button(49, Icons.named(Material.LIME_DYE, "<color:#ffcf9e>Add a member",
                "<color:#ececec>Pick from online players,", "<color:#ececec>or use <white>/claim add <player></white>.", "", "<color:#ffcf9e>Click to pick"), p -> addMember(p, claim));
        menu.open(player);
    }

    private void addMember(Player player, Claim claim) {
        if (!owns(player, claim)) return;
        var menu = new Menu(6, "Add to " + claim.name);
        int slot = 0;
        var members = store.members(claim);
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (slot == 45) break;
            if (online.equals(player) || members.contains(online.getUniqueId())) continue;
            menu.button(slot++, head(online, "<color:#ffffff>" + online.getName(), "<color:#ffcf9e>Click to add"), p -> {
                member(p, claim, online, true);
                members(p, claim);
            });
        }
        for (int s = 45; s < 54; s++) menu.button(s, Icons.filler(), null);
        menu.button(45, Icons.named(Material.ARROW, "<color:#ffcf9e>Back"), p -> members(p, claim));
        menu.open(player);
    }

    private static ItemStack head(OfflinePlayer player, String name, String... lore) {
        ItemStack head = Icons.named(Material.PLAYER_HEAD, name, lore);
        head.editMeta(SkullMeta.class, meta -> meta.setOwningPlayer(player));
        return head;
    }
}
