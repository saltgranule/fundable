package com.saltgranule.smpcore.events;

import com.saltgranule.smpcore.core.Database;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class ServerEventTest {

    @TempDir Path dir;

    Database open() throws Exception {
        return new Database("jdbc:sqlite:" + dir.resolve("event.db"), Logger.getLogger("test"));
    }

    @Test
    void eventMultipliesUntilStoppedAndSurvivesRestart() throws Exception {
        Database db = open();
        var event = new ServerEvent(db);
        assertEquals(1, event.money());
        assertEquals("", event.describe());

        event.start("Christmas", 2, 1.5);
        assertEquals(2, event.money());
        assertEquals(1.5, event.xp());
        assertEquals("Christmas: 2x sell prices, 1.5x skill XP", event.describe());
        assertThrows(IllegalArgumentException.class, () -> event.start("Broken", 0, 1));
        db.close();

        Database again = open();
        var reloaded = new ServerEvent(again);
        assertEquals("Christmas", reloaded.current().name(), "a restart keeps the event running");
        reloaded.start("XP weekend", 1, 2);
        assertEquals("XP weekend: 2x skill XP", reloaded.describe());
        assertEquals("XP weekend", reloaded.stop().name());
        assertEquals(1, reloaded.xp());
        again.close();

        Database third = open();
        assertNull(new ServerEvent(third).current(), "a stopped event stays stopped");
        third.close();
    }
}
