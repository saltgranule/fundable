package com.saltgranule.smpcore.claims;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.util.UUID;

/** Removes every claim of players offline for longer than the expiry, checked at startup and then hourly. */
public final class ClaimExpiry implements Runnable {

    private final Plugin plugin;
    private final ClaimStore store;
    private final long expiryMs;

    public ClaimExpiry(Plugin plugin, ClaimStore store, long expiryMs) {
        this.plugin = plugin;
        this.store = store;
        this.expiryMs = expiryMs;
    }

    public void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, this, 20, 20 * 60 * 60);
    }

    @Override
    public void run() {
        long cutoff = System.currentTimeMillis() - expiryMs;
        for (UUID owner : store.owners()) {
            var player = Bukkit.getOfflinePlayer(owner);
            long seen = player.getLastSeen();
            if (player.isOnline() || seen == 0 || seen > cutoff) continue; // 0 = no record, never expire on missing data
            int removed = store.deleteAll(owner);
            plugin.getLogger().info("Claims expired: " + player.getName() + " (" + removed + " claims), offline since " + new java.util.Date(seen));
        }
    }
}
