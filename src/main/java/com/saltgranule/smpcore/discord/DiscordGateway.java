package com.saltgranule.smpcore.discord;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.logging.Logger;

/**
 * Reads the main channel through Discord's gateway (a websocket) and hands each human message to {@code onMessage}.
 * Only what's needed to receive messages: identify, heartbeat, reconnect. No Bukkit here.
 */
final class DiscordGateway implements WebSocket.Listener {

    private static final URI GATEWAY = URI.create("wss://gateway.discord.gg/?v=10&encoding=json");
    private static final int INTENTS = 1 << 9 | 1 << 15; // guild messages + message content

    private final HttpClient http;
    private final String token;
    private final String channel;
    private final BiConsumer<String, String> onMessage;
    private final Logger log;
    private final ScheduledExecutorService executor;
    private final StringBuilder partial = new StringBuilder();
    private CompletableFuture<WebSocket> sending = CompletableFuture.completedFuture(null);
    private ScheduledFuture<?> heartbeat;
    private volatile Long seq;
    private volatile boolean stopped;
    private int failures;

    DiscordGateway(HttpClient http, String token, String channel, BiConsumer<String, String> onMessage, Logger log, ScheduledExecutorService executor) {
        this.http = http;
        this.token = token;
        this.channel = channel;
        this.onMessage = onMessage;
        this.log = log;
        this.executor = executor;
    }

    void connect() {
        if (stopped) return;
        http.newWebSocketBuilder().buildAsync(GATEWAY, this).whenComplete((ws, e) -> {
            if (e == null) return;
            if (failures == 0) log.warning("Couldn't connect to Discord's gateway (" + e.getMessage() + "); retrying");
            retry();
        });
    }

    void stop() {
        stopped = true;
        if (heartbeat != null) heartbeat.cancel(false);
        sending.thenAccept(ws -> { if (ws != null) ws.sendClose(WebSocket.NORMAL_CLOSURE, "stopping"); });
    }

    // 5 s, 10 s, 20 s... up to 2 minutes, so an outage doesn't burn through Discord's daily identify limit.
    private void retry() {
        if (heartbeat != null) heartbeat.cancel(false);
        if (stopped) return;
        long delay = Math.min(120, 5L << Math.min(failures++, 5));
        executor.schedule(this::connect, delay, TimeUnit.SECONDS);
    }

    @Override
    public void onOpen(WebSocket ws) {
        synchronized (this) { sending = CompletableFuture.completedFuture(ws); }
        ws.request(1);
    }

    @Override
    public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
        partial.append(data);
        if (last) {
            String text = partial.toString();
            partial.setLength(0);
            try {
                handle(ws, JsonParser.parseString(text).getAsJsonObject());
            } catch (RuntimeException e) {
                log.warning("Unreadable Discord gateway message: " + e.getMessage());
            }
        }
        ws.request(1);
        return null;
    }

    private void handle(WebSocket ws, JsonObject msg) {
        if (msg.has("s") && !msg.get("s").isJsonNull()) seq = msg.get("s").getAsLong();
        switch (msg.get("op").getAsInt()) {
            case 10 -> { // hello: start heartbeating, then identify
                long interval = msg.getAsJsonObject("d").get("heartbeat_interval").getAsLong();
                if (heartbeat != null) heartbeat.cancel(false);
                heartbeat = executor.scheduleAtFixedRate(() -> send("{\"op\":1,\"d\":" + seq + "}"), interval, interval, TimeUnit.MILLISECONDS);
                var identify = new JsonObject();
                identify.addProperty("op", 2);
                var d = new JsonObject();
                d.addProperty("token", token);
                d.addProperty("intents", INTENTS);
                var props = new JsonObject();
                props.addProperty("os", "linux");
                props.addProperty("browser", "SMPCore");
                props.addProperty("device", "SMPCore");
                d.add("properties", props);
                identify.add("d", d);
                send(identify.toString());
            }
            case 0 -> {
                String type = msg.get("t").getAsString();
                if (type.equals("READY")) {
                    if (failures > 0) log.info("Reconnected to Discord");
                    failures = 0;
                } else if (type.equals("MESSAGE_CREATE")) {
                    String[] line = DiscordFormat.incoming(msg.getAsJsonObject("d"), channel);
                    if (line != null) onMessage.accept(line[0], line[1]);
                }
            }
            case 1 -> send("{\"op\":1,\"d\":" + seq + "}"); // Discord asked for a heartbeat now
            case 7, 9 -> ws.sendClose(4000, "reconnect"); // reconnect requested, or session invalid: start a fresh one
            default -> { }
        }
    }

    private synchronized void send(String text) {
        sending = sending.thenCompose(ws -> ws.sendText(text, true));
    }

    @Override
    public CompletionStage<?> onClose(WebSocket ws, int code, String reason) {
        switch (code) {
            case 4004 -> { log.warning("Discord rejected the bot token (discord.token in config.yml)"); stopped = true; }
            case 4014 -> {
                log.warning("Discord chat can't reach the game: turn on Message Content Intent for the bot (Developer Portal > Bot)");
                stopped = true;
            }
            default -> retry();
        }
        return null;
    }

    @Override
    public void onError(WebSocket ws, Throwable error) {
        if (failures == 0) log.warning("Lost the Discord gateway connection (" + error.getMessage() + "); reconnecting");
        retry();
    }
}
