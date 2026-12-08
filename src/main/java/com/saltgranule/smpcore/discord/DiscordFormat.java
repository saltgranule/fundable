package com.saltgranule.smpcore.discord;

import com.saltgranule.smpcore.economy.EconomyService.Transaction;
import com.saltgranule.smpcore.economy.Money;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** The text of every Discord line: plain markdown, no embeds or emoji. No Bukkit here. */
final class DiscordFormat {

    static final int MAX = 2000; // Discord's message length limit
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private DiscordFormat() { }

    /** Player text can't bold, hide or link anything: markdown characters are escaped. */
    static String escape(String text) {
        var out = new StringBuilder(text.length());
        for (char c : text.toCharArray()) {
            if ("\\*_~`|>[]".indexOf(c) >= 0) out.append('\\');
            out.append(c);
        }
        return out.toString();
    }

    static String chat(String player, String message) {
        return "**" + escape(player) + "**: " + escape(message);
    }

    static String joined(String player, boolean firstTime) {
        return "**" + escape(player) + "** " + (firstTime ? "joined for the first time" : "joined the server");
    }

    static String left(String player) {
        return "**" + escape(player) + "** left the server";
    }

    static String transaction(Transaction t, ZoneId zone) {
        String from = t.from() == null ? "Server" : "**" + escape(t.from()) + "**";
        String to = t.to() == null ? "Server" : "**" + escape(t.to()) + "**";
        String amount = Money.format(t.amount());
        String what = switch (t.type()) {
            case "create" -> to + " opened an account with " + amount;
            case "deposit" -> to + " received " + amount;
            case "withdraw" -> from + " paid " + amount;
            case "transfer" -> from + " sent " + amount + " to " + to;
            case "set" -> to + "'s balance was set to " + amount;
            default -> t.type() + " " + amount + ", " + from + " to " + to;
        };
        String note = t.note() == null || t.note().isBlank() ? "" : " (" + escape(t.note()) + ")";
        return "`" + TIME.format(Instant.ofEpochMilli(t.time()).atZone(zone)) + "` " + what + note;
    }

    /** Packs lines into as few messages as fit under Discord's limit; an overlong line is cut. */
    static List<String> chunks(List<String> lines) {
        var out = new ArrayList<String>();
        var current = new StringBuilder();
        for (String line : lines) {
            if (line.length() > MAX) line = line.substring(0, MAX - 3) + "...";
            if (!current.isEmpty() && current.length() + 1 + line.length() > MAX) {
                out.add(current.toString());
                current.setLength(0);
            }
            if (!current.isEmpty()) current.append('\n');
            current.append(line);
        }
        if (!current.isEmpty()) out.add(current.toString());
        return out;
    }

    /** The message body; allowed_mentions is empty so nothing a player types can ping anyone. */
    static String json(String content) {
        var out = new StringBuilder("{\"content\":\"");
        for (char c : content.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
                }
            }
        }
        return out.append("\",\"allowed_mentions\":{\"parse\":[]}}").toString();
    }
}
