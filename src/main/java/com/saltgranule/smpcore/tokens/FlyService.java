package com.saltgranule.smpcore.tokens;

import com.saltgranule.smpcore.combat.CombatTag;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Particle;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * /fly: flight anywhere, paid for with fly time from vouchers. Time only runs while actually flying, and flying
 * players leave white particles at their feet. Combat or running out turns flight off, and the next fall doesn't hurt.
 */
public final class FlyService implements Listener, CommandExecutor {

    private static final Particle.DustOptions WHITE = new Particle.DustOptions(Color.WHITE, 0.8f);
    private static final long SAFE_FALL_MS = 30_000;

    private final JavaPlugin plugin;
    private final TokenStore store;
    private final TokenItems items;
    private final CombatTag combat;
    private final Set<UUID> enabled = new HashSet<>();
    private final Map<UUID, Long> safeFall = new HashMap<>(); // until when the next fall is forgiven

    public FlyService(JavaPlugin plugin, TokenStore store, TokenItems items, CombatTag combat) {
        this.plugin = plugin;
        this.store = store;
        this.items = items;
        this.combat = combat;
    }

    public void start() {
        var scheduler = plugin.getServer().getScheduler();
        scheduler.runTaskTimer(plugin, this::tick, 20, 20);
        scheduler.runTaskTimer(plugin, this::particles, 4, 4);
        scheduler.runTaskTimer(plugin, store::flush, 1200, 1200);
    }

    private boolean ours(Player p) {
        return enabled.contains(p.getUniqueId()) && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE);
    }

    private void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!ours(p)) continue;
            if (combat.secondsLeft(p) > 0) {
                disable(p, "<color:#ff6e6e>Flight off: you're in combat.");
                continue;
            }
            if (!p.isFlying()) continue;
            long left = store.addFly(p.getUniqueId(), -1);
            if (left <= 0) {
                disable(p, "<color:#ff6e6e>You ran out of fly time.");
                continue;
            }
            if (left == 60 || left == 10) p.sendRichMessage("<color:#ffcf9e>" + left + "s of fly time left.");
            p.sendActionBar(MiniMessage.miniMessage().deserialize("<color:#ececec>Fly time <white>" + format(left)));
        }
    }

    private void particles() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (ours(p) && p.isFlying()) p.getWorld().spawnParticle(Particle.DUST, p.getLocation(), 3, 0.2, 0.05, 0.2, 0, WHITE);
        }
    }

    private void enable(Player p) {
        enabled.add(p.getUniqueId());
        p.setAllowFlight(true);
    }

    private void disable(Player p, String message) {
        if (!enabled.remove(p.getUniqueId())) return;
        if (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE) {
            if (p.isFlying()) safeFall.put(p.getUniqueId(), System.currentTimeMillis() + SAFE_FALL_MS);
            p.setFlying(false);
            p.setAllowFlight(false);
        }
        if (message != null) p.sendRichMessage(message);
    }

    /** "1h 23m 05s" style. */
    static String format(long seconds) {
        long h = seconds / 3600, m = seconds % 3600 / 60, s = seconds % 60;
        return h > 0 ? String.format("%dh %02dm %02ds", h, m, s) : m > 0 ? String.format("%dm %02ds", m, s) : s + "s";
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendRichMessage("<color:#ff6e6e>Only players can fly.");
            return true;
        }
        if (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) {
            p.sendRichMessage("<color:#ff6e6e>You can already fly in this game mode.");
            return true;
        }
        if (enabled.contains(p.getUniqueId())) {
            disable(p, "<color:#ececec>Flight <color:#ff6e6e>off</color>. <white>" + format(store.flyLeft(p.getUniqueId())) + "</white> of fly time left.");
            return true;
        }
        long left = store.flyLeft(p.getUniqueId());
        if (left <= 0) {
            p.sendRichMessage("<color:#ff6e6e>You have no fly time. <color:#ececec>Buy fly vouchers in <color:#ffcf9e>/shop</color>, under Tokens.");
            return true;
        }
        long fighting = combat.secondsLeft(p);
        if (fighting > 0) {
            p.sendRichMessage("<color:#ff6e6e>You can't fly in combat (<white>" + fighting + "s</white> left).");
            return true;
        }
        enable(p);
        p.sendRichMessage("<color:#ececec>Flight <color:#6fdc8c>on</color>. <white>" + format(left) + "</white> of fly time, used only while you fly.");
        return true;
    }

    @EventHandler
    public void onVoucher(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK)) return;
        var hand = event.getPlayer().getInventory().getItemInMainHand();
        if (!TokenItems.FLY.equals(items.type(hand))) return;
        event.setCancelled(true);
        long seconds = items.seconds(hand);
        hand.setAmount(hand.getAmount() - 1);
        long total = store.addFly(event.getPlayer().getUniqueId(), seconds);
        store.flush();
        plugin.getLogger().info(event.getPlayer().getName() + " used a fly voucher: +" + seconds + "s, now " + total + "s");
        event.getPlayer().sendRichMessage("<color:#6fdc8c>Added <white>" + format(seconds) + "</white> of fly time. <color:#ececec>You have <white>"
                + format(total) + "</white>. Use <color:#ffcf9e>/fly</color> to take off.");
    }

    /** Admin changes: keeps flight off once someone has no time left. */
    void changed(Player p) {
        if (p != null && store.flyLeft(p.getUniqueId()) <= 0) disable(p, "<color:#ff6e6e>You have no fly time left.");
    }

    @EventHandler
    public void onFall(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL || !(event.getEntity() instanceof Player p)) return;
        Long until = safeFall.remove(p.getUniqueId());
        if (until != null && until > System.currentTimeMillis()) event.setCancelled(true);
    }

    // Flight left on by a crash or another plugin isn't paid for, so survival players start grounded.
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        if (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE) p.setAllowFlight(false);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        enabled.remove(event.getPlayer().getUniqueId());
        safeFall.remove(event.getPlayer().getUniqueId());
        store.flush();
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent event) {
        Player p = event.getPlayer();
        if (ours(p)) Bukkit.getScheduler().runTask(plugin, () -> { if (ours(p)) p.setAllowFlight(true); });
    }

    @EventHandler
    public void onGameMode(PlayerGameModeChangeEvent event) {
        // creative and spectator fly on their own; going back to survival starts grounded
        enabled.remove(event.getPlayer().getUniqueId());
    }
}
