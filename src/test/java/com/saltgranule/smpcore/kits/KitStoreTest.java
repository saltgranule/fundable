package com.saltgranule.smpcore.kits;

import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.economy.EconomyService;
import com.saltgranule.smpcore.kits.KitStore.Kit;
import com.saltgranule.smpcore.kits.KitStore.Result;
import com.saltgranule.smpcore.kits.KitStore.Tier;
import com.saltgranule.smpcore.kits.KitStore.TierSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class KitStoreTest {

    @TempDir Path dir;
    final UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();

    Database open() throws Exception {
        return new Database("jdbc:sqlite:" + dir.resolve("kits.db"), Logger.getLogger("test"));
    }

    KitStore store(Database db, EconomyService economy, int perDay, List<Kit> kits) throws Exception {
        var tiers = Map.of(Tier.RARE, new TierSettings(10, 2), Tier.EPIC, new TierSettings(10, 1), Tier.LEGENDARY, new TierSettings(10, 1));
        return new KitStore(db, economy, new KitStore.Settings(perDay, 2.0, tiers), kits, new Random(7));
    }

    EconomyService economy(Database db) throws Exception {
        var economy = new EconomyService(db, 2_500);
        for (UUID id : List.of(a, b, c)) economy.join(id, id.toString().substring(0, 8));
        return economy;
    }

    @Test
    void rotationIsSavedAndNeverRepeatsYesterday() throws Exception {
        var kits = List.of(new Kit("r1", Tier.RARE, 1000), new Kit("r2", Tier.RARE, 1000), new Kit("r3", Tier.RARE, 1000),
                new Kit("e1", Tier.EPIC, 1000));
        Database db = open();
        var store = store(db, economy(db), 2, kits);
        List<String> day1 = store.today(1);
        assertEquals(2, day1.size());
        for (int day = 2; day < 30; day++) {
            List<String> yesterday = store.today(day - 1);
            assertTrue(store.today(day).stream().noneMatch(yesterday::contains), "day " + day + " repeats yesterday");
        }
        db.close();

        Database again = open();
        assertEquals(day1, store(again, economy(again), 2, kits).today(1), "a restart keeps the day's kits");
        again.close();

        Database renamed = open();
        assertEquals(List.of("n1"), store(renamed, economy(renamed), 2, List.of(new Kit("n1", Tier.RARE, 1000))).today(1),
                "a day whose kits were all removed is drawn again from the new ones");
        renamed.close();

        Database partly = open();
        var mixed = List.of(new Kit(day1.getFirst(), Tier.RARE, 1000), new Kit("n2", Tier.RARE, 1000), new Kit("n3", Tier.RARE, 1000));
        assertEquals(2, store(partly, economy(partly), 2, mixed).today(1).size(), "a day with one kit renamed is drawn again, not left short");
        partly.close();
    }

    @Test
    void legendaryStockCarriesOverUntilRestocked() throws Exception {
        Database db = open();
        var economy = economy(db);
        var store = store(db, economy, 2, List.of(new Kit("l1", Tier.LEGENDARY, 1000), new Kit("r1", Tier.RARE, 1000)));
        assertTrue(store.today(1).contains("l1"));
        assertEquals(Result.OK, store.buy(a, "l1", 1, 0).result());
        assertEquals(0, store.left("l1", 1));
        assertEquals(Result.SOLD_OUT, store.check(b, "l1", 1), "a sold-out Legendary stays on show, sold out");
        assertEquals(List.of("r1"), store.today(3), "an empty Legendary isn't drawn");
        assertEquals(0, store.left("l1", 5), "Legendary stock doesn't refill with a new day");
        assertEquals(1, store.restock("l1", 1));
        assertEquals(List.of("l1"), store.today(4), "restocked, it's back in the rotation");
        db.close();
    }

    @Test
    void stockLimitPriceAndMoney() throws Exception {
        Database db = open();
        var economy = economy(db);
        var store = store(db, economy, 1, List.of(new Kit("r1", Tier.RARE, 1000)));

        var first = store.buy(a, "r1", 1, 0);
        assertEquals(new KitStore.Purchase(Result.OK, 1, 1000), first);
        assertEquals(1_500, economy.balance(a));
        assertEquals(Result.ALREADY_BOUGHT, store.buy(a, "r1", 1, 0).result(), "one copy per player per appearance");
        assertEquals(2000, store.price("r1", 1), "each copy costs more than the last");
        assertEquals(new KitStore.Purchase(Result.OK, 2, 2000), store.buy(b, "r1", 1, 0));
        assertEquals(Result.SOLD_OUT, store.buy(c, "r1", 1, 0).result());

        assertEquals(Result.NOT_TODAY, store.buy(c, "r1", 2, 0).result(), "not drawn the day after");
        assertEquals(2, store.left("r1", 3), "stock refills on the next appearance");
        assertEquals(1000, store.price("r1", 3), "and the price resets");
        assertEquals(3, store.buy(c, "r1", 3, 0).serial(), "serials keep counting across appearances");

        assertEquals(Result.NO_MONEY, store.buy(a, "r1", 3, 0).result(), "$20 is more than the $15 left");
        assertEquals(1_500, economy.balance(a), "a failed buy charges nothing");
        assertEquals(1, store.left("r1", 3), "and records no sale");

        assertEquals(4, store.grant(a, "r1", 0), "an admin's copy takes the next serial");
        assertEquals(1, store.left("r1", 3), "but no stock");
        assertFalse(store.bought(a, "r1", 3));

        assertEquals(4, store.clear("r1"), "every copy sold or given is forgotten");
        assertEquals(2, store.left("r1", 3), "today's copies are back");
        assertEquals(1, store.grant(a, "r1", 0), "the next copy is #1 again");
        db.close();
    }
}
