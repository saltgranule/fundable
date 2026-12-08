package com.saltgranule.smpcore.discord;

import com.saltgranule.smpcore.economy.EconomyService.Transaction;
import org.junit.jupiter.api.Test;

import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DiscordFormatTest {

    @Test
    void playerTextCantFormatOrLink() {
        assertEquals("**salt\\_granule**: \\*\\*hi\\*\\* \\[click\\](https://x.y)", DiscordFormat.chat("salt_granule", "**hi** [click](https://x.y)"));
        assertTrue(DiscordFormat.json("@everyone").endsWith("\"allowed_mentions\":{\"parse\":[]}}"), "nobody can be pinged");
        assertEquals("{\"content\":\"a \\\"quote\\\"\\nb \\\\\",\"allowed_mentions\":{\"parse\":[]}}", DiscordFormat.json("a \"quote\"\nb \\"));
    }

    @Test
    void transactions() {
        long noon = 12 * 3_600_000L;
        assertEquals("`12:00:00` **Steve** sent $50.00 to **Alex** (pay)",
                DiscordFormat.transaction(new Transaction(noon, "transfer", "Steve", "Alex", 5000, "pay"), ZoneOffset.UTC));
        assertEquals("`12:00:00` **Steve** paid $70,000.00 (kit knight #3)",
                DiscordFormat.transaction(new Transaction(noon, "withdraw", "Steve", null, 7_000_000, "kit knight #3"), ZoneOffset.UTC));
        assertEquals("`12:00:00` **Alex** received $1.25",
                DiscordFormat.transaction(new Transaction(noon, "deposit", null, "Alex", 125, null), ZoneOffset.UTC));
    }

    @Test
    void chunksStayUnderTheLimit() {
        var lines = Collections.nCopies(300, "x".repeat(19));
        var chunks = DiscordFormat.chunks(lines);
        assertEquals(3, chunks.size(), "300 lines of 20 characters fit in 3 messages");
        assertTrue(chunks.stream().allMatch(c -> c.length() <= DiscordFormat.MAX));
        assertEquals(300, chunks.stream().mapToInt(c -> c.split("\n").length).sum(), "no line lost");
        assertEquals(DiscordFormat.MAX, DiscordFormat.chunks(List.of("y".repeat(5000))).getFirst().length(), "an overlong line is cut");
        assertTrue(DiscordFormat.chunks(List.of()).isEmpty());
    }
}
