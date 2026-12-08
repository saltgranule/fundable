package com.saltgranule.smpcore.chestshops;

import com.saltgranule.smpcore.chestshops.ChestShopStore.Key;
import com.saltgranule.smpcore.chestshops.ChestShopStore.Result;
import com.saltgranule.smpcore.chestshops.ChestShopStore.Settings;
import com.saltgranule.smpcore.chestshops.ChestShopStore.Shop;
import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.economy.EconomyService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class ChestShopStoreTest {

    @TempDir Path dir;
    final UUID owner = UUID.randomUUID();
    final UUID customer = UUID.randomUUID();
    final Settings settings = new Settings(2, 0.05, 1);
    final byte[] wheat = {1, 2, 3};

    Database open() throws Exception {
        return new Database("jdbc:sqlite:" + dir.resolve("test.db"), Logger.getLogger("test"));
    }

    static Key k(int x) {
        return new Key("world", x, 64, 0);
    }

    Shop create(ChestShopStore store, int x, long price, boolean selling) {
        var out = new ArrayList<Shop>();
        assertEquals(Result.OK, store.create(owner, k(x), k(x + 1000), wheat, 16, price, selling, out));
        return out.getFirst();
    }

    @Test
    void tradesMoveMoneyWithTaxOrNothing() throws Exception {
        Database db = open();
        var eco = new EconomyService(db, 100_00);
        eco.join(owner, "Owner");
        eco.join(customer, "Customer");
        var store = new ChestShopStore(db, eco, settings);

        Shop selling = create(store, 0, 10_00, true);
        assertTrue(store.pay(selling, customer, 3, "48 wheat"));
        assertEquals(70_00, eco.balance(customer), "the customer pays 3 x $10");
        assertEquals(128_50, eco.balance(owner), "the owner gets it minus 5% tax");
        assertFalse(store.pay(selling, customer, 8, "128 wheat"), "$80 is more than the $70 left");
        assertEquals(70_00, eco.balance(customer));

        Shop buying = create(store, 1, 50_00, false);
        assertTrue(store.pay(buying, customer, 2, "32 wheat"));
        assertEquals(28_50, eco.balance(owner), "a buying shop's owner pays");
        assertEquals(165_00, eco.balance(customer), "the seller gets it minus tax");
        assertFalse(store.pay(buying, customer, 1, "16 wheat"), "the owner can't afford another");
        assertFalse(store.pay(selling, owner, 1, "own shop"), "nobody trades with their own shop");
        assertFalse(store.pay(selling, customer, Integer.MAX_VALUE, "overflow"));
        db.close();
    }

    @Test
    void limitsAndRestarts() throws Exception {
        Database db = open();
        var eco = new EconomyService(db, 0);
        var store = new ChestShopStore(db, eco, settings);
        var out = new ArrayList<Shop>();
        Shop first = create(store, 0, 5, true);
        assertEquals(Result.ALREADY_A_SHOP, store.create(owner, k(0), k(5000), wheat, 1, 5, true, out));
        assertEquals(Result.PRICE_TOO_LOW, store.create(owner, k(2), k(2002), wheat, 1, 0, true, out));
        assertEquals(Result.BAD_AMOUNT, store.create(owner, k(2), k(2002), wheat, 65, 5, true, out));
        create(store, 3, 5, false);
        assertEquals(Result.TOO_MANY, store.create(owner, k(4), k(4004), wheat, 1, 5, true, out), "2 shops each");
        assertTrue(out.isEmpty());
        db.close();

        store = new ChestShopStore(db = open(), eco, settings);
        assertEquals(2, store.owned(owner).size(), "shops survive a restart");
        Shop loaded = store.at(k(1000));
        assertEquals(first.id(), loaded.id(), "found by its sign too");
        assertArrayEquals(wheat, loaded.item());
        store.remove(loaded);
        assertNull(store.at(k(0)));
        db.close();
        assertEquals(1, new ChestShopStore(db = open(), eco, settings).owned(owner).size(), "removal is saved");
        db.close();
    }

    @Test
    void awayTotalsAddUpAndAreToldOnce() throws Exception {
        Database db = open();
        var eco = new EconomyService(db, 0);
        var store = new ChestShopStore(db, eco, settings);
        store.addAway(owner, new ChestShopStore.Away(950, 1, 0, 0));
        store.addAway(owner, new ChestShopStore.Away(1900, 2, 500, 1));
        db.close();
        store = new ChestShopStore(db = open(), eco, settings);
        assertEquals(new ChestShopStore.Away(2850, 3, 500, 1), store.takeAway(owner), "totals survive a restart");
        assertNull(store.takeAway(owner), "and are only told once");
        db.close();
        assertNull(new ChestShopStore(db = open(), eco, settings).takeAway(owner), "taking them is saved");
        db.close();
    }
}
