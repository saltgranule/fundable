package com.saltgranule.smpcore.auction;

import com.saltgranule.smpcore.auction.AuctionHouse.AuctionException;
import com.saltgranule.smpcore.auction.AuctionHouse.Settings;
import com.saltgranule.smpcore.auction.AuctionHouse.Status;
import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.economy.EconomyService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class AuctionHouseTest {

    static final long HOUR = 3_600_000;
    static final Settings SETTINGS = new Settings(0.02, 5_00, 0.05, 48 * HOUR, 2, 1_00);
    static final byte[] ITEM = {1, 2, 3};

    @TempDir Path dir;
    final UUID seller = UUID.randomUUID();
    final UUID buyer = UUID.randomUUID();

    Database open() throws Exception {
        return new Database("jdbc:sqlite:" + dir.resolve("ah.db"), Logger.getLogger("test"));
    }

    @Test
    void listBuyPaysSellerMinusTaxAndPersists() throws Exception {
        Database db = open();
        var eco = new EconomyService(db, 1000_00);
        eco.join(seller, "Seller");
        eco.join(buyer, "Buyer");
        var ah = new AuctionHouse(db, eco, SETTINGS);

        var listing = ah.create(seller, "Seller", ITEM, 100_00, 0);
        assertEquals(995_00, eco.balance(seller));                       // $5 minimum fee (2% of $100 is $2)
        assertEquals(1, ah.active(1).size());

        assertThrows(AuctionException.class, () -> ah.buy(seller, listing.id(), 1)); // own listing
        var sold = ah.buy(buyer, listing.id(), 1);
        assertArrayEquals(ITEM, sold.item());
        assertEquals(900_00, eco.balance(buyer));
        assertEquals(995_00 + 95_00, eco.balance(seller));              // 5% tax
        assertThrows(AuctionException.class, () -> ah.buy(buyer, listing.id(), 2)); // can't be bought twice
        assertTrue(ah.active(2).isEmpty());
        db.close();

        Database reopened = open();
        var reloaded = new AuctionHouse(reopened, new EconomyService(reopened, 0), SETTINGS);
        assertTrue(reloaded.ofSeller(seller).isEmpty(), "sold listings are not reloaded");
        assertEquals(listing.id() + 1, reloaded.create(seller, "Seller", ITEM, 100_00, 0).id(), "ids keep counting");
        reopened.close();
    }

    @Test
    void rejectedListingsCostNothing() throws Exception {
        Database db = open();
        var eco = new EconomyService(db, 10_00);
        eco.join(seller, "Seller");
        var ah = new AuctionHouse(db, eco, SETTINGS);

        assertThrows(AuctionException.class, () -> ah.create(seller, "Seller", ITEM, 50, 0));      // under min price
        assertThrows(AuctionException.class, () -> ah.create(seller, "Seller", ITEM, 1000_00, 0)); // $20 fee, has $10
        assertEquals(10_00, eco.balance(seller));
        assertTrue(ah.ofSeller(seller).isEmpty());

        eco.deposit(seller, 100_00, "test");
        ah.create(seller, "Seller", ITEM, 10_00, 0);
        ah.create(seller, "Seller", ITEM, 10_00, 0);
        assertThrows(AuctionException.class, () -> ah.create(seller, "Seller", ITEM, 10_00, 0)); // max 2 listings
        db.close();
    }

    @Test
    void expiredAndCancelledItemsWaitForClaimOnce() throws Exception {
        Database db = open();
        var eco = new EconomyService(db, 1000_00);
        eco.join(seller, "Seller");
        eco.join(buyer, "Buyer");
        var ah = new AuctionHouse(db, eco, SETTINGS);

        var timedOut = ah.create(seller, "Seller", ITEM, 10_00, 0);
        var cancelled = ah.create(seller, "Seller", ITEM, 10_00, 0);

        assertThrows(AuctionException.class, () -> ah.cancel(buyer, cancelled.id()));   // not theirs
        ah.cancel(seller, cancelled.id());
        assertEquals(1, ah.expire(48 * HOUR).size());
        assertThrows(AuctionException.class, () -> ah.buy(buyer, timedOut.id(), 48 * HOUR));
        assertEquals(1000_00, eco.balance(buyer));

        assertTrue(ah.ofSeller(seller).stream().allMatch(l -> l.status() == Status.EXPIRED));
        db.close();

        // Claims survive a restart, and each item can only be claimed once.
        Database reopened = open();
        var reloaded = new AuctionHouse(reopened, new EconomyService(reopened, 0), SETTINGS);
        assertEquals(2, reloaded.ofSeller(seller).size());
        assertThrows(AuctionException.class, () -> reloaded.claim(buyer, timedOut.id()));
        assertArrayEquals(ITEM, reloaded.claim(seller, timedOut.id()).item());
        assertThrows(AuctionException.class, () -> reloaded.claim(seller, timedOut.id()));
        assertEquals(1, reloaded.ofSeller(seller).size());
        reopened.close();
    }
}
