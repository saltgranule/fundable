package com.saltgranule.smpcore.tokens;

import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.economy.EconomyService;
import com.saltgranule.smpcore.tokens.TokenStore.Result;
import com.saltgranule.smpcore.tokens.TokenStore.Wand;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class TokenStoreTest {

    @TempDir Path dir;
    final UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
    final List<Wand> wands = List.of(new Wand("sell", 1_000, 2, 100));

    Database open() throws Exception {
        return new Database("jdbc:sqlite:" + dir.resolve("tokens.db"), Logger.getLogger("test"));
    }

    EconomyService economy(Database db) throws Exception {
        var economy = new EconomyService(db, 2_500);
        for (UUID id : List.of(a, b, c)) economy.join(id, id.toString().substring(0, 8));
        return economy;
    }

    @Test
    void wandStockIsPerDayOnePerPlayerAndDearerEachCopy() throws Exception {
        Database db = open();
        var economy = economy(db);
        var store = new TokenStore(db, economy, 1.5, wands);

        assertEquals(new TokenStore.Purchase(Result.OK, 1_000), store.buy(a, "sell", 1, 0));
        assertEquals(1_500, economy.balance(a));
        assertEquals(Result.ALREADY_BOUGHT, store.buy(a, "sell", 1, 0).result());
        assertEquals(1_500, store.price("sell", 1), "the second copy costs more");
        assertEquals(Result.OK, store.buy(b, "sell", 1, 0).result());
        assertEquals(Result.SOLD_OUT, store.buy(c, "sell", 1, 0).result());
        assertEquals(2_500, economy.balance(c), "a failed purchase charges nothing");

        assertEquals(1, store.restock("sell", 1, 1));
        assertEquals(Result.OK, store.buy(c, "sell", 1, 0).result());
        assertEquals(2, store.left("sell", 2), "the next day starts from the configured stock");
        assertEquals(1_000, store.price("sell", 2));
        assertEquals(Result.OK, store.buy(a, "sell", 2, 0).result(), "a new day, a new copy");
        db.close();

        Database again = open();
        var reloaded = new TokenStore(again, economy(again), 1.5, wands);
        assertEquals(0, reloaded.left("sell", 1), "sales and restocks survive a restart");
        assertEquals(1, reloaded.left("sell", 2));
        again.close();
    }

    @Test
    void wandWithoutMoneyIsNotSold() throws Exception {
        Database db = open();
        var economy = economy(db);
        var store = new TokenStore(db, economy, 1.5, List.of(new Wand("smelt", 5_000, 3, 100)));
        assertEquals(Result.NO_MONEY, store.buy(a, "smelt", 1, 0).result());
        assertEquals(3, store.left("smelt", 1));
        assertEquals(2_500, economy.balance(a));
        db.close();
    }

    @Test
    void flyTimeNeverGoesNegativeAndIsSavedOnFlush() throws Exception {
        Database db = open();
        var store = new TokenStore(db, economy(db), 1.5, wands);
        assertEquals(3_600, store.addFly(a, 3_600));
        assertEquals(3_599, store.addFly(a, -1));
        assertEquals(0, store.setFly(b, -5));
        store.flush();
        db.close();

        Database again = open();
        var reloaded = new TokenStore(again, economy(again), 1.5, wands);
        assertEquals(3_599, reloaded.flyLeft(a));
        assertEquals(0, reloaded.flyLeft(c));
        again.close();
    }
}
