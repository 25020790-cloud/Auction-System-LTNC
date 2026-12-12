package ddc.server.manager;

import ddc.server.dao.StorageManager;
import ddc.server.exception.AuthenticationException;
import ddc.server.model.Auction;
import ddc.server.model.AuctionStatus;
import ddc.server.model.Bid;
import ddc.server.model.item.Electronics;
import ddc.server.model.user.Bidder;
import ddc.server.model.user.Seller;
import ddc.server.model.user.User;
import ddc.server.network.ClientHandler;
import ddc.server.network.Request;
import ddc.server.network.Response;
import ddc.server.network.UserView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class AuctionManagerTest {

    @TempDir
    Path tempDir;

    private AuctionManager manager;

    @BeforeEach
    void setUp() {
        manager = new AuctionManager(new StorageManager(
                tempDir.resolve("manager-users.dat").toString(),
                tempDir.resolve("manager-auctions.dat").toString()));
    }

    @AfterEach
    void tearDown() {
        manager.stopStatusChecker();
    }

    @Test
    void testAuthenticateUser_Success() throws AuthenticationException {
        String suffix = uniqueSuffix();
        User user = new Bidder("user-" + suffix, "bidder-" + suffix,
                "correct-password", "bidder-" + suffix + "@example.com", 1_000.0);
        manager.addUser(user);

        User authenticatedUser = manager.authenticateUser(user.getUserName(), "correct-password");

        assertSame(user, authenticatedUser);
    }

    @Test
    void testBidInLast29SecondsExtendsAuctionBy60Seconds() throws Exception {
        String suffix = uniqueSuffix();
        Bidder bidder = new Bidder("sniping-user-" + suffix, "sniping-bidder-" + suffix,
                "password", "sniping-" + suffix + "@example.com", 1_000.0);
        long endTime = System.currentTimeMillis() + 10_000;
        Auction auction = new Auction("sniping-auction-" + suffix,
                new Electronics("sniping-item-" + suffix, "Laptop", "Test item",
                        100.0, "TestBrand", 12),
                new Seller("sniping-seller-" + suffix, "sniping-seller-" + suffix,
                        "password", "seller-" + suffix + "@example.com"),
                System.currentTimeMillis() - 1_000, endTime);
        assertTrue(auction.setStatus(AuctionStatus.RUNNING));
        manager.addAuction(auction);

        long bidTimestamp = endTime - 29_000;
        manager.processBid(auction.getAuctionId(),
                new Bid("sniping-bid-" + suffix, bidder, 150.0, bidTimestamp));

        assertEquals(endTime + 60_000, auction.getEndTime());
    }

    @Test
    void testAuthenticateUser_WrongPassword() {
        String suffix = uniqueSuffix();
        User user = new Bidder("user-" + suffix, "bidder-" + suffix,
                "correct-password", "bidder-" + suffix + "@example.com", 1_000.0);
        manager.addUser(user);

        assertThrows(AuthenticationException.class,
                () -> manager.authenticateUser(user.getUserName(), "wrong-password"));
    }

    @Test
    void testAuthenticateInactiveUser() {
        String suffix = uniqueSuffix();
        User user = new Bidder("inactive-user-" + suffix, "inactive-bidder-" + suffix,
                "correct-password", "inactive-" + suffix + "@example.com", 1_000.0);
        user.setActive(false);
        manager.addUser(user);

        assertThrows(AuthenticationException.class,
                () -> manager.authenticateUser(user.getUserName(), "correct-password"));
    }

    @Test
    void testAutomaticStatusTransition() throws InterruptedException {
        String suffix = uniqueSuffix();
        long now = System.currentTimeMillis();

        Auction auctionThatStarts = new Auction(
                "start-" + suffix,
                new Electronics("item-start-" + suffix, "Laptop", "Test item", 100.0, "TestBrand", 12),
                new Seller("seller-start-" + suffix, "seller-start-" + suffix, "password", "seller@example.com"),
                now + 100,
                Long.MAX_VALUE);
        Seller finishingSeller = new Seller(
                "seller-finish-" + suffix,
                "seller-finish-" + suffix,
                "password",
                "seller@example.com");
        Auction auctionThatFinishes = new Auction(
                "finish-" + suffix,
                new Electronics("item-finish-" + suffix, "Phone", "Test item", 100.0, "TestBrand", 12),
                finishingSeller,
                now - 1_000,
                now + 1_000);

        // A successful auction is automatically paid; an expired auction without bids is canceled.
        assertTrue(auctionThatFinishes.setStatus(AuctionStatus.RUNNING));
        Bidder finishingBidder = new Bidder(
                "finishing-bidder-" + suffix,
                "finishing-bidder-" + suffix,
                "password",
                "finishing-bidder@example.com",
                1_000.0);
        auctionThatFinishes.setCurrentPrice(150.0);
        auctionThatFinishes.setBidHistory(List.of(new Bid(
                "finishing-bid-" + suffix,
                finishingBidder,
                150.0,
                now)));

        manager.addAuction(auctionThatStarts);
        manager.addAuction(auctionThatFinishes);
        manager.startStatusChecker();

        awaitStatus(auctionThatStarts, AuctionStatus.RUNNING);
        awaitStatus(auctionThatFinishes, AuctionStatus.PAID);
        assertEquals(850.0, finishingBidder.getBalance());
        assertEquals(100_000_150.0, finishingSeller.getBalance());
    }

    @Test
    void testExpiredAuctionWithoutBidsIsCanceled() {
        String suffix = uniqueSuffix();
        long now = System.currentTimeMillis();
        Auction auction = new Auction(
                "no-bid-" + suffix,
                new Electronics("no-bid-item-" + suffix, "Laptop", "Test item",
                        100.0, "TestBrand", 12),
                new Seller("no-bid-seller-" + suffix, "no-bid-seller-" + suffix,
                        "password", "seller@example.com"),
                now - 2_000,
                now - 1_000);
        manager.addAuction(auction);

        manager.checkAuctionStatuses();

        assertEquals(AuctionStatus.CANCELED, auction.getStatus());
    }

    @Test
    void testConfirmPaymentAndCancelAuctionFollowFinalStateRules() {
        String suffix = uniqueSuffix();
        Auction paidAuction = new Auction(
                "paid-" + suffix,
                new Electronics("paid-item-" + suffix, "Laptop", "Test item",
                        100.0, "TestBrand", 12),
                new Seller("paid-seller-" + suffix, "paid-seller-" + suffix,
                        "password", "seller@example.com"));
        assertTrue(paidAuction.setStatus(AuctionStatus.RUNNING));
        assertTrue(paidAuction.setStatus(AuctionStatus.FINISHED));
        manager.addAuction(paidAuction);

        assertTrue(manager.confirmPayment(paidAuction.getAuctionId()));
        assertEquals(AuctionStatus.PAID, paidAuction.getStatus());
        assertFalse(manager.cancelAuction(paidAuction.getAuctionId()));

        Auction canceledAuction = new Auction(
                "canceled-" + suffix,
                new Electronics("canceled-item-" + suffix, "Phone", "Test item",
                        100.0, "TestBrand", 12),
                new Seller("canceled-seller-" + suffix, "canceled-seller-" + suffix,
                        "password", "seller@example.com"));
        assertTrue(canceledAuction.setStatus(AuctionStatus.RUNNING));
        assertTrue(canceledAuction.setStatus(AuctionStatus.FINISHED));
        manager.addAuction(canceledAuction);

        assertTrue(manager.cancelAuction(canceledAuction.getAuctionId()));
        assertEquals(AuctionStatus.CANCELED, canceledAuction.getStatus());
        assertFalse(manager.confirmPayment(canceledAuction.getAuctionId()));
    }

    @Test
    void testUpdateAndDeleteAreAllowedOnlyForOpenAuctionsWithoutBids() {
        String suffix = uniqueSuffix();
        Auction editableAuction = new Auction(
                "editable-" + suffix,
                new Electronics("editable-item-" + suffix, "Old laptop", "Test item",
                        100.0, "TestBrand", 12),
                new Seller("editable-seller-" + suffix, "editable-seller-" + suffix,
                        "password", "seller@example.com"),
                System.currentTimeMillis() + 60_000,
                Long.MAX_VALUE);
        manager.addAuction(editableAuction);

        Auction replacementAuction = new Auction(
                editableAuction.getAuctionId(),
                new Electronics("replacement-item-" + suffix, "New laptop", "Updated item",
                        200.0, "NewBrand", 24),
                editableAuction.getSeller(),
                editableAuction.getStartTime(),
                editableAuction.getEndTime());
        assertTrue(manager.updateAuction(replacementAuction));
        assertEquals("New laptop", manager.getAuctionById(editableAuction.getAuctionId())
                .getItem().getName());
        assertTrue(manager.deleteAuction(editableAuction.getAuctionId()));
        assertNull(manager.getAuctionById(editableAuction.getAuctionId()));

        Auction runningAuction = new Auction(
                "running-edit-" + suffix,
                new Electronics("running-item-" + suffix, "Running laptop", "Test item",
                        100.0, "TestBrand", 12),
                new Seller("running-seller-" + suffix, "running-seller-" + suffix,
                        "password", "seller@example.com"));
        assertTrue(runningAuction.setStatus(AuctionStatus.RUNNING));
        manager.addAuction(runningAuction);
        assertThrows(IllegalStateException.class, () -> manager.updateAuction(runningAuction));
        assertThrows(IllegalStateException.class, () -> manager.deleteAuction(runningAuction.getAuctionId()));

        Auction auctionWithBid = new Auction(
                "bid-edit-" + suffix,
                new Electronics("bid-item-" + suffix, "Bid laptop", "Test item",
                        100.0, "TestBrand", 12),
                new Seller("bid-seller-" + suffix, "bid-seller-" + suffix,
                        "password", "seller@example.com"));
        auctionWithBid.setBidHistory(List.of(new Bid(
                "existing-bid-" + suffix,
                new Bidder("bidder-" + suffix, "bidder-" + suffix, "password",
                        "bidder@example.com", 1_000.0),
                150.0,
                System.currentTimeMillis())));
        manager.addAuction(auctionWithBid);
        assertThrows(IllegalStateException.class, () -> manager.deleteAuction(auctionWithBid.getAuctionId()));
    }

    @Test
    void testAddingAuctionNotifiesConnectedObservers() {
        AtomicInteger notifications = new AtomicInteger();
        AtomicReference<Auction> notifiedAuction = new AtomicReference<>();
        manager.attachObserver((auction, bid) -> {
            notifications.incrementAndGet();
            notifiedAuction.set(auction);
        });

        Seller seller = new Seller("push-seller", "push-seller", "password",
                "push-seller@example.com");
        Auction auction = new Auction(
                "push-auction",
                new Electronics("push-item", "New auction", "Test item",
                        100.0, "TestBrand", 12),
                seller,
                System.currentTimeMillis() + 60_000,
                System.currentTimeMillis() + 120_000);

        manager.addAuction(auction);

        assertEquals(1, notifications.get());
        assertSame(auction, notifiedAuction.get());
    }

    @Test
    void testAddAuctionRejectsDuplicateId() {
        String suffix = uniqueSuffix();
        Auction firstAuction = new Auction(
                "duplicate-" + suffix,
                new Electronics("first-item-" + suffix, "First laptop", "Test item",
                        100.0, "TestBrand", 12),
                new Seller("first-seller-" + suffix, "first-seller-" + suffix,
                        "password", "first@example.com"));
        Auction duplicateAuction = new Auction(
                firstAuction.getAuctionId(),
                new Electronics("second-item-" + suffix, "Second laptop", "Test item",
                        200.0, "TestBrand", 12),
                new Seller("second-seller-" + suffix, "second-seller-" + suffix,
                        "password", "second@example.com"));

        manager.addAuction(firstAuction);

        assertThrows(IllegalArgumentException.class, () -> manager.addAuction(duplicateAuction));
        assertSame(firstAuction, manager.getAuctionById(firstAuction.getAuctionId()));
    }

    @Test
    void testManagerRestoresUsersAuctionsAndBidsFromStorage() throws Exception {
        StorageManager storageManager = new StorageManager(
                tempDir.resolve("users.dat").toString(),
                tempDir.resolve("auctions.dat").toString());
        String suffix = uniqueSuffix();
        AuctionManager firstManager = new AuctionManager(storageManager);
        try {
            Bidder bidder = new Bidder("persistent-user-" + suffix, "persistent-bidder-" + suffix,
                    "password", "persistent-" + suffix + "@example.com", 1_000.0);
            firstManager.registerUser(bidder);

            Auction auction = new Auction("persistent-auction-" + suffix,
                    new Electronics("persistent-item-" + suffix, "Laptop", "Test item",
                            100.0, "TestBrand", 12),
                    new Seller("persistent-seller-" + suffix, "persistent-seller-" + suffix,
                            "password", "seller-" + suffix + "@example.com"));
            assertTrue(auction.setStatus(AuctionStatus.RUNNING));
            firstManager.addAuction(auction);
            firstManager.processBid(auction.getAuctionId(),
                    new Bid("persistent-bid-" + suffix, bidder, 150.0, System.currentTimeMillis()));
        } finally {
            firstManager.stopStatusChecker();
        }

        AuctionManager restoredManager = new AuctionManager(storageManager);
        try {
            User restoredUser = restoredManager.authenticateUser("persistent-bidder-" + suffix, "password");
            assertEquals("persistent-user-" + suffix, restoredUser.getUserId());

            Auction restoredAuction = restoredManager.getAuctionById("persistent-auction-" + suffix);
            assertEquals(150.0, restoredAuction.getCurrentPrice());
            assertEquals(1, restoredAuction.getBidHistory().size());
        } finally {
            restoredManager.stopStatusChecker();
        }
    }

    @Test
    void testClientHandlerProcessesRequestsOnOneConnection() throws Exception {
        String suffix = uniqueSuffix();
        Bidder bidder = new Bidder("network-user-" + suffix, "network-bidder-" + suffix,
                "password", "network-" + suffix + "@example.com", 1_000.0);
        manager.addUser(bidder);

        Auction runningAuction = new Auction("network-running-" + suffix,
                new Electronics("network-item-" + suffix, "Laptop", "Test item",
                        100.0, "TestBrand", 12),
                new Seller("network-seller-" + suffix, "network-seller-" + suffix,
                        "password", "seller-" + suffix + "@example.com"));
        assertTrue(runningAuction.setStatus(AuctionStatus.RUNNING));
        manager.addAuction(runningAuction);

        Auction closedAuction = new Auction("network-closed-" + suffix,
                new Electronics("closed-item-" + suffix, "Phone", "Test item",
                        50.0, "TestBrand", 12),
                new Seller("closed-seller-" + suffix, "closed-seller-" + suffix,
                        "password", "closed-" + suffix + "@example.com"));
        assertTrue(closedAuction.setStatus(AuctionStatus.RUNNING));
        assertTrue(closedAuction.setStatus(AuctionStatus.FINISHED));
        manager.addAuction(closedAuction);

        ExecutorService handlerExecutor = Executors.newSingleThreadExecutor();
        try (ServerSocket serverSocket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Future<?> handlerTask = handlerExecutor.submit(() -> {
                try (Socket acceptedSocket = serverSocket.accept()) {
                    new ClientHandler(acceptedSocket, manager).run();
                } catch (Exception exception) {
                    throw new RuntimeException(exception);
                }
            });

            try (Socket clientSocket = new Socket(InetAddress.getLoopbackAddress(),
                    serverSocket.getLocalPort());
                 ObjectOutputStream output = new ObjectOutputStream(clientSocket.getOutputStream())) {
                clientSocket.setSoTimeout(3_000);
                output.flush();
                try (ObjectInputStream input = new ObjectInputStream(clientSocket.getInputStream())) {
                    Response anonymousBid = sendRequest(output, input,
                            new Request(Request.Action.PLACE_BID,
                                    new Request.BidSubmission(runningAuction.getAuctionId(), 150.0)));
                    assertFalse(anonymousBid.isSuccess());

                    Response failedLogin = sendRequest(output, input,
                            new Request(Request.Action.LOGIN,
                                    new Request.Credentials(bidder.getUserName(), "wrong-password")));
                    assertFalse(failedLogin.isSuccess());

                    Response successfulLogin = sendRequest(output, input,
                            new Request(Request.Action.LOGIN,
                                    new Request.Credentials(bidder.getUserName(), "password")));
                    assertTrue(successfulLogin.isSuccess());
                    UserView userView = assertInstanceOf(UserView.class, successfulLogin.getData());
                    assertEquals(bidder.getUserName(), userView.getUserName());

                    Response auctionsResponse = sendRequest(output, input,
                            new Request(Request.Action.GET_ALL_AUCTIONS, null));
                    assertTrue(auctionsResponse.isSuccess());
                    assertInstanceOf(List.class, auctionsResponse.getData());

                    Response successfulBid = sendRequest(output, input,
                            new Request(Request.Action.PLACE_BID,
                                    new Request.BidSubmission(runningAuction.getAuctionId(), 150.0)));
                    assertTrue(successfulBid.isSuccess());
                    assertEquals(150.0, manager.getAuctionById(runningAuction.getAuctionId()).getCurrentPrice());

                    Response closedBid = sendRequest(output, input,
                            new Request(Request.Action.PLACE_BID,
                                    new Request.BidSubmission(closedAuction.getAuctionId(), 75.0)));
                    assertFalse(closedBid.isSuccess());
                }
            }

            handlerTask.get(3, TimeUnit.SECONDS);
        } finally {
            handlerExecutor.shutdownNow();
        }
    }

    private Response sendRequest(ObjectOutputStream output, ObjectInputStream input, Request request)
            throws Exception {
        output.writeObject(request);
        output.flush();
        return (Response) input.readObject();
    }

    private void awaitStatus(Auction auction, AuctionStatus expectedStatus) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 4_000;

        while (System.currentTimeMillis() < deadline) {
            if (auction.getStatus() == expectedStatus) {
                return;
            }
            Thread.sleep(20);
        }

        fail("Auction " + auction.getAuctionId() + " did not reach status " + expectedStatus);
    }

    private String uniqueSuffix() {
        return UUID.randomUUID().toString();
    }
}
