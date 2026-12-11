package ddc.server.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ddc.server.exception.AuctionClosedException;
import ddc.server.exception.InvalidBidException;
import ddc.server.model.item.Art;
import ddc.server.model.item.Electronics;
import ddc.server.model.item.Item;
import ddc.server.model.item.Vehicle;
import ddc.server.model.user.Admin;
import ddc.server.model.user.Bidder;
import ddc.server.model.user.Seller;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class AuctionTest {

    private static final double STARTING_PRICE = 100.0;

    @Test
    void testPlaceBid_Success() throws InvalidBidException, AuctionClosedException {
        Auction auction = createRunningAuction();
        Bid bid = createBid("bid-1", "bidder-1", 150.0);

        assertTrue(auction.placeBid(bid));
        assertEquals(150.0, auction.getCurrentPrice());
        assertEquals(1, auction.getBidHistory().size());
        assertEquals(bid, auction.getBidHistory().get(0));
    }

    @Test
    void testPlaceBid_LowerPrice_ThrowsInvalidBidException() {
        Auction auction = createRunningAuction();

        assertThrows(InvalidBidException.class,
                () -> auction.placeBid(createBid("same-price", "bidder-1", STARTING_PRICE)));
        assertThrows(InvalidBidException.class,
                () -> auction.placeBid(createBid("lower-price", "bidder-2", 99.0)));
    }

    @Test
    void testPlaceBid_NonFiniteAmount_ThrowsInvalidBidException() {
        Auction auction = createRunningAuction();

        assertThrows(InvalidBidException.class,
                () -> auction.placeBid(createBid("nan-bid", "bidder-1", Double.NaN)));
        assertThrows(InvalidBidException.class,
                () -> auction.placeBid(createBid("infinite-bid", "bidder-2", Double.POSITIVE_INFINITY)));
    }

    @Test
    void testPlaceBid_ClosedAuction_ThrowsAuctionClosedException() {
        Auction auction = createRunningAuction();
        assertTrue(auction.setStatus(AuctionStatus.FINISHED));

        assertThrows(AuctionClosedException.class,
                () -> auction.placeBid(createBid("late-bid", "bidder-1", 150.0)));
    }

    @Test
    void testPlaceBid_AfterEndTime_ThrowsAuctionClosedException() {
        long now = System.currentTimeMillis();
        Seller seller = new Seller("ended-seller", "ended-seller", "password", "seller@example.com");
        Auction auction = new Auction(
                "ended-auction",
                new Electronics("ended-item", "Laptop", "Test item", STARTING_PRICE, "TestBrand", 12),
                seller,
                now - 10_000L,
                now - 1L);
        assertTrue(auction.setStatus(AuctionStatus.RUNNING));

        assertThrows(AuctionClosedException.class,
                () -> auction.placeBid(createBid("after-end-bid", "bidder-1", 150.0)));
    }

    @Test
    void testPlaceBid_SellerCannotBidOnOwnAuction() {
        Seller seller = new Seller("seller-1", "seller", "password", "seller@example.com");
        Auction auction = new Auction(
                "auction-owned", new Electronics("item-owned", "Laptop", "Test item",
                        STARTING_PRICE, "TestBrand", 12), seller);
        assertTrue(auction.setStatus(AuctionStatus.RUNNING));

        Bid sellerBid = new Bid("seller-bid",
                new Bidder("seller-1", "seller", "password", "seller@example.com", 1_000.0),
                150.0,
                System.currentTimeMillis());

        assertThrows(InvalidBidException.class, () -> auction.placeBid(sellerBid));
    }

    @Test
    void testConcurrentBidding() throws Exception {
        Auction auction = createRunningAuction();
        int bidderCount = 20;
        ExecutorService executor = Executors.newFixedThreadPool(bidderCount);
        CountDownLatch ready = new CountDownLatch(bidderCount);
        CountDownLatch start = new CountDownLatch(1);

        try {
            @SuppressWarnings("unchecked")
            Future<Boolean>[] results = new Future[bidderCount];

            for (int index = 0; index < bidderCount; index++) {
                int bidderNumber = index + 1;
                double amount = STARTING_PRICE + bidderNumber;
                results[index] = executor.submit(() -> {
                    ready.countDown();
                    start.await();

                    try {
                        return auction.placeBid(createBid(
                                "concurrent-bid-" + bidderNumber,
                                "concurrent-bidder-" + bidderNumber,
                                amount));
                    } catch (InvalidBidException | AuctionClosedException exception) {
                        return false;
                    }
                });
            }

            assertTrue(ready.await(2, TimeUnit.SECONDS), "All bidders must be ready before bidding");
            start.countDown();

            int acceptedBidCount = 0;
            for (Future<Boolean> result : results) {
                if (result.get(2, TimeUnit.SECONDS)) {
                    acceptedBidCount++;
                }
            }

            List<Bid> history = auction.getBidHistory();
            assertEquals(STARTING_PRICE + bidderCount, auction.getCurrentPrice());
            assertEquals(acceptedBidCount, history.size());

            double previousAmount = STARTING_PRICE;
            for (Bid bid : history) {
                assertTrue(bid.getAmount() > previousAmount,
                        "Bid history must remain strictly increasing after concurrent bids");
                previousAmount = bid.getAmount();
            }
            assertEquals(STARTING_PRICE + bidderCount, previousAmount);
        } finally {
            start.countDown();
            executor.shutdownNow();
            executor.awaitTermination(2, TimeUnit.SECONDS);
        }
    }

    @Test
    void testItemSubclassesPropertiesAndInfo() {
        Electronics electronics = new Electronics(
                "E1", "Camera", "DSLR camera", 500.0, "Canon", 24);
        assertEquals("E1", electronics.getItemId());
        assertEquals("Camera", electronics.getName());
        assertEquals("DSLR camera", electronics.getDescription());
        assertEquals(500.0, electronics.getStartingPrice());
        assertEquals("ELECTRONICS", electronics.getType());
        assertEquals("Brand: Canon, Warranty: 24 months", electronics.getInfo());

        Art art = new Art("A1", "Mona Lisa", "Oil portrait", 10_000.0, "Da Vinci", 1503);
        assertEquals("A1", art.getItemId());
        assertEquals("Mona Lisa", art.getName());
        assertEquals("Oil portrait", art.getDescription());
        assertEquals(10_000.0, art.getStartingPrice());
        assertEquals("ART", art.getType());
        assertEquals("Artist: Da Vinci, Year: 1503", art.getInfo());

        Vehicle vehicle = new Vehicle("V1", "Civic", "Sedan car", 20_000.0, "VIN999", 15_000);
        assertEquals("V1", vehicle.getItemId());
        assertEquals("Civic", vehicle.getName());
        assertEquals("Sedan car", vehicle.getDescription());
        assertEquals(20_000.0, vehicle.getStartingPrice());
        assertEquals("VEHICLE", vehicle.getType());
        assertEquals("VIN: VIN999, Mileage: 15000 km", vehicle.getInfo());
    }

    @Test
    void testAdminAndBaseUserGettersSetters() {
        Admin admin = new Admin("admin-1", "root", "secret", "admin@test.com", "ALL");

        assertEquals("admin-1", admin.getUserId());
        assertEquals("root", admin.getUserName());
        assertTrue(admin.matchesPassword("secret"));
        assertEquals("admin@test.com", admin.getEmail());
        assertTrue(admin.isActive());
        assertEquals("ALL", admin.getPermission());

        admin.setUserId("admin-2");
        admin.setUserName("superadmin");
        admin.setPassword("new-secret");
        admin.setEmail("super@test.com");
        admin.setActive(false);
        admin.setPermission("READ_ONLY");

        assertEquals("admin-2", admin.getUserId());
        assertEquals("superadmin", admin.getUserName());
        assertTrue(admin.matchesPassword("new-secret"));
        assertEquals("super@test.com", admin.getEmail());
        assertFalse(admin.isActive());
        assertEquals("READ_ONLY", admin.getPermission());
    }

    @Test
    void testBidderBalanceOperations() {
        Bidder bidder = new Bidder("b-1", "bidder1", "pass", "b1@test.com", 500.0);

        assertEquals(500.0, bidder.getBalance());
        bidder.addBalance(250.0);
        assertEquals(750.0, bidder.getBalance());

        bidder.addBalance(0.0);
        bidder.addBalance(-100.0);
        assertEquals(750.0, bidder.getBalance());

        bidder.setBalance(1_200.0);
        assertEquals(1_200.0, bidder.getBalance());
    }

    @Test
    void testSellerPostedItemsOperations() {
        Seller seller = new Seller("s-1", "seller1", "pass", "s1@test.com");

        assertTrue(seller.getPostedItemIds().isEmpty());
        seller.addPostedItemId("item-1");
        seller.addPostedItemId(null);
        seller.addPostedItemId("");
        assertEquals(List.of("item-1"), seller.getPostedItemIds());

        List<String> updatedItems = new ArrayList<>(List.of("item-2", "item-3"));
        seller.setPostedItemIds(updatedItems);
        assertEquals(updatedItems, seller.getPostedItemIds());
    }

    @Test
    void testBidGettersAndSetters() {
        Bidder firstBidder = new Bidder("b-1", "b1", "pass", "b1@test.com", 1_000.0);
        Bidder secondBidder = new Bidder("b-2", "b2", "pass", "b2@test.com", 2_000.0);
        Bid bid = new Bid("bid-1", firstBidder, 150.0, 1_000L);

        assertEquals("bid-1", bid.getBidId());
        assertSame(firstBidder, bid.getBidder());
        assertEquals(150.0, bid.getAmount());
        assertEquals(1_000L, bid.getTimestamp());

        bid.setBidId("bid-2");
        bid.setBidder(secondBidder);
        bid.setAmount(300.0);
        bid.setTimestamp(2_000L);

        assertEquals("bid-2", bid.getBidId());
        assertSame(secondBidder, bid.getBidder());
        assertEquals(300.0, bid.getAmount());
        assertEquals(2_000L, bid.getTimestamp());
    }

    private Auction createRunningAuction() {
        Item item = new Electronics(
                "item-1", "Laptop", "Test item", STARTING_PRICE, "TestBrand", 12);
        Seller seller = new Seller("seller-1", "seller", "password", "seller@example.com");
        Auction auction = new Auction("auction-1", item, seller);
        assertTrue(auction.setStatus(AuctionStatus.RUNNING));
        return auction;
    }

    private Bid createBid(String bidId, String bidderId, double amount) {
        Bidder bidder = new Bidder(
                bidderId, bidderId, "password", bidderId + "@example.com", 1_000.0);
        return new Bid(bidId, bidder, amount, System.currentTimeMillis());
    }
}
