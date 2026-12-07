package com.saltgranule.smpcore.homes;

import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.homes.HomeStore.Home;
import com.saltgranule.smpcore.homes.HomeStore.SetResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class HomeStoreTest {

    @TempDir Path dir;
    final UUID p = UUID.randomUUID();

    Database open() throws Exception {
        return new Database("jdbc:sqlite:" + dir.resolve("homes.db"), Logger.getLogger("test"));
    }

    Home home(String name) {
        return new Home(name, "world", 1, 64, 2, 0, 0);
    }

    @Test
    void limitCountsNewHomesOnlyAndSurvivesRestart() throws Exception {
        Database db = open();
        var store = new HomeStore(db);
        assertEquals(SetResult.CREATED, store.set(p, home("base"), 2));
        assertEquals(SetResult.CREATED, store.set(p, home("Farm"), 2));
        assertEquals(SetResult.LIMIT, store.set(p, home("mine"), 2));
        assertEquals(SetResult.MOVED, store.set(p, home("FARM"), 2), "same name, any case, just moves");
        assertTrue(store.delete(p, "base"));
        assertEquals(SetResult.CREATED, store.set(p, home("mine"), 2));
        db.close();

        Database reopened = open();
        var after = new HomeStore(reopened);
        assertEquals(2, after.homes(p).size());
        assertNotNull(after.get(p, "MINE"));
        assertNull(after.get(p, "base"));
        reopened.close();
    }
}
