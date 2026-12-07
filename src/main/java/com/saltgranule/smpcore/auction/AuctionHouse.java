package com.saltgranule.smpcore.auction;

import com.saltgranule.smpcore.core.Database;
import com.saltgranule.smpcore.economy.EconomyService;
import com.saltgranule.smpcore.economy.Money;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Fixed-price auction house. Items are opaque bytes here (serialized by the caller), so this class has no
 * Bukkit dependency and is fully testable. Call only from the main thread: each method is one atomic step.
 *
 * Life of a listing: ACTIVE → SOLD (seller paid at once, even offline)
 *                    ACTIVE → EXPIRED (timed out or cancelled; waits in the seller's claim list) → CLAIMED
 */
public final class AuctionHouse {

    public enum Status { ACTIVE, SOLD, EXPIRED, CLAIMED }

    public record Listing(long id, UUID seller, String sellerName, byte[] item, long price, long created, long expires, Status status) {
        Listing with(Status s) { return new Listing(id, seller, sellerName, item, price, created, expires, s); }
    }

    public record Settings(double feeRate, long minFee, double taxRate, long durationMs, int maxListings, long minPrice) { }

    /** A rule was broken; the message is shown to the player as-is. */
    public static final class AuctionException extends RuntimeException {
        public AuctionException(String message) { super(message); }
    }

    // ACTIVE and EXPIRED listings only; SOLD/CLAIMED ones live in the database as history.
    private final Map<Long, Listing> open = new LinkedHashMap<>();
    private final Database db;
    private final EconomyService economy;
    private final Settings settings;
    private long nextId;

    public AuctionHouse(Database db, EconomyService economy, Settings settings) throws SQLException {
        this.db = db;
        this.economy = economy;
        this.settings = settings;
        db.runNow(conn -> {
            try (var st = conn.createStatement()) {
                st.execute("""
                    CREATE TABLE IF NOT EXISTS auction_listings (
                        id          INTEGER PRIMARY KEY,
                        seller      TEXT NOT NULL,
                        seller_name TEXT NOT NULL,
                        item        BLOB NOT NULL,
                        price       INTEGER NOT NULL,
                        created     INTEGER NOT NULL,
                        expires     INTEGER NOT NULL,
                        status      TEXT NOT NULL,
                        buyer       TEXT)""");
                try (var rs = st.executeQuery("SELECT COALESCE(MAX(id), 0) FROM auction_listings")) {
                    nextId = rs.getLong(1) + 1;
                }
                try (var rs = st.executeQuery("""
                        SELECT id, seller, seller_name, item, price, created, expires, status
                        FROM auction_listings WHERE status IN ('ACTIVE', 'EXPIRED') ORDER BY id""")) {
                    while (rs.next()) {
                        var l = new Listing(rs.getLong(1), UUID.fromString(rs.getString(2)), rs.getString(3), rs.getBytes(4),
                                rs.getLong(5), rs.getLong(6), rs.getLong(7), Status.valueOf(rs.getString(8)));
                        open.put(l.id(), l);
                    }
                }
            }
        });
    }

    public long fee(long price) {
        return Math.max(settings.minFee(), (long) Math.ceil(price * settings.feeRate()));
    }

    public long tax(long price) {
        return (long) Math.floor(price * settings.taxRate());
    }

    /**
     * Charges the listing fee and creates the listing. The caller must remove the item from the player
     * right after this returns (same tick), which is what makes it escrow.
     */
    public Listing create(UUID seller, String sellerName, byte[] item, long price, long now) {
        if (price < settings.minPrice()) throw new AuctionException("The minimum price is " + Money.format(settings.minPrice()) + ".");
        long mine = open.values().stream().filter(l -> l.seller().equals(seller) && l.status() == Status.ACTIVE).count();
        if (mine >= settings.maxListings()) throw new AuctionException("You already have " + mine + " active listings (max " + settings.maxListings() + ").");
        long fee = fee(price);
        if (!economy.withdraw(seller, fee, "ah listing fee for #" + nextId)) {
            throw new AuctionException("The listing fee is " + Money.format(fee) + " and you can't afford it.");
        }
        var listing = new Listing(nextId++, seller, sellerName, item, price, now, now + settings.durationMs(), Status.ACTIVE);
        open.put(listing.id(), listing);
        db.write(conn -> {
            try (var ps = conn.prepareStatement("""
                    INSERT INTO auction_listings (id, seller, seller_name, item, price, created, expires, status)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)""")) {
                ps.setLong(1, listing.id());
                ps.setString(2, seller.toString());
                ps.setString(3, sellerName);
                ps.setBytes(4, item);
                ps.setLong(5, price);
                ps.setLong(6, listing.created());
                ps.setLong(7, listing.expires());
                ps.setString(8, Status.ACTIVE.name());
                ps.executeUpdate();
            }
        });
        return listing;
    }

    /**
     * Buyer pays, seller gets price minus tax, listing becomes SOLD. The caller must check the buyer has
     * inventory space before calling, and hand over the returned listing's item right after.
     */
    public Listing buy(UUID buyer, long id, long now) {
        Listing l = open.get(id);
        if (l == null || l.status() != Status.ACTIVE || now >= l.expires()) throw new AuctionException("That listing is no longer available.");
        if (l.seller().equals(buyer)) throw new AuctionException("You can't buy your own listing.");
        if (!economy.withdraw(buyer, l.price(), "ah buy #" + id)) throw new AuctionException("You need " + Money.format(l.price()) + ".");
        long payout = l.price() - tax(l.price());
        if (payout > 0 && !economy.deposit(l.seller(), payout, "ah sold #" + id)) {
            economy.deposit(buyer, l.price(), "ah refund #" + id); // seller balance would overflow; undo
            throw new AuctionException("The sale could not be completed.");
        }
        open.remove(id);
        updateStatus(id, Status.SOLD, buyer);
        return l.with(Status.SOLD);
    }

    /** Seller takes an active listing down; the item moves to their claim list. The fee is not refunded. */
    public Listing cancel(UUID seller, long id) {
        Listing l = open.get(id);
        if (l == null || l.status() != Status.ACTIVE || !l.seller().equals(seller)) throw new AuctionException("That listing is no longer active.");
        return moveTo(l, Status.EXPIRED);
    }

    /** The seller takes back an expired item. The caller must check inventory space first and give the item after. */
    public Listing claim(UUID seller, long id) {
        Listing l = open.get(id);
        if (l == null || l.status() != Status.EXPIRED || !l.seller().equals(seller)) throw new AuctionException("Nothing to claim there.");
        open.remove(id);
        updateStatus(id, Status.CLAIMED, null);
        return l.with(Status.CLAIMED);
    }

    /** Moves timed-out listings to their sellers' claim lists. Returns the ones that expired now. */
    public List<Listing> expire(long now) {
        List<Listing> expired = new ArrayList<>();
        for (Listing l : List.copyOf(open.values())) {
            if (l.status() == Status.ACTIVE && now >= l.expires()) expired.add(moveTo(l, Status.EXPIRED));
        }
        return expired;
    }

    /** Active listings for the market, newest first. */
    public List<Listing> active(long now) {
        return open.values().stream()
                .filter(l -> l.status() == Status.ACTIVE && now < l.expires())
                .sorted(Comparator.comparingLong(Listing::id).reversed())
                .toList();
    }

    /** A seller's active and expired (claimable) listings. */
    public List<Listing> ofSeller(UUID seller) {
        return open.values().stream().filter(l -> l.seller().equals(seller)).toList();
    }

    private Listing moveTo(Listing l, Status status) {
        Listing moved = l.with(status);
        open.put(l.id(), moved);
        updateStatus(l.id(), status, null);
        return moved;
    }

    private void updateStatus(long id, Status status, UUID buyer) {
        db.write(conn -> {
            try (var ps = conn.prepareStatement("UPDATE auction_listings SET status = ?, buyer = COALESCE(?, buyer) WHERE id = ?")) {
                ps.setString(1, status.name());
                ps.setString(2, buyer == null ? null : buyer.toString());
                ps.setLong(3, id);
                ps.executeUpdate();
            }
        });
    }
}
