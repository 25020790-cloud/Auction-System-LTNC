package ddc.server.manager;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ddc.server.dao.StorageManager;
import ddc.server.model.Auction;
import ddc.server.model.AuctionStatus;
import ddc.server.model.AutoBidConfig;
import ddc.server.model.Bid;
import ddc.server.model.item.Electronics;
import ddc.server.model.user.Bidder;
import ddc.server.model.user.Seller;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AutoBidEngineTest {

    @TempDir
    Path tempDir;

    private AuctionManager auctionManager;
    private StorageManager storageManager;

    @BeforeEach
    void setUp() {
        storageManager = new StorageManager(
                tempDir.resolve("users.dat").toString(),
                tempDir.resolve("auctions.dat").toString());
        auctionManager = new AuctionManager(storageManager);
    }

    @AfterEach
    void tearDown() {
        auctionManager.stopStatusChecker();
    }

    @Test
    void registrationPlacesAutomaticBidAndPersistsConfiguration() throws Exception {
        Auction auction = createRunningAuction("registration-auction");
        Bidder bidder = createBidder("registration-bidder");
        auctionManager.addAuction(auction);

        int automaticBidCount = auctionManager.registerAutoBid(
                auction.getAuctionId(), bidder, 250.0, 50.0);

        assertEquals(1, automaticBidCount);
        assertEquals(150.0, auction.getCurrentPrice());
        assertEquals(bidder.getUserId(), lastBidder(auction).getUserId());
        List<Auction> savedAuctions = storageManager.loadAuctions();
        assertEquals(1, savedAuctions.get(0).getAutoBidConfigs().size());
    }

    @Test
    void automaticBidRespondsToManualBidButNeverExceedsMaximum() throws Exception {
        Auction auction = createRunningAuction("manual-response-auction");
        Bidder automaticBidder = createBidder("automatic-bidder");
        Bidder manualBidder = createBidder("manual-bidder");
        auctionManager.addAuction(auction);
        auctionManager.registerAutoBid(auction.getAuctionId(), automaticBidder, 300.0, 50.0);

        auctionManager.processBid(auction.getAuctionId(),
                new Bid("manual-bid-1", manualBidder, 250.0, System.currentTimeMillis()));

        assertEquals(300.0, auction.getCurrentPrice());
        assertEquals(automaticBidder.getUserId(), lastBidder(auction).getUserId());

        auctionManager.processBid(auction.getAuctionId(),
                new Bid("manual-bid-2", manualBidder, 350.0, System.currentTimeMillis()));

        assertEquals(350.0, auction.getCurrentPrice());
        assertEquals(manualBidder.getUserId(), lastBidder(auction).getUserId());
    }

    @Test
    void earlierRegistrationWinsWhenMaximumBidsAreEqual() {
        Auction auction = createRunningAuction("equal-limit-auction");
        Bidder earlierBidder = createBidder("earlier-bidder");
        Bidder laterBidder = createBidder("later-bidder");
        LocalDateTime earlierTime = LocalDateTime.of(2026, 1, 1, 10, 0);

        auction.registerAutoBid(new AutoBidConfig(
                earlierBidder, 300.0, 50.0, earlierTime));
        auction.registerAutoBid(new AutoBidConfig(
                laterBidder, 300.0, 50.0, earlierTime.plusSeconds(1)));

        int automaticBidCount = new AutoBidEngine().processAuction(auction);

        assertEquals(1, automaticBidCount);
        assertEquals(earlierBidder.getUserId(), lastBidder(auction).getUserId());
    }

    @Test
    void simultaneousAutoBidRegistrationsRespectEachMaximum() throws Exception {
        Auction auction = createRunningAuction("concurrent-auto-auction");
        Bidder lowerLimitBidder = createBidder("lower-limit-bidder");
        Bidder higherLimitBidder = createBidder("higher-limit-bidder");
        auctionManager.addAuction(auction);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Integer> lowerRegistration = executor.submit(() -> {
                ready.countDown();
                start.await();
                return auctionManager.registerAutoBid(
                        auction.getAuctionId(), lowerLimitBidder, 300.0, 50.0);
            });
            Future<Integer> higherRegistration = executor.submit(() -> {
                ready.countDown();
                start.await();
                return auctionManager.registerAutoBid(
                        auction.getAuctionId(), higherLimitBidder, 500.0, 50.0);
            });

            assertTrue(ready.await(2, TimeUnit.SECONDS));
            start.countDown();
            lowerRegistration.get(2, TimeUnit.SECONDS);
            higherRegistration.get(2, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertTrue(auction.getCurrentPrice() <= 500.0);
        assertEquals(higherLimitBidder.getUserId(), lastBidder(auction).getUserId());
    }

    private Auction createRunningAuction(String auctionId) {
        long now = System.currentTimeMillis();
        Auction auction = new Auction(auctionId,
                new Electronics("item-" + auctionId, "Laptop", "Test item",
                        100.0, "TestBrand", 12),
                new Seller("seller-" + auctionId, "seller-" + auctionId,
                        "password", auctionId + "@seller.test"),
                now - 1_000, now + 60_000);
        assertTrue(auction.setStatus(AuctionStatus.RUNNING));
        return auction;
    }

    private Bidder createBidder(String username) {
        return new Bidder("user-" + username, username, "password",
                username + "@bidder.test", 1_000.0);
    }

    private Bidder lastBidder(Auction auction) {
        List<Bid> bidHistory = auction.getBidHistory();
        return bidHistory.get(bidHistory.size() - 1).getBidder();
    }
}
