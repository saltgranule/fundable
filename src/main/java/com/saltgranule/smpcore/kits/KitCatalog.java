package com.saltgranule.smpcore.kits;

import com.saltgranule.smpcore.economy.Money;
import com.saltgranule.smpcore.gui.Icons;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** kits.yml: the rotation settings and every kit, with its pieces built once as item templates. */
public final class KitCatalog {

    /** A kit as shown and given: its bold gradient name and the items it hands out (copy before giving). */
    public record Entry(KitStore.Kit kit, String name, Material icon, List<ItemStack> pieces) { }

    public final KitStore.Settings settings;
    public final Map<String, Entry> entries = new LinkedHashMap<>();
    public final NamespacedKey kitKey;

    public KitCatalog(JavaPlugin plugin) {
        kitKey = new NamespacedKey(plugin, "kit");
        File file = new File(plugin.getDataFolder(), "kits.yml");
        if (!file.exists()) plugin.saveResource("kits.yml", false);
        var yaml = YamlConfiguration.loadConfiguration(file);
        var tiers = new EnumMap<KitStore.Tier, KitStore.TierSettings>(KitStore.Tier.class);
        for (KitStore.Tier t : KitStore.Tier.values()) {
            var s = yaml.getConfigurationSection("tiers." + t.name().toLowerCase(Locale.ROOT));
            tiers.put(t, new KitStore.TierSettings(s == null ? 0 : s.getInt("weight"), s == null ? 0 : s.getInt("stock")));
        }
        settings = new KitStore.Settings(yaml.getInt("per-day", 4), yaml.getDouble("price-growth", 1.15), tiers);
        var kits = yaml.getConfigurationSection("kits");
        if (kits == null) return;
        for (String id : kits.getKeys(false)) {
            try {
                entries.put(id, entry(id, kits.getConfigurationSection(id)));
            } catch (IllegalArgumentException | NullPointerException e) {
                plugin.getLogger().warning("kits.yml: skipping kit '" + id + "': " + e.getMessage());
            }
        }
    }

    public List<KitStore.Kit> kits() {
        return entries.values().stream().map(Entry::kit).toList();
    }

    private Entry entry(String id, ConfigurationSection c) {
        var tier = KitStore.Tier.valueOf(c.getString("tier", "").toUpperCase(Locale.ROOT));
        var gradient = c.getStringList("gradient");
        if (gradient.size() != 2) throw new IllegalArgumentException("gradient needs two colours");
        String style = "<gradient:" + gradient.get(0) + ":" + gradient.get(1) + ">";
        String name = c.getString("name", id);
        org.bukkit.inventory.meta.trim.ArmorTrim trim = null;
        var t = c.getConfigurationSection("trim");
        if (t != null) {
            var pattern = RegistryAccess.registryAccess().getRegistry(RegistryKey.TRIM_PATTERN).get(Key.key(t.getString("pattern", "").toLowerCase(Locale.ROOT)));
            var material = RegistryAccess.registryAccess().getRegistry(RegistryKey.TRIM_MATERIAL).get(Key.key(t.getString("material", "").toLowerCase(Locale.ROOT)));
            if (pattern == null || material == null) throw new IllegalArgumentException("unknown trim " + t.getString("pattern") + " / " + t.getString("material"));
            trim = new org.bukkit.inventory.meta.trim.ArmorTrim(material, pattern);
        }
        var pieces = new ArrayList<ItemStack>();
        for (var p : c.getMapList("pieces")) pieces.add(piece(id, style, name, p, trim));
        if (pieces.isEmpty()) throw new IllegalArgumentException("no pieces");
        Material icon = Material.matchMaterial(c.getString("icon", ""));
        if (icon == null || !icon.isItem()) throw new IllegalArgumentException("unknown icon " + c.getString("icon"));
        return new Entry(new KitStore.Kit(id, tier, Money.parse(c.getString("price"))), style + name, icon, List.copyOf(pieces));
    }

    private ItemStack piece(String id, String style, String kitName, Map<?, ?> p, org.bukkit.inventory.meta.trim.ArmorTrim trim) {
        Material material = Material.matchMaterial(String.valueOf(p.get("item")));
        if (material == null || !material.isItem()) throw new IllegalArgumentException("unknown item " + p.get("item"));
        int amount = p.get("amount") instanceof Number n ? n.intValue() : 1;
        ItemStack item = ItemStack.of(material, Math.max(1, Math.min(amount, material.getMaxStackSize())));
        var registry = RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT);
        item.editMeta(meta -> {
            meta.customName(Icons.text(style + kitName + " " + itemName(material)).decoration(TextDecoration.BOLD, true));
            if (p.get("enchants") instanceof Map<?, ?> enchants) {
                enchants.forEach((name, level) -> {
                    var enchantment = registry.get(Key.key(String.valueOf(name).toLowerCase(Locale.ROOT)));
                    if (enchantment == null) throw new IllegalArgumentException("unknown enchantment " + name);
                    meta.addEnchant(enchantment, ((Number) level).intValue(), true);
                });
            }
            if (trim != null && meta instanceof org.bukkit.inventory.meta.ArmorMeta armor) armor.setTrim(trim);
            // The tag, not the name, marks kit gear: names can be changed in an anvil.
            meta.getPersistentDataContainer().set(kitKey, PersistentDataType.STRING, id);
        });
        return item;
    }

    private static final Pattern GEAR = Pattern.compile(".*_(HELMET|CHESTPLATE|LEGGINGS|BOOTS|SWORD|PICKAXE|AXE|SHOVEL|HOE)");

    /** NETHERITE_CHESTPLATE is "Chestplate" (every kit is netherite); FISHING_ROD is "Fishing Rod". */
    static String itemName(Material material) {
        var gear = GEAR.matcher(material.name());
        String n = gear.matches() ? gear.group(1) : material.name();
        return Arrays.stream(n.split("_"))
                .map(w -> w.equals("OF") ? "of" : w.charAt(0) + w.substring(1).toLowerCase(Locale.ROOT))
                .collect(Collectors.joining(" "));
    }
}
