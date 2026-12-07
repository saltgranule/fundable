package com.saltgranule.smpcore.coinflip;

import com.saltgranule.smpcore.coinflip.CoinflipTable.CoinflipException;
import com.saltgranule.smpcore.coinflip.CoinflipTable.Settings;
import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.economy.EconomyService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;
import java.util.random.RandomGenerator;

import static org.junit.jupiter.api.Assertions.*;

class CoinflipTableTest {

    static final long MIN = 60_000;
    static final Settings SETTINGS = new Settings(10_00, 1_000_000_00, 0.05, 10 * MIN, 2);
    static final RandomGenerator CREATOR_WINS = () -> -1L; // nextBoolean() == true
    static final RandomGenerator JOINER_WINS = () -> 0L;   // nextBoolean() == false

    @TempDir Path dir;
    final UUID alice = UUID.randomUUID();
    final UUID bob = UUID.randomUUID();

    Database open() throws Exception {
        return new Database("jdbc:sqlite:" + dir.resolve("cf.db"), Logger.getLogger("test"));
    }

    EconomyService economy(Database db) throws Exception {
        var eco = new EconomyService(db, 1000_00);
        eco.join(alice, "Alice");
        eco.join(bob, "Bob");
        return eco;
    }

    @Test
    void winnerGetsBothBetsMinusTaxAndStatsAreKept() throws Exception {
        Database db = open();
        var eco = economy(db);
        var cf = new CoinflipTable(db, eco, SETTINGS, JOINER_WINS);

        var flip = cf.create(alice, "Alice", 100_00, 0);
        assertEquals(900_00, eco.balance(alice));                          // held while open
        assertThrows(CoinflipException.class, () -> cf.join(alice, "Alice", flip.id()));

        var result = cf.join(bob, "Bob", flip.id());
        assertEquals(bob, result.winner());
        assertEquals(190_00, result.payout());                             // $200 pot - 5%
        assertEquals(900_00, eco.balance(alice));
        assertEquals(1090_00, eco.balance(bob));
        assertThrows(CoinflipException.class, () -> cf.join(bob, "Bob", flip.id())); // only once

        assertEquals(new CoinflipTable.Stats(1, 0, 100_00, 90_00), cf.stats(bob));
        assertEquals(new CoinflipTable.Stats(0, 1, 100_00, -100_00), cf.stats(alice));
        db.close();

        Database reopened = open();
        assertEquals(1, new CoinflipTable(reopened, new EconomyService(reopened, 0), SETTINGS, CREATOR_WINS).stats(bob).wins());
        reopened.close();
    }

    @Test
    void creatorCanWin() throws Exception {
        Database db = open();
        var eco = economy(db);
        var cf = new CoinflipTable(db, eco, SETTINGS, CREATOR_WINS);
        cf.join(bob, "Bob", cf.create(alice, "Alice", 50_00, 0).id());
        assertEquals(1045_00, eco.balance(alice));
        assertEquals(950_00, eco.balance(bob));
        db.close();
    }

    @Test
    void rulesAndRefunds() throws Exception {
        Database db = open();
        var eco = economy(db);
        var cf = new CoinflipTable(db, eco, SETTINGS, CREATOR_WINS);

        assertThrows(CoinflipException.class, () -> cf.create(alice, "Alice", 9_99, 0));     // under min
        assertThrows(CoinflipException.class, () -> cf.create(alice, "Alice", 2000_00, 0));  // can't afford
        var a = cf.create(alice, "Alice", 100_00, 0);
        var b = cf.create(alice, "Alice", 100_00, 5 * MIN);
        assertThrows(CoinflipException.class, () -> cf.create(alice, "Alice", 100_00, 0));   // max 2 open
        assertEquals(800_00, eco.balance(alice));

        assertThrows(CoinflipException.class, () -> cf.cancel(bob, a.id()));                 // not bob's
        cf.cancel(alice, a.id());
        assertEquals(900_00, eco.balance(alice));
        assertTrue(cf.expire(14 * MIN).isEmpty());                                           // b is only 9 min old
        assertEquals(1, cf.expire(15 * MIN).size());
        assertEquals(1000_00, eco.balance(alice));
        assertTrue(cf.open().isEmpty());
        assertThrows(CoinflipException.class, () -> cf.join(bob, "Bob", b.id()));

        // A flip left open by a crash is refunded on the next startup.
        cf.create(alice, "Alice", 300_00, 0);
        db.close();
        Database reopened = open();
        var eco2 = new EconomyService(reopened, 0);
        var cf2 = new CoinflipTable(reopened, eco2, SETTINGS, CREATOR_WINS);
        assertTrue(cf2.open().isEmpty());
        assertEquals(1000_00, eco2.balance(alice));
        reopened.close();
    }
}
