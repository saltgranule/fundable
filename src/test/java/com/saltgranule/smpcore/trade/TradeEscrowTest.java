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
