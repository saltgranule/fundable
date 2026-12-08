package com.saltgranule.smpcore.daily;

import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.economy.EconomyService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class DailyStoreTest {

    @TempDir Path dir;
    final UUID a = UUID.randomUUID();

    Database open() throws Exception {
        return new Database("jdbc:sqlite:" + dir.resolve("daily.db"), Logger.getLogger("test"));
    }

    @Test
    void streakGrowsBySquareRootAndResets() throws Exception {
        Database db = open();
        var economy = new EconomyService(db, 0);
        economy.join(a, "a");
        var store = new DailyStore(db, economy, 25_000); // $250
        assertEquals(25_000, store.claim(a, 100));
        assertEquals(0, store.claim(a, 100), "once a day");
        assertEquals(Math.round(25_000 * Math.sqrt(2)), store.claim(a, 101));
        assertEquals(Math.round(25_000 * Math.sqrt(3)), store.claim(a, 102));
        assertEquals(4, store.nextStreak(a, 103));
        assertEquals(1, store.nextStreak(a, 104), "missing a day resets the streak");
        assertEquals(50_000, store.reward(4));
        assertEquals(75_000, store.reward(9));
        assertEquals(25_000 + Math.round(25_000 * Math.sqrt(2)) + Math.round(25_000 * Math.sqrt(3)), economy.balance(a));
        db.close();

        db = open();
        economy = new EconomyService(db, 0);
        store = new DailyStore(db, economy, 25_000);
        assertTrue(store.claimed(a, 102), "claims survive a restart");
        assertEquals(50_000, store.claim(a, 103), "and so does the streak");
        db.close();
    }
}
