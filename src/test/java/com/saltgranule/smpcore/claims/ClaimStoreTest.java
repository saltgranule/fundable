package com.saltgranule.smpcore.claims;

import com.saltgranule.smpcore.claims.ClaimStore.Perm;
import com.saltgranule.smpcore.claims.ClaimStore.Pos;
import com.saltgranule.smpcore.claims.ClaimStore.Result;
import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.economy.EconomyService;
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
    final ClaimStore.Settings settings = new ClaimStore.Settings(5, 3, 1, 200_000, 1.5,
            EnumSet.of(Perm.BREAK, Perm.PLACE, Perm.CONTAINERS, Perm.DOORS), EnumSet.of(Perm.DOORS));

    Database open() throws Exception {
        return new Database("jdbc:sqlite:" + dir.resolve("claims.db"), Logger.getLogger("test"));
    }

    EconomyService economy(Database db) throws Exception {
        var economy = new EconomyService(db, 400_000);
        economy.join(a, "a");
        economy.join(b, "b");
        return economy;
    }

    static Pos p(int x, int z) {
        return new Pos("world", x, z);
    }

    @Test
    void sharedBalanceAcrossThreeClaims() throws Exception {
        Database db = open();
        var store = new ClaimStore(db, economy(db), settings);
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
        assertEquals(-1, store.at(p(0, 0)).color, "new claims have no colour");
        store.setColor(store.at(p(0, 0)), 0xffb3d1);
        db.close();

        store = new ClaimStore(db = open(), economy(db), settings);
        assertEquals(3, store.claims(a).size(), "claims survive a restart");
        assertEquals(0xffb3d1, store.at(p(0, 0)).color, "and so does their colour");
        assertEquals(2, store.size(store.at(p(1, 0))));
        assertNull(store.at(p(20, 20)));
        assertEquals(1, store.chunksLeft(a));

        var economy = new EconomyService(db, 400_000);
        store = new ClaimStore(db, economy, settings);
        economy.join(a, "a");
        assertEquals(200_000, store.price(a));
        assertEquals(Result.BOUGHT, store.buy(a));
        assertEquals(2, store.chunksLeft(a), "bought chunks add to the balance");
        assertEquals(300_000, store.price(a), "each extra chunk costs more");
        assertEquals(Result.NO_MONEY, store.buy(a));
        assertEquals(200_000, economy.balance(a), "a failed purchase takes nothing");
        assertEquals(2, store.chunksLeft(a));
        db.close();

        store = new ClaimStore(db = open(), economy(db), settings);
        assertEquals(2, store.chunksLeft(a), "bought chunks survive a restart");
        db.close();
    }

    @Test
    void serverClaimsAndAdminRemoval() throws Exception {
        Database db = open();
        var store = new ClaimStore(db, economy(db), settings);
        UUID server = ClaimStore.SERVER;
        for (int x = 0; x < 8; x++) assertEquals(x == 0 ? Result.CLAIMED : Result.EXTENDED, store.claim(server, p(x, 0)), "no chunk balance");
        assertEquals(Result.CLAIMED, store.claim(server, p(50, 50)));
        assertEquals(Result.CLAIMED, store.claim(server, p(60, 60)));
        assertEquals(Result.CLAIMED, store.claim(server, p(70, 70)), "no claim limit");
        assertEquals("Spawn", store.at(p(0, 0)).name);
        assertEquals(Result.TOO_CLOSE, store.claim(a, p(8, 0)), "players keep their distance from spawn");
        assertTrue(store.owners().isEmpty(), "the server never expires");

        assertEquals(Result.UNCLAIMED, store.forceUnclaim(p(3, 0)), "admins can split a claim");
        assertNull(store.forceUnclaim(p(3, 0)));
        store.delete(store.at(p(0, 0)));
        assertNull(store.at(p(7, 0)), "delete removes every chunk, on both sides of the split");
        assertNotNull(store.at(p(50, 50)), "other server claims stay");

        store.claim(a, p(-20, 0));
        store.claim(a, p(-30, 0));
        assertEquals(Set.of(a), store.owners());
        assertEquals(2, store.deleteAll(a));
        assertEquals(5, store.chunksLeft(a), "expired chunks go back to the balance");
        db.close();

        store = new ClaimStore(db = open(), economy(db), settings);
        assertNull(store.at(p(-20, 0)), "removals are saved");
        assertNull(store.at(p(0, 0)));
        db.close();
    }

    @Test
    void rolesAndBuffer() throws Exception {
        Database db = open();
        var store = new ClaimStore(db, economy(db), settings);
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

        store = new ClaimStore(db = open(), economy(db), settings);
        claim = store.at(p(0, 0));
        assertEquals(ClaimStore.Role.MEMBER, store.role(claim, b), "members survive a restart");
        assertTrue(store.setMember(claim, b, false));
        assertFalse(store.allowed(b, p(0, 0), Perm.BREAK));

        store.togglePerm(claim, ClaimStore.Role.VISITOR, Perm.SPAWNER_MOBS);
        store.rename(claim, "Public Farm");
        store.toggleFlag(claim, ClaimStore.Flag.PVP);
        assertFalse(store.flag(p(0, 0), ClaimStore.Flag.EXPLOSIONS), "flags start off");
        assertTrue(store.flag(p(5, 5), ClaimStore.Flag.EXPLOSIONS), "the wild allows everything");
        db.close();

        store = new ClaimStore(db = open(), economy(db), settings);
        assertTrue(store.allowed(b, p(0, 0), Perm.SPAWNER_MOBS), "permission toggles survive a restart");
        assertTrue(store.flag(p(0, 0), ClaimStore.Flag.PVP));
        assertEquals("Public Farm", store.at(p(0, 0)).name, "names survive a restart");
        store.unclaim(a, p(0, 0));
        assertFalse(store.exists(claim), "a removed claim can't be edited");
        db.close();
    }
}
