package com.saltgranule.smpcore.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class ItemEscrowTest {

    @TempDir Path dir;
    final UUID a = UUID.randomUUID();
    final UUID b = UUID.randomUUID();

    Database open() throws Exception {
        return new Database("jdbc:sqlite:" + dir.resolve("escrow.db"), Logger.getLogger("test"));
    }

    @Test
    void heldItemsSurviveACrash() throws Exception {
        Database db = open();
        var escrow = new ItemEscrow(db, id -> { }, Runnable::run);
        escrow.save(a, List.of(new byte[]{1}, new byte[]{2}), 2);
        escrow.save(a, List.of(new byte[]{1}), 1);          // changed: only the latest is kept
        escrow.save(b, List.of(new byte[]{9}), 1);
        escrow.save(b, List.of(), 0);                       // closed normally
        db.close();                                         // "crash"

        Database reopened = open();
        var after = new ItemEscrow(reopened, id -> { }, Runnable::run);
        assertEquals(1, after.takePending(a).size());
        assertTrue(after.takePending(a).isEmpty(), "returned only once");
        assertTrue(after.takePending(b).isEmpty());
        reopened.close();
    }

    /** Whichever store the server dies between, an item is in at least one of them: duplicated at worst, never lost. */
    @Test
    void writesInTheOrderThatNeverLosesItems() throws Exception {
        Database db = open();
        List<String> order = java.util.Collections.synchronizedList(new ArrayList<>());
        var escrow = new ItemEscrow(db, id -> order.add("player file"), task -> {
            order.add("escrow committed");
            task.run();
        });
        escrow.save(a, List.of(new byte[]{1}), 5);          // into the menu: escrow first, then the player file
        for (int i = 0; i < 500 && order.size() < 2; i++) Thread.sleep(10);
        assertEquals(List.of("escrow committed", "player file"), order);

        order.clear();
        escrow.save(a, List.of(), 0);                       // back to the player: the player file first, before the escrow is cleared
        assertEquals(List.of("player file"), order);
        db.close();
        assertEquals(List.of("player file"), order, "and not again after the escrow is cleared");
    }
}
