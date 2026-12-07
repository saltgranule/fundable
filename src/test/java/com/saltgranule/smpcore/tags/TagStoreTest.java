package com.saltgranule.smpcore.tags;

import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.economy.EconomyService;
import com.saltgranule.smpcore.tags.TagStore.Style;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class TagStoreTest {

    @TempDir Path dir;
    final UUID a = UUID.randomUUID();

    Database open() throws Exception {
        return new Database("jdbc:sqlite:" + dir.resolve("tags.db"), Logger.getLogger("test"));
    }

    @Test
    void everyCopyCostsFullPriceAndWearingSwapsTags() throws Exception {
        Database db = open();
        var eco = new EconomyService(db, 250_00);
        eco.join(a, "a");
        var store = new TagStore(db, eco);
        var star = new Style("star", true, null);
        var sunset = new Style(null, false, "sunset");

        assertTrue(store.buy(a, star, 100_00));
        assertTrue(store.buy(a, star, 100_00), "the same style can be bought again");
        assertFalse(store.buy(a, star, 100_00));
        assertEquals(50_00, eco.balance(a));

        assertNull(store.wear(a, star));
        assertEquals(star, store.wear(a, sunset), "the old tag comes back to be returned as an item");
        db.close();

        Database reopened = open();
        var after = new TagStore(reopened, new EconomyService(reopened, 0));
        assertEquals(sunset, after.worn(a));
        assertEquals(sunset, after.wear(a, null));
        assertNull(after.worn(a));
        reopened.close();
    }
}
