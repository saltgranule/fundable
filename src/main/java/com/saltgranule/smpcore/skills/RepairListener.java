package com.saltgranule.smpcore.skills;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** Repair (right-click an iron block) and Salvage (a gold block), mcMMO style. Numbers from skills.yml. */
public final class RepairListener implements Listener {

    /** What an item salvages into. */
    private record Yield(Material material, int count) { }

    // the base materials gear is made of; planks and cobblestone stand in for their whole families
    private static final List<Material> MATERIALS = List.of(Material.DIAMOND, Material.IRON_INGOT, Material.GOLD_INGOT, Material.COPPER_INGOT,
            Material.LEATHER, Material.COBBLESTONE, Material.OAK_PLANKS, Material.TURTLE_SCUTE, Material.ARMADILLO_SCUTE);

    private final SkillService skills;
    private final NamespacedKey kitKey;
    private final Material repairStation;
    private final Material salvageStation;
    private final Map<Material, Yield> yields = new EnumMap<>(Material.class); // filled as items are salvaged

    public RepairListener(JavaPlugin plugin, SkillService skills) {
        this.skills = skills;
        this.kitKey = new NamespacedKey(plugin, "kit");
        this.repairStation = Material.matchMaterial(skills.config().getString("repair.station", "IRON_BLOCK"));
        this.salvageStation = Material.matchMaterial(skills.config().getString("salvage.station", "GOLD_BLOCK"));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onStation(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND || event.getPlayer().isSneaking()) return;
        Material block = event.getClickedBlock().getType();
        if (block != repairStation && block != salvageStation) return;
        Player player = event.getPlayer();
        ItemStack item = player.getInventory().getItemInMainHand();
        if (item.isEmpty()) return;
        event.setCancelled(true); // the click was for the station, not for placing or using the item
        if (block == repairStation) repair(player, item);
        else salvage(player, item);
    }

