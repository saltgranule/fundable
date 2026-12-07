package com.saltgranule.smpcore.shop;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.List;

/** /shop and /sell [hand|all]. */
public final class ShopCommands implements TabExecutor {

    private final ShopGui shop;
    private final SellService sell;

    public ShopCommands(ShopGui shop, SellService sell) {
        this.shop = shop;
        this.sell = sell;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendRichMessage("<color:#ff6e6e>Only players can use this.");
            return true;
        }
        if (command.getName().equals("shop")) {
            shop.openMain(player);
            return true;
        }
        var inv = player.getInventory();
        switch (args.length == 0 ? "" : args[0].toLowerCase()) {
            case "" -> new SellMenu(sell, player).open(player);
            case "hand" -> sell.sell(player, inv, inv.getHeldItemSlot(), inv.getHeldItemSlot());
            case "all" -> sell.sell(player, inv, 0, 35); // main inventory + hotbar; armor and offhand are never sold
            default -> player.sendRichMessage("<color:#ff6e6e>Usage: /sell [hand|all]");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        return command.getName().equals("sell") && args.length == 1 ? List.of("hand", "all") : List.of();
    }
}
