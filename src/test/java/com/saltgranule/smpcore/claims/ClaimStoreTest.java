package com.saltgranule.smpcore.claims;

import com.saltgranule.smpcore.claims.ClaimStore.Perm;
import com.saltgranule.smpcore.claims.ClaimStore.Pos;
import com.saltgranule.smpcore.claims.ClaimStore.Result;
import com.saltgranule.smpcore.core.Database;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class ClaimStoreTest {

    @TempDir Path dir;
    final UUID a = UUID.randomUUID(), b = UUID.randomUUID();
    final ClaimStore.Settings settings = new ClaimStore.Settings(5, 3, 1,
            EnumSet.of(Perm.BREAK, Perm.PLACE, Perm.CONTAINERS, Perm.DOORS), EnumSet.of(Perm.DOORS));

    Database open() throws Exception {
        return new Database("jdbc:sqlite:" + dir.resolve("claims.db"), Logger.getLogger("test"));
    }

    static Pos p(int x, int z) {
        return new Pos("world", x, z);
    }

    @Test
    void sharedBalanceAcrossThreeClaims() throws Exception {
        Database db = open();
        var store = new ClaimStore(db, settings);
        assertEquals(Result.CLAIMED, store.claim(a, p(0, 0)));
        assertEquals(Result.EXTENDED, store.claim(a, p(1, 0)));
        assertEquals(Result.EXTENDED, store.claim(a, p(2, 0)));
        assertEquals(Result.CLAIMED, store.claim(a, p(10, 10)));
        assertEquals(1, store.chunksLeft(a));
        assertEquals(Result.CLAIMED, store.claim(a, p(20, 20)));
        assertEquals(Result.NO_CHUNKS, store.claim(a, p(21, 20)), "3 + 1 + 1 uses all 5");
        assertEquals(Result.TAKEN, store.claim(b, p(0, 0)));

        assertEquals(Result.SPLITS, store.unclaim(a, p(1, 0)), "a claim stays one connected area");
        assertEquals(Result.NOT_YOURS, store.unclaim(b, p(2, 0)));
        assertEquals(Result.UNCLAIMED, store.unclaim(a, p(2, 0)));
        assertEquals(1, store.chunksLeft(a), "unclaiming returns the chunk");
        assertEquals(Result.MAX_CLAIMS, store.claim(a, p(40, 40)));
        assertEquals(Result.REMOVED, store.unclaim(a, p(20, 20)));
        assertEquals(Result.CLAIMED, store.claim(a, p(40, 40)), "removing a claim frees a claim slot");
        assertEquals(Set.of("Claim 1", "Claim 2", "Claim 3"), Set.copyOf(store.claims(a).stream().map(c -> c.name).toList()));
        db.close();

        store = new ClaimStore(db = open(), settings);
        assertEquals(3, store.claims(a).size(), "claims survive a restart");
        assertEquals(2, store.size(store.at(p(1, 0))));
        assertNull(store.at(p(20, 20)));
        assertEquals(1, store.chunksLeft(a));
        db.close();
    }

    @Test
    void rolesAndBuffer() throws Exception {
        Database db = open();
        var store = new ClaimStore(db, settings);
        store.claim(a, p(0, 0));
        assertEquals(Result.TOO_CLOSE, store.claim(b, p(1, 1)), "no claiming right against someone else");
        assertEquals(Result.CLAIMED, store.claim(b, p(2, 0)));

        assertTrue(store.allowed(a, p(0, 0), Perm.CONTAINERS));
        assertFalse(store.allowed(b, p(0, 0), Perm.BREAK));
        assertTrue(store.allowed(b, p(0, 0), Perm.DOORS), "visitors get the visitor defaults");
        assertTrue(store.allowed(b, p(5, 5), Perm.BREAK), "the wild allows everything");

        var claim = store.at(p(0, 0));
        assertTrue(store.setMember(claim, b, true));
        assertFalse(store.setMember(claim, a, true), "the owner can't be a member");
        assertTrue(store.allowed(b, p(0, 0), Perm.BREAK));
        assertFalse(store.allowed(b, p(0, 0), Perm.REDSTONE), "members only get the member defaults");
        db.close();

        store = new ClaimStore(db = open(), settings);
        claim = store.at(p(0, 0));
        assertEquals(ClaimStore.Role.MEMBER, store.role(claim, b), "members survive a restart");
        assertTrue(store.setMember(claim, b, false));
        assertFalse(store.allowed(b, p(0, 0), Perm.BREAK));
        db.close();
    }
}
