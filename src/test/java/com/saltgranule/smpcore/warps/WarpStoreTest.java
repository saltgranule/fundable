package com.saltgranule.smpcore.warps;

import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.economy.EconomyService;
import com.saltgranule.smpcore.warps.WarpStore.Result;
import com.saltgranule.smpcore.warps.WarpStore.Settings;
import com.saltgranule.smpcore.warps.WarpStore.Warp;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class WarpStoreTest {

    @TempDir Path dir;
    final UUID a = UUID.randomUUID();
    final UUID b = UUID.randomUUID();
    // fee $5, 2 warps each, 1 featured spot at $50 for 1000 ms
    final Settings settings = new Settings(500, 2, 1, 5000, 1000);

    Database open() throws Exception {
        return new Database("jdbc:sqlite:" + dir.resolve("warps.db"), Logger.getLogger("test"));
    }

    Warp warp(String name, UUID owner) {
        return new Warp(name, owner, "p", "STONE", "world", 0, 64, 0, 0, 0, 0, 0, 0);
    }

    @Test
    void feesAreChargedOnlyWhenSomethingIsCreated() throws Exception {
        Database db = open();
        var eco = new EconomyService(db, 100_00);
        eco.join(a, "a");
        eco.join(b, "b");
        var store = new WarpStore(db, eco, settings);

        assertEquals(Result.OK, store.create(warp("Shop", a)));
        assertEquals(95_00, eco.balance(a));
        assertEquals(Result.TAKEN, store.create(warp("shop", b)), "names are case-insensitive");
        assertEquals(100_00, eco.balance(b), "not charged");
        assertEquals(Result.OK, store.create(warp("farm", a)));
        assertEquals(Result.LIMIT, store.create(warp("third", a)));
        assertEquals(90_00, eco.balance(a));

        assertEquals(Result.OK, store.feature("shop", a, 0));
        assertEquals(40_00, eco.balance(a));
        assertEquals(Result.OK, store.create(warp("mall", b)));
        assertEquals(Result.FULL, store.feature("mall", b, 500), "only one featured spot");
        assertEquals(95_00, eco.balance(b));
        assertEquals(Result.OK, store.feature("mall", b, 1500), "free again once the first expires");
        assertEquals(Result.NOT_FOUND, store.delete("mall", a, false), "only the owner deletes");
        db.close();

        Database reopened = open();
        var after = new WarpStore(reopened, new EconomyService(reopened, 0), settings);
        assertEquals(3, after.list(0).size());
        assertEquals("mall", after.list(1500).getFirst().name(), "featured warp listed first");
        reopened.close();
    }
}
