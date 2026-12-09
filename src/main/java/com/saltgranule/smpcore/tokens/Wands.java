package com.saltgranule.smpcore.tokens;

import com.saltgranule.smpcore.shop.SellService;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Barrel;
import org.bukkit.block.Chest;
import org.bukkit.block.Container;
import org.bukkit.block.ShulkerBox;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Sell, condense and smelt wands: right-click a chest, barrel or shulker box. Runs at HIGHEST and skips clicks
 * that claims or chest shops denied, so a wand only works on containers the player could open.
 * Condense and smelt only touch plain stacks (no names, enchantments or damage), so named or kit gear is never changed.
 */
public final class Wands implements Listener {

    private final JavaPlugin plugin;
    private final TokenItems items;
    private final SellService sell;
    private final Map<Material, Material> condense = new EnumMap<>(Material.class); // 9 of the key make 1 of the value
    private final Map<Material, Material> smelt = new EnumMap<>(Material.class);

    public Wands(JavaPlugin plugin, TokenItems items, SellService sell) {
        this.plugin = plugin;
        this.items = items;
        this.sell = sell;
        // Recipe choices come in several kinds (materials, item types, tags), so items are tested against them.
        List<Material> itemTypes = java.util.Arrays.stream(Material.values()).filter(m -> m.isItem() && !m.isAir() && !m.isLegacy()).toList();
        var it = Bukkit.recipeIterator();
        while (it.hasNext()) {
            switch (it.next()) {
                case ShapedRecipe r when r.getResult().getAmount() == 1 && r.getShape().length == 3
                        && java.util.Arrays.stream(r.getShape()).allMatch(row -> row.length() == 3 && row.indexOf(' ') < 0) -> {
                    // a full 3x3 of one item, like 9 iron ingots into an iron block
                    List<RecipeChoice> cells = java.util.Arrays.stream(r.getShape()).flatMap(row -> row.chars().mapToObj(ch -> r.getChoiceMap().get((char) ch))).toList();
                    if (cells.contains(null)) continue;
                    List<Material> fits = itemTypes.stream().filter(m -> cells.stream().allMatch(c -> c.test(ItemStack.of(m)))).toList();
                    if (fits.size() == 1) condense.putIfAbsent(fits.getFirst(), r.getResult().getType());
                }
                case FurnaceRecipe r -> {
                    for (Material m : itemTypes) if (r.getInputChoice().test(ItemStack.of(m))) smelt.putIfAbsent(m, r.getResult().getType());
                }
                default -> { }
            }
        }
        plugin.getLogger().info("Wands: " + condense.size() + " items condense, " + smelt.size() + " smelt");
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onUse(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND || event.getClickedBlock() == null) return;
        Player player = event.getPlayer();
        ItemStack wand = player.getInventory().getItemInMainHand();
        String id = items.type(wand);
        if (id == null || id.equals(TokenItems.FLY)) return;
        if (!(event.getClickedBlock().getState() instanceof Container box) || !(box instanceof Chest || box instanceof Barrel || box instanceof ShulkerBox)) return;
        if (event.useInteractedBlock() == Event.Result.DENY) return; // claims or a chest shop already said no
        event.setCancelled(true);

        boolean worked = switch (id) {
            case "sell" -> sell.sell(player, box.getInventory(), 0, box.getInventory().getSize() - 1).items() > 0;
            case "condense" -> transform(player, box, true);
            case "smelt" -> transform(player, box, false);
            default -> false;
        };
        if (!worked) return;
        if (!items.useOnce(wand)) {
            player.getInventory().setItemInMainHand(null);
            player.playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 1, 1);
            player.sendRichMessage("<color:#ececec>Your wand ran out of uses.");
        } else {
            player.playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1, 1.2f);
        }
    }

    /** Condenses or smelts on a copy of the container, then saves it only if everything fit. */
    private boolean transform(Player player, Container box, boolean condensing) {
        ItemStack[] slots = box.getInventory().getStorageContents();
        for (int i = 0; i < slots.length; i++) if (slots[i] != null) slots[i] = slots[i].clone();
        int changed = 0;
        if (condensing) {
            Map<Material, Integer> counts = new EnumMap<>(Material.class);
            for (ItemStack s : slots) if (plain(s) && condense.containsKey(s.getType())) counts.merge(s.getType(), s.getAmount(), Integer::sum);
            for (var e : counts.entrySet()) {
                int blocks = e.getValue() / 9;
                if (blocks == 0) continue;
                remove(slots, e.getKey(), blocks * 9);
                if (!add(slots, ItemStack.of(condense.get(e.getKey()), blocks))) {
                    player.sendRichMessage("<color:#ff6e6e>Not enough room in there to condense.");
                    return false;
                }
                changed += blocks * 9;
            }
        } else {
            for (int i = 0; i < slots.length; i++) {
                ItemStack s = slots[i];
                Material out = plain(s) ? smelt.get(s.getType()) : null;
                if (out == null || s.getAmount() > out.getMaxStackSize()) continue;
                slots[i] = ItemStack.of(out, s.getAmount());
                changed += s.getAmount();
            }
        }
        if (changed == 0) {
            player.sendRichMessage("<color:#ff6e6e>Nothing in there to " + (condensing ? "condense." : "smelt."));
            return false;
        }
        box.getInventory().setStorageContents(slots);
        plugin.getLogger().info(player.getName() + (condensing ? " condensed " : " smelted ") + changed + " items at " + box.getLocation().toVector());
        player.sendRichMessage("<color:#6fdc8c>" + (condensing ? "Condensed " : "Smelted ") + "<white>" + changed + "</white> items.");
        return true;
    }

    /** A stack with nothing special about it: no name, enchantments, damage or other data, and not gear. */
    private static boolean plain(ItemStack s) {
        return s != null && !s.isEmpty() && s.getType().getMaxDurability() == 0 && s.isSimilar(ItemStack.of(s.getType()));
    }

    private static void remove(ItemStack[] slots, Material type, int amount) {
        for (int i = 0; i < slots.length && amount > 0; i++) {
            if (!plain(slots[i]) || slots[i].getType() != type) continue;
            int take = Math.min(amount, slots[i].getAmount());
            amount -= take;
            slots[i] = slots[i].getAmount() == take ? null : slots[i].asQuantity(slots[i].getAmount() - take);
        }
    }

    /** Adds to matching stacks first, then empty slots. Returns false if it didn't all fit. */
    private static boolean add(ItemStack[] slots, ItemStack item) {
        int left = item.getAmount(), max = item.getMaxStackSize();
        for (int i = 0; i < slots.length && left > 0; i++) {
            if (slots[i] == null || !slots[i].isSimilar(item) || slots[i].getAmount() >= max) continue;
            int put = Math.min(left, max - slots[i].getAmount());
            slots[i] = slots[i].asQuantity(slots[i].getAmount() + put);
            left -= put;
        }
        for (int i = 0; i < slots.length && left > 0; i++) {
            if (slots[i] != null && !slots[i].isEmpty()) continue;
            int put = Math.min(left, max);
            slots[i] = item.asQuantity(put);
            left -= put;
        }
        return left == 0;
    }
}
