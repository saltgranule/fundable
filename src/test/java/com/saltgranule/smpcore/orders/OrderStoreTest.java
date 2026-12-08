package com.saltgranule.smpcore.orders;

import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.economy.EconomyService;
import com.saltgranule.smpcore.orders.OrderStore.Result;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class OrderStoreTest {

    @TempDir Path dir;
    final UUID buyer = UUID.randomUUID(), seller = UUID.randomUUID();
    final OrderStore.Settings settings = new OrderStore.Settings(2, 1, 10_000, 0.05, 1000);

    Database open() throws Exception {
        return new Database("jdbc:sqlite:" + dir.resolve("orders.db"), Logger.getLogger("test"));
    }

    EconomyService economy(Database db) throws Exception {
        var economy = new EconomyService(db, 100_000); // $1,000
        economy.join(buyer, "buyer");
        economy.join(seller, "seller");
        return economy;
    }

    @Test
    void escrowFillCollectCancel() throws Exception {
        Database db = open();
        var economy = economy(db);
        var store = new OrderStore(db, economy, settings);
        assertEquals(Result.NO_MONEY, store.create(buyer, "WHEAT", 1000, 101, 0), "$1,010 is more than the buyer has");
        assertEquals(100_000, economy.balance(buyer));
        assertEquals(Result.TOO_CHEAP, store.create(buyer, "WHEAT", 10, 0, 0));
        assertEquals(Result.OK, store.create(buyer, "WHEAT", 500, 100, 0));
        assertEquals(50_000, economy.balance(buyer), "the whole order is taken up front");
        int id = store.open(0).getFirst().id;

        assertEquals(0, store.fill(id, buyer, 10, 0), "can't fill your own order");
        assertEquals(200, store.fill(id, seller, 200, 0));
        assertEquals(100_000 + 19_000, economy.balance(seller), "paid $200 minus 5% tax");
        assertEquals(300, store.fill(id, seller, 999, 0), "only what's left is taken");
        assertFalse(store.get(id).open());
        assertEquals(0, store.fill(id, seller, 1, 0));

        assertEquals(64, store.collect(id, buyer, 64));
        assertEquals(0, store.collect(id, seller, 64), "only the buyer collects");
        assertEquals(436, store.collect(id, buyer, 10_000));
        assertNull(store.get(id), "a finished, collected order is removed");

        assertEquals(Result.OK, store.create(buyer, "CARROT", 100, 10, 0));
        assertEquals(Result.OK, store.create(buyer, "BONE", 100, 10, 0));
        assertEquals(Result.LIMIT, store.create(buyer, "STRING", 1, 10, 0));
        int carrots = store.open(0).stream().filter(o -> o.item.equals("CARROT")).findFirst().orElseThrow().id;
        store.fill(carrots, seller, 40, 0);
        assertEquals(Result.GONE, store.cancel(carrots, seller));
        long before = economy.balance(buyer);
        assertEquals(Result.OK, store.cancel(carrots, buyer));
        assertEquals(before + 600, economy.balance(buyer), "the undelivered 60 are refunded");
        assertEquals(40, store.get(carrots).waiting(), "delivered items stay collectable");
        db.close();

        db = open();
        economy = economy(db);
        store = new OrderStore(db, economy, settings);
        assertEquals(40, store.get(carrots).waiting(), "orders survive a restart");
        assertEquals(1, store.open(0).size());
        before = economy.balance(buyer);
        assertEquals(1, store.expire(1000).size());
        assertEquals(before + 1000, economy.balance(buyer), "expired orders are refunded");
        assertNull(store.get(carrots + 1), "an expired order with nothing delivered is removed");
        assertTrue(store.open(1000).isEmpty());
        db.close();
    }
}
