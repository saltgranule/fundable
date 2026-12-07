package com.saltgranule.smpcore;

import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.economy.EconomyCommands;
import com.saltgranule.smpcore.economy.EconomyService;
import com.saltgranule.smpcore.economy.Money;
import com.saltgranule.smpcore.economy.VaultEconomy;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.sql.SQLException;
import java.util.List;
import java.util.logging.Level;

public final class SMPCore extends JavaPlugin implements Listener {

    private Database db;
    private EconomyService economy;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        try {
            getDataFolder().mkdirs();
            db = new Database("jdbc:sqlite:" + new File(getDataFolder(), "data.db"), getLogger());
            economy = new EconomyService(db, Money.parse(getConfig().getString("economy.starting-balance", "500")));
        } catch (SQLException | IllegalArgumentException e) {
            getLogger().log(Level.SEVERE, "Could not start economy, disabling SMPCore", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        var commands = new EconomyCommands(economy);
        for (String name : List.of("balance", "pay", "baltop", "eco")) getCommand(name).setExecutor(commands);

        getServer().getPluginManager().registerEvents(this, this);
        for (Player p : getServer().getOnlinePlayers()) economy.join(p.getUniqueId(), p.getName()); // covers /reload

        if (getServer().getPluginManager().getPlugin("Vault") != null) {
            VaultEconomy.register(this, economy);
            getLogger().info("Registered as the Vault economy provider");
        }
    }

    @Override
    public void onDisable() {
        if (db != null) db.close(); // flushes every queued write
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        economy.join(event.getPlayer().getUniqueId(), event.getPlayer().getName());
    }

    public EconomyService economy() {
        return economy;
    }
}
