package com.saltgranule.smpcore.discord;

import com.saltgranule.smpcore.economy.EconomyService;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * Posts to Discord as a bot: joins, leaves and chat to the main channel, every money transfer to the economy channel.
 * Messages people type in the main channel are shown in game chat.
 * Lines are queued and sent together every 2 seconds on one background thread, so chat never waits on Discord
 * and a busy server stays far under Discord's rate limits.
 */
public final class DiscordLink implements Listener {

    private static final Pattern RETRY_AFTER = Pattern.compile("\"retry_after\"\\s*:\\s*([0-9.]+)");

    private final Logger log;
    private final String token;
    private final String mainChannel;
    private final Map<String, ConcurrentLinkedQueue<String>> queues = new LinkedHashMap<>();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ScheduledExecutorService sender = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "SMPCore-Discord");
        t.setDaemon(true);
        return t;
    });
    private final Set<String> warned = ConcurrentHashMap.newKeySet();
    private DiscordGateway gateway;

    private DiscordLink(Logger log, String token, String mainChannel, String econChannel) {
        this.log = log;
        this.token = token;
        this.mainChannel = mainChannel;
        if (!mainChannel.isEmpty()) queues.put(mainChannel, new ConcurrentLinkedQueue<>());
        if (!econChannel.isEmpty()) queues.computeIfAbsent(econChannel, c -> new ConcurrentLinkedQueue<>());
    }

    /** Starts the link from config.yml's discord section, or returns null (and says why) when it isn't set up. */
    public static DiscordLink start(JavaPlugin plugin, EconomyService economy) {
        var cfg = plugin.getConfig();
        String token = cfg.getString("discord.token", "").trim();
        String main = cfg.getString("discord.main-channel", "").trim();
        String econ = cfg.getString("discord.econ-channel", "").trim();
        if (token.isEmpty() || main.isEmpty() && econ.isEmpty()) {
            plugin.getLogger().info("Discord link is off: set discord.token and a channel in config.yml to turn it on");
            return null;
        }
        var link = new DiscordLink(plugin.getLogger(), token, main, econ);
        if (!main.isEmpty()) {
            plugin.getServer().getPluginManager().registerEvents(link, plugin);
            // Bukkit.broadcast doesn't fire a chat event, so these never echo back to Discord.
            link.gateway = new DiscordGateway(link.http, token, main, (name, text) -> Bukkit.getScheduler().runTask(plugin, () ->
                    Bukkit.broadcast(MiniMessage.miniMessage().deserialize("<color:#b5b5b5>Discord <color:#ffffff><name><color:#b5b5b5>: <color:#ececec><text>",
                            Placeholder.unparsed("name", name), Placeholder.unparsed("text", text)))), plugin.getLogger(), link.sender);
            link.gateway.connect();
        }
        if (!econ.isEmpty()) {
            ZoneId zone = ZoneId.systemDefault();
            economy.listen(t -> link.queue(econ, DiscordFormat.transaction(t, zone)));
        }
        link.sender.scheduleWithFixedDelay(link::flush, 2, 2, TimeUnit.SECONDS);
        plugin.getLogger().info("Discord link on" + (main.isEmpty() ? "" : ": chat to " + main) + (econ.isEmpty() ? "" : ", economy to " + econ));
        return link;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        queue(mainChannel, DiscordFormat.joined(event.getPlayer().getName(), !event.getPlayer().hasPlayedBefore()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        queue(mainChannel, DiscordFormat.left(event.getPlayer().getName()));
    }

    // Cancelled chat (claim rename prompts and the like) never reaches Discord.
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        queue(mainChannel, DiscordFormat.chat(event.getPlayer().getName(), PlainTextComponentSerializer.plainText().serialize(event.message())));
    }

    private void queue(String channel, String line) {
        var queue = queues.get(channel);
        if (queue != null) queue.add(line);
    }

    /** Sends what's queued; called every 2 seconds, and once more on shutdown. */
    private void flush() {
        for (var entry : queues.entrySet()) {
            var lines = new ArrayList<String>();
            for (String line; (line = entry.getValue().poll()) != null; ) lines.add(line);
            for (String message : DiscordFormat.chunks(lines)) post(entry.getKey(), message);
        }
    }

    private void post(String channel, String content) {
        var request = HttpRequest.newBuilder(URI.create("https://discord.com/api/v10/channels/" + channel + "/messages"))
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bot " + token)
                .header("Content-Type", "application/json")
                .header("User-Agent", "DiscordBot (SMPCore, 0.1)")
                .POST(HttpRequest.BodyPublishers.ofString(DiscordFormat.json(content)))
                .build();
        for (int attempt = 0; attempt < 3; attempt++) {
            HttpResponse<String> response;
            try {
                response = http.send(request, HttpResponse.BodyHandlers.ofString());
            } catch (IOException e) {
                warnOnce(channel + " io", "Couldn't reach Discord (" + e.getMessage() + "); messages are dropped until it's back");
                return;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            int status = response.statusCode();
            if (status / 100 == 2) {
                warned.clear();
                return;
            }
            if (status != 429) {
                warnOnce(channel + " " + status, switch (status) {
                    case 401 -> "Discord rejected the bot token (discord.token in config.yml)";
                    case 403 -> "The bot can't post in channel " + channel + ": invite it to the server and give it Send Messages there";
                    case 404 -> "Discord channel " + channel + " doesn't exist: check the ID in config.yml";
                    default -> "Discord answered " + status + " for channel " + channel + ": " + response.body();
                });
                return;
            }
            var retry = RETRY_AFTER.matcher(response.body());
            try {
                Thread.sleep(retry.find() ? (long) (Double.parseDouble(retry.group(1)) * 1000) + 100 : 1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    // One warning per problem until a message gets through, so a broken setup doesn't flood the console.
    private void warnOnce(String key, String message) {
        if (warned.add(key)) log.warning(message);
    }

    /** Stops the sender and sends whatever is still queued, so the last lines before a restart aren't lost. */
    public void stop() {
        if (gateway != null) gateway.stop();
        sender.shutdown();
        try {
            sender.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        flush();
    }
}
