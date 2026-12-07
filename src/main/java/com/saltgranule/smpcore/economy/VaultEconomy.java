package com.saltgranule.smpcore.economy;

import net.milkbowl.vault.economy.AbstractEconomy;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import net.milkbowl.vault.economy.EconomyResponse.ResponseType;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.UUID;

/**
 * Exposes EconomyService to other plugins through Vault. Only loaded when Vault is installed.
 * Single global balance: world arguments are ignored. No banks.
 */
public final class VaultEconomy extends AbstractEconomy {

    private final JavaPlugin plugin;
    private final EconomyService economy;

    private VaultEconomy(JavaPlugin plugin, EconomyService economy) {
        this.plugin = plugin;
        this.economy = economy;
    }

    public static void register(JavaPlugin plugin, EconomyService economy) {
        plugin.getServer().getServicesManager().register(Economy.class, new VaultEconomy(plugin, economy), plugin, ServicePriority.Highest);
    }

    // --- UUID-based (what modern plugins call) ---

    @Override public boolean hasAccount(OfflinePlayer p) { return economy.account(p.getUniqueId()).isPresent(); }
    @Override public double getBalance(OfflinePlayer p) { return toDouble(economy.balance(p.getUniqueId())); }
    @Override public boolean has(OfflinePlayer p, double amount) { return economy.balance(p.getUniqueId()) >= toCents(amount); }
    @Override public EconomyResponse withdrawPlayer(OfflinePlayer p, double amount) { return withdraw(p.getUniqueId(), amount); }
    @Override public EconomyResponse depositPlayer(OfflinePlayer p, double amount) { return deposit(p.getUniqueId(), amount); }

    @Override public boolean createPlayerAccount(OfflinePlayer p) {
        if (p.getName() == null) return false;
        economy.join(p.getUniqueId(), p.getName());
        return true;
    }

    @Override public boolean hasAccount(OfflinePlayer p, String world) { return hasAccount(p); }
    @Override public double getBalance(OfflinePlayer p, String world) { return getBalance(p); }
    @Override public boolean has(OfflinePlayer p, String world, double amount) { return has(p, amount); }
    @Override public EconomyResponse withdrawPlayer(OfflinePlayer p, String world, double amount) { return withdrawPlayer(p, amount); }
    @Override public EconomyResponse depositPlayer(OfflinePlayer p, String world, double amount) { return depositPlayer(p, amount); }
    @Override public boolean createPlayerAccount(OfflinePlayer p, String world) { return createPlayerAccount(p); }

    // --- Name-based (deprecated in Vault, still called by old plugins) ---

    @Override public boolean hasAccount(String name) { return economy.find(name).isPresent(); }
    @Override public double getBalance(String name) { return economy.find(name).map(a -> toDouble(a.balance())).orElse(0.0); }
    @Override public boolean has(String name, double amount) { return economy.find(name).map(a -> a.balance() >= toCents(amount)).orElse(false); }
    @Override public EconomyResponse withdrawPlayer(String name, double amount) { return economy.find(name).map(a -> withdraw(a.id(), amount)).orElse(noAccount(amount)); }
    @Override public EconomyResponse depositPlayer(String name, double amount) { return economy.find(name).map(a -> deposit(a.id(), amount)).orElse(noAccount(amount)); }
    @Override public boolean createPlayerAccount(String name) { return economy.find(name).isPresent(); } // accounts are created on join

    @Override public boolean hasAccount(String name, String world) { return hasAccount(name); }
    @Override public double getBalance(String name, String world) { return getBalance(name); }
    @Override public boolean has(String name, String world, double amount) { return has(name, amount); }
    @Override public EconomyResponse withdrawPlayer(String name, String world, double amount) { return withdrawPlayer(name, amount); }
    @Override public EconomyResponse depositPlayer(String name, String world, double amount) { return depositPlayer(name, amount); }
    @Override public boolean createPlayerAccount(String name, String world) { return createPlayerAccount(name); }

    // --- Info ---

    @Override public boolean isEnabled() { return plugin.isEnabled(); }
    @Override public String getName() { return plugin.getName(); }
    @Override public int fractionalDigits() { return 2; }
    @Override public String format(double amount) { return Money.format(toCents(amount)); }
    @Override public String currencyNamePlural() { return "dollars"; }
    @Override public String currencyNameSingular() { return "dollar"; }

    // --- Banks: not supported ---

    @Override public boolean hasBankSupport() { return false; }
    @Override public EconomyResponse createBank(String name, String player) { return noBanks(); }
    @Override public EconomyResponse deleteBank(String name) { return noBanks(); }
    @Override public EconomyResponse bankBalance(String name) { return noBanks(); }
    @Override public EconomyResponse bankHas(String name, double amount) { return noBanks(); }
    @Override public EconomyResponse bankWithdraw(String name, double amount) { return noBanks(); }
    @Override public EconomyResponse bankDeposit(String name, double amount) { return noBanks(); }
    @Override public EconomyResponse isBankOwner(String name, String player) { return noBanks(); }
    @Override public EconomyResponse isBankMember(String name, String player) { return noBanks(); }
    @Override public List<String> getBanks() { return List.of(); }

    // --- Helpers ---

    private EconomyResponse withdraw(UUID id, double amount) {
        long cents = toCents(amount);
        boolean ok = economy.withdraw(id, cents, "vault:" + caller());
        return response(id, amount, ok, ok ? null : "Insufficient funds or invalid amount");
    }

    private EconomyResponse deposit(UUID id, double amount) {
        long cents = toCents(amount);
        boolean ok = economy.deposit(id, cents, "vault:" + caller());
        return response(id, amount, ok, ok ? null : "Invalid amount or no account");
    }

    private EconomyResponse response(UUID id, double amount, boolean ok, String error) {
        return new EconomyResponse(amount, toDouble(economy.balance(id)), ok ? ResponseType.SUCCESS : ResponseType.FAILURE, error);
    }

    private static EconomyResponse noAccount(double amount) {
        return new EconomyResponse(amount, 0, ResponseType.FAILURE, "No account");
    }

    private static EconomyResponse noBanks() {
        return new EconomyResponse(0, 0, ResponseType.NOT_IMPLEMENTED, "Banks are not supported");
    }

    /** Name of the plugin class that called Vault, for the audit log. */
    private static String caller() {
        return StackWalker.getInstance().walk(frames -> frames
                .map(StackWalker.StackFrame::getClassName)
                .filter(c -> !c.startsWith("com.saltgranule.smpcore") && !c.startsWith("net.milkbowl"))
                .findFirst().orElse("unknown"));
    }

    private static long toCents(double amount) { return Math.round(amount * 100); }
    private static double toDouble(long cents) { return cents / 100.0; }
}