    private void repair(Player player, ItemStack item) {
        if (!(item.getItemMeta() instanceof Damageable meta) || meta.getDamage() <= 0) {
            player.sendActionBar(SkillService.text("<color:#ff6e6e>Hold a damaged tool, weapon or armour piece to repair it."));
            return;
        }
        ItemStack material = null;
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (stack != null && stack != item && stack.isSimilar(ItemStack.of(stack.getType())) && item.isRepairableBy(stack)) {
                material = stack;
                break;
            }
        }
        if (material == null) {
            player.sendActionBar(SkillService.text("<color:#ff6e6e>You need its repair material in your inventory."));
            return;
        }
        int max = meta.hasMaxDamage() ? meta.getMaxDamage() : item.getType().getMaxDurability();
        double share = skills.setting(Skill.REPAIR, "base-share") + skills.scaled(player, Skill.REPAIR, "max-mastery");
        boolean superRepair = skills.buildUp(player, Skill.REPAIR, "max-super-repair-chance") > 0;
        int restored = RepairMath.repaired(meta.getDamage(), max, share, superRepair);
        material.setAmount(material.getAmount() - 1);
        meta.setDamage(meta.getDamage() - restored);
        item.setItemMeta(meta);
        String weakened = arcaneForging(player, item);
        skills.give(player, Skill.REPAIR, restored * skills.setting(Skill.REPAIR, "xp-per-durability"));
        player.playSound(player.getLocation(), Sound.BLOCK_ANVIL_USE, 0.6f, 1.2f);
        player.sendActionBar(SkillService.text((superRepair ? "<color:#ffa95e>Super Repair! " : "") + "<color:#ececec>Repaired <white>" + restored
                + "</white> durability" + (weakened == null ? "." : ". <color:#ff6e6e>Arcane Forging: " + weakened + " weakened.")));
    }

    /** Arcane Forging: an enchanted item may lose a level of one enchantment per repair, less often as Repair grows. Returns its name, or null. */
    private String arcaneForging(Player player, ItemStack item) {
        var enchants = new ArrayList<>(item.getEnchantments().entrySet());
        if (enchants.isEmpty()) return null;
        double base = skills.setting(Skill.REPAIR, "arcane-forging-chance");
        double chance = base - (base - skills.setting(Skill.REPAIR, "arcane-forging-min-chance")) * skills.progress(player, Skill.REPAIR);
        if (skills.buildUp(player, "repair.arcane-forging", chance) == 0) return null;
        var pick = enchants.get(ThreadLocalRandom.current().nextInt(enchants.size()));
        Enchantment enchantment = pick.getKey();
        item.removeEnchantment(enchantment);
        if (pick.getValue() > 1) item.addUnsafeEnchantment(enchantment, pick.getValue() - 1); // unsafe: kit pieces go past vanilla caps
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(enchantment.description());
    }

    private void salvage(Player player, ItemStack item) {
        var meta = item.getItemMeta();
        if (meta == null || !item.getEnchantments().isEmpty() || meta instanceof EnchantmentStorageMeta || meta.hasCustomName()
                || meta.getPersistentDataContainer().has(kitKey)) {
            player.sendActionBar(SkillService.text("<color:#ff6e6e>Only plain gear can be salvaged: not enchanted, renamed or kit gear."));
            return;
        }
        Yield yield = yields.computeIfAbsent(item.getType(), this::yieldOf);
        if (yield.count() == 0) {
            player.sendActionBar(SkillService.text("<color:#ff6e6e>That can't be salvaged."));
            return;
        }
        int damage = meta instanceof Damageable d ? d.getDamage() : 0;
        int max = meta instanceof Damageable d && d.hasMaxDamage() ? d.getMaxDamage() : item.getType().getMaxDurability();
        double share = skills.setting(Skill.SALVAGE, "base-share") + skills.scaled(player, Skill.SALVAGE, "max-advanced");
        int amount = RepairMath.salvaged(yield.count(), damage, max, share);
        if (amount == 0) {
            player.sendActionBar(SkillService.text("<color:#ff6e6e>Too worn to salvage anything. Repair it first."));
            return;
        }
        item.setAmount(item.getAmount() - 1);
        player.getInventory().addItem(ItemStack.of(yield.material(), amount)).values()
                .forEach(left -> player.getWorld().dropItemNaturally(player.getLocation(), left));
        skills.give(player, Skill.SALVAGE, amount * skills.setting(Skill.SALVAGE, "xp-per-material"));
        player.playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 0.6f, 1f);
        player.sendActionBar(SkillService.text("<color:#ececec>Salvaged <white><amount>x <material>",
                Placeholder.unparsed("amount", String.valueOf(amount)), Placeholder.component("material", ItemStack.of(yield.material()).effectiveName())));
    }

    /** The material an item is repaired with, and how many of it its crafting recipe uses (0: not salvageable). */
    private Yield yieldOf(Material type) {
        ItemStack item = ItemStack.of(type);
        if (item.isRepairableBy(ItemStack.of(Material.NETHERITE_INGOT))) {
            return new Yield(Material.NETHERITE_SCRAP, (int) skills.setting(Skill.SALVAGE, "netherite-scrap"));
        }
        for (Material material : MATERIALS) {
            ItemStack probe = ItemStack.of(material);
            if (!item.isRepairableBy(probe)) continue;
            for (Recipe recipe : Bukkit.getRecipesFor(item)) {
                int count = 0;
                if (recipe instanceof ShapedRecipe shaped) {
                    for (String row : shaped.getShape()) for (char c : row.toCharArray()) {
                        var choice = shaped.getChoiceMap().get(c);
                        if (choice != null && choice.test(probe)) count++;
                    }
                } else if (recipe instanceof ShapelessRecipe shapeless) {
                    for (var choice : shapeless.getChoiceList()) if (choice.test(probe)) count++;
                }
                if (count > 0) return new Yield(material, count);
            }
        }
        return new Yield(Material.AIR, 0);
    }
}
