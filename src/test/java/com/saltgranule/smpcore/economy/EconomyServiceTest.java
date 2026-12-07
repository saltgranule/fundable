package com.saltgranule.smpcore.economy;

import com.saltgranule.smpcore.core.Database;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class EconomyServiceTest {

    @TempDir Path dir;
    final UUID alice = UUID.randomUUID();
    final UUID bob = UUID.randomUUID();

    Database open() throws Exception {
        return new Database("jdbc:sqlite:" + dir.resolve("test.db"), Logger.getLogger("test"));
    }

    @Test
    void transfersAreAllOrNothingAndPersist() throws Exception {
        Database db = open();
        var eco = new EconomyService(db, 500_00);
        eco.join(alice, "Alice");
        eco.join(bob, "Bob");

        assertTrue(eco.transfer(alice, bob, 200_00, "test"));
        assertEquals(300_00, eco.balance(alice));
        assertEquals(700_00, eco.balance(bob));

        assertFalse(eco.transfer(alice, bob, 300_01, "too much"));
        assertFalse(eco.transfer(alice, alice, 1, "self"));
        assertFalse(eco.transfer(alice, bob, 0, "zero"));
        assertFalse(eco.transfer(alice, bob, -5, "negative"));
        assertFalse(eco.transfer(alice, UUID.randomUUID(), 1, "unknown"));
        assertEquals(300_00, eco.balance(alice));
        assertEquals(700_00, eco.balance(bob));

        assertTrue(eco.set(bob, Long.MAX_VALUE, "max"));
        assertFalse(eco.transfer(alice, bob, 1, "overflow"));
        assertFalse(eco.deposit(bob, 1, "overflow"));
        assertEquals(300_00, eco.balance(alice));

        assertTrue(eco.withdraw(alice, 300_00, "all"));
        assertFalse(eco.withdraw(alice, 1, "empty"));
        db.close();

        // Reload from disk: balances and the audit log survived.
        Database reopened = open();
        var reloaded = new EconomyService(reopened, 500_00);
        assertEquals(0, reloaded.balance(alice));
        assertEquals(Long.MAX_VALUE, reloaded.balance(bob));
        assertEquals(bob, reloaded.find("bOb").orElseThrow().id());
        int[] rows = {0};
        reopened.runNow(c -> {
            try (var rs = c.createStatement().executeQuery("SELECT COUNT(*) FROM transactions")) { rows[0] = rs.getInt(1); }
        });
        assertEquals(5, rows[0]); // 2 creates, 1 transfer, 1 set, 1 withdraw
        reopened.close();
    }

    @Test
    void rejoinKeepsBalanceAndUpdatesName() throws Exception {
        Database db = open();
        var eco = new EconomyService(db, 500_00);
        eco.join(alice, "Alice");
        eco.withdraw(alice, 100_00, "test");
        eco.join(alice, "Alice2");
        assertEquals(400_00, eco.balance(alice));
        assertTrue(eco.find("Alice2").isPresent());
        assertEquals("Alice2", eco.top().getFirst().name());
        db.close();
    }

    @Test
    void moneyParsesAndFormats() {
        assertEquals(1250, Money.parse("12.5"));
        assertEquals(100_000_00, Money.parse("100,000"));
        assertThrows(IllegalArgumentException.class, () -> Money.parse("1.001"));
        assertThrows(IllegalArgumentException.class, () -> Money.parse("abc"));
        assertEquals("$12,450.00", Money.format(1_245_000));
    }
}
