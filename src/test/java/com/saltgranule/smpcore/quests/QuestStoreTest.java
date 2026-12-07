package com.saltgranule.smpcore.quests;

import com.saltgranule.smpcore.core.Database;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class QuestStoreTest {

    @TempDir Path dir;
    final UUID a = UUID.randomUUID();

    Database open() throws Exception {
        return new Database("jdbc:sqlite:" + dir.resolve("quests.db"), Logger.getLogger("test"));
    }

    @Test
    void oneQuestAtATimeFinishedOnceAWeek() throws Exception {
        Database db = open();
        var store = new QuestStore(db, 5);
        assertTrue(store.start(a, "zombies"));
        assertFalse(store.start(a, "logs"), "one quest at a time");
        assertFalse(store.add(a, "logs", 10, 50), "progress only counts for the active quest");

        assertFalse(store.add(a, "zombies", 30, 50));
        store.flush();
        db.close();

        db = open();
        store = new QuestStore(db, 5);
        assertEquals("zombies", store.active(a));
        assertEquals(30, store.progress(a), "progress survives a restart");
        assertTrue(store.add(a, "zombies", 30, 50), "finishing pays out once");
        assertFalse(store.add(a, "zombies", 30, 50));
        assertNull(store.active(a));
        assertTrue(store.done(a, "zombies"));
        assertFalse(store.start(a, "zombies"), "can't redo a quest in the same week");

        assertTrue(store.start(a, "logs"));
        assertEquals("logs", store.abandon(a));
        assertNull(store.active(a));
        assertTrue(store.start(a, "logs"), "abandoning frees the slot");
        db.close();

        db = open();
        store = new QuestStore(db, 5);
        assertTrue(store.done(a, "zombies"), "finished quests survive a restart");
        assertTrue(store.roll(6));
        assertFalse(store.done(a, "zombies"), "a new week resets quests");
        assertNull(store.active(a));
        assertTrue(store.start(a, "zombies"));
        db.close();
    }
}
