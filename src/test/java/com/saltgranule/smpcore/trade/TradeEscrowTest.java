package com.saltgranule.smpcore.trade;

import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.economy.EconomyService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class TradeEscrowTest {

    @TempDir Path dir;
    final UUID a = UUID.randomUUID();
    final UUID b = UUID.randomUUID();

    Database open() throws Exception {
        return new Database("jdbc:sqlite:" + dir.resolve("trade.db"), Logger.getLogger("test"));
    }

    @Test
    void offeredItemsSurviveACrashAndAreReturnedOnce() throws Exception {
        Database db = open();
        var escrow = new TradeEscrow(db);
        escrow.save(a, List.of(new byte[]{1}, new byte[]{2}));
        escrow.save(a, List.of(new byte[]{1}));          // offer changed: only the latest is kept
        escrow.save(b, List.of(new byte[]{9}));
        escrow.save(b, List.of());                       // trade finished normally
        db.close();                                      // "crash"

        Database reopened = open();
        var after = new TradeEscrow(reopened);
        assertEquals(1, after.takePending(a).size());
        assertTrue(after.takePending(a).isEmpty(), "returned only once");
        assertTrue(after.takePending(b).isEmpty());
        reopened.close();

        Database third = open();
        assertTrue(new TradeEscrow(third).takePending(a).isEmpty(), "cleared in the database too");
        third.close();
    }

    @Test
    void moneySwapIsAllOrNothing() throws Exception {
        Database db = open();
        var eco = new EconomyService(db, 100_00);
        eco.join(a, "A");
        eco.join(b, "B");

        assertTrue(TradeEscrow.settle(eco, a, b, 30_00, 10_00));
        assertEquals(80_00, eco.balance(a));
        assertEquals(120_00, eco.balance(b));

        assertFalse(TradeEscrow.settle(eco, a, b, 80_01, 0));     // a can't cover it
        assertFalse(TradeEscrow.settle(eco, a, b, 0, 120_01));    // b can't cover it
        assertEquals(80_00, eco.balance(a));
        assertEquals(120_00, eco.balance(b));
        db.close();
    }
}
