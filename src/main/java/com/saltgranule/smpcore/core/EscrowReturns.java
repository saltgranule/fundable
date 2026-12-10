package com.saltgranule.smpcore.core;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** Gives back items a trade or /sell menu was holding when the server went down. */
public final class EscrowReturns implements Listener {

    private final ItemEscrow escrow;

    public EscrowReturns(ItemEscrow escrow) {
        this.escrow = escrow;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        List<byte[]> items = escrow.takePending(player.getUniqueId());
        if (items.isEmpty()) return;
        for (byte[] bytes : items) {
            player.getInventory().addItem(ItemStack.deserializeBytes(bytes)).values()
                    .forEach(left -> player.getWorld().dropItemNaturally(player.getLocation(), left));
        }
        escrow.save(player.getUniqueId(), List.of(), 0);
        player.sendRichMessage("<color:#ffcf9e>Items from a trade or /sell menu cut off by a restart were returned.");
    }
}
