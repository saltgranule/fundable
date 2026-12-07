package com.saltgranule.smpcore.spawners;

import com.saltgranule.smpcore.core.Inventories;
import com.saltgranule.smpcore.economy.EconomyService;
import com.saltgranule.smpcore.economy.Money;
import com.saltgranule.smpcore.gui.Icons;
import com.saltgranule.smpcore.gui.Menu;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.logging.Logger;

/** The Spawners page of /shop: mob list → amount → buy. Prices come from spawners.yml. */
public final class SpawnerShop {

    private static final int[] AMOUNTS = {1, 2, 4, 8, 16};

    private final SpawnerItems items;
    private final EconomyService economy;
    private final Consumer<Player> back;
    private final Map<EntityType, Long> prices = new LinkedHashMap<>();

    public SpawnerShop(SpawnerItems items, EconomyService economy, YamlConfiguration cfg, Consumer<Player> back, Logger log) {
        this.items = items;
        this.economy = economy;
        this.back = back;
        var section = cfg.getConfigurationSection("prices");
        if (section != null) for (String key : section.getKeys(false)) {
            try {
                EntityType type = EntityType.valueOf(key.toUpperCase(Locale.ROOT));
                if (type.isSpawnable() && type.isAlive()) prices.put(type, Money.parse(section.getString(key)));
                else log.warning("spawners.yml: " + key + " can't come from a spawner, skipped");
            } catch (IllegalArgumentException e) {
                log.warning("spawners.yml: bad entry " + key + ", skipped");
            }
        }
    }

    public void open(Player player) {
        Menu menu = new Menu(6, "<color:#9a92b5>Spawners");
        List<EntityType> types = List.copyOf(prices.keySet());
        for (int i = 0; i < types.size() && i < 45; i++) {
            EntityType type = types.get(i);
            menu.button(i, icon(type, 1, "<color:#ffe6a0>Click to choose amount"), p -> openAmounts(p, type));
        }
        menu.button(45, Icons.named(Material.ARROW, "<color:#ffe6a0>Back to categories"), back);
        menu.button(49, balanceIcon(player), null);
        menu.open(player);
    }

    private void openAmounts(Player player, EntityType type) {
        Menu menu = new Menu(3, "<color:#9a92b5>Buy spawners");
        for (int i = 0; i < AMOUNTS.length; i++) {
            int amount = AMOUNTS[i];
            menu.button(11 + i, icon(type, amount, "<color:#ffe6a0>Click to buy " + amount), p -> {
                buy(p, type, amount);
                openAmounts(p, type);
            });
        }
        menu.button(18, Icons.named(Material.ARROW, "<color:#ffe6a0>Back"), this::open);
        menu.button(22, balanceIcon(player), null);
        menu.open(player);
    }

    private void buy(Player player, EntityType type, int amount) {
        Long unit = prices.get(type);
        if (unit == null) return;
        long cost = Math.multiplyExact(unit, amount);
        ItemStack item = items.create(type);
        if (Inventories.space(player, item) < amount) {
            player.sendRichMessage("<color:#ff9eb1>Not enough inventory space.");
            return;
        }
        if (!economy.withdraw(player.getUniqueId(), cost, "/shop buy " + amount + " " + type + " spawner")) {
            player.sendRichMessage("<color:#ff9eb1>You need <amount>.", Placeholder.unparsed("amount", Money.format(cost)));
            return;
        }
        Inventories.give(player, item, amount);
        player.sendRichMessage("<color:#cbc3e3>Bought <white><amount>x <item></white> for <color:#ffc8a2><cost>",
                Placeholder.unparsed("amount", String.valueOf(amount)),
                Placeholder.component("item", SpawnerItems.name(type)),
                Placeholder.unparsed("cost", Money.format(cost)));
    }

    private ItemStack icon(EntityType type, int amount, String action) {
        ItemStack icon = items.create(type);
        icon.setAmount(amount);
        icon.editMeta(meta -> meta.lore(List.of(
                Icons.text("<color:#cbc3e3>Price: <color:#ffc8a2>" + Money.format(prices.get(type) * amount)), Icons.text(""), Icons.text(action))));
        return icon;
    }

    private ItemStack balanceIcon(Player player) {
        return Icons.named(Material.GOLD_INGOT, "<color:#ffc8a2>Balance: " + Money.format(economy.balance(player.getUniqueId())));
    }
}
