package ddc.server.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ddc.server.dao.StorageManager;
import ddc.server.manager.AuctionManager;
import ddc.server.model.Auction;
import ddc.server.model.AuctionStatus;
import ddc.server.model.Bid;
import ddc.server.model.item.Electronics;
import ddc.server.model.user.Bidder;
import ddc.server.model.user.Seller;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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

/**
 * Integration tests spawning a real {@link AuctionServer} and multiple concurrent TCP clients.
 */
class MultiClientIntegrationTest {

    private static final double STARTING_PRICE = 100.0;

    @TempDir
    Path tempDir;

    private Path usersFile;
    private Path auctionsFile;
    private AuctionManager manager;
    private AuctionServer server;
    private int serverPort;
    private ExecutorService serverExecutor;
    private Future<?> serverFuture;

    @BeforeEach
    void setUp() throws Exception {
        usersFile = tempDir.resolve("integration-users.dat");
        auctionsFile = tempDir.resolve("integration-auctions.dat");
        startServerInstance();
    }

    @AfterEach
    void tearDown() throws Exception {
        stopServerAndManager();
    }

    @Test
    void testConcurrentBiddingAcrossMultipleClientsMaintainsDataIntegrity() throws Exception {
        int bidderCount = 8;
        String auctionId = "auc-multi-1";
        double expectedMaxPrice = STARTING_PRICE + bidderCount * 10.0;

        try (TestClient sellerClient = new TestClient()) {
            Seller seller = new Seller("seller-e2e", "seller_e2e", "pass123", "seller@e2e.com");
            assertTrue(sellerClient.sendAndWaitForReply(
                    new Request(Request.Action.REGISTER, seller)).isSuccess());
            assertTrue(sellerClient.sendAndWaitForReply(
                    new Request(Request.Action.LOGIN,
                            new Request.Credentials("seller_e2e", "pass123"))).isSuccess());

            long startTime = System.currentTimeMillis() + 200L;
            Auction auction = new Auction(
                    auctionId,
                    new Electronics("item-e2e", "Gaming Laptop", "RTX GPU",
                            STARTING_PRICE, "Asus", 24),
                    seller,
                    startTime,
                    startTime + 60_000L);
            Response createResp = sellerClient.sendAndWaitForReply(
                    new Request(Request.Action.CREATE_AUCTION, auction));
            assertTrue(createResp.isSuccess());
            assertEquals(auctionId, createResp.getData());
            awaitAuctionRunning(auctionId);

            List<TestClient> bidderClients = new ArrayList<>();
            ExecutorService bidPool = Executors.newFixedThreadPool(bidderCount);
            CountDownLatch ready = new CountDownLatch(bidderCount);
            CountDownLatch start = new CountDownLatch(1);

            try {
                for (int i = 0; i < bidderCount; i++) {
                    String username = "bidder_e2e_" + (i + 1);
                    Bidder bidder = new Bidder(
                            "bidder-id-" + (i + 1), username, "pass123",
                            username + "@e2e.com", 5_000.0);
                    TestClient client = new TestClient();
                    bidderClients.add(client);

                    assertTrue(client.sendAndWaitForReply(
                            new Request(Request.Action.REGISTER, bidder)).isSuccess());
                    assertTrue(client.sendAndWaitForReply(
                            new Request(Request.Action.LOGIN,
                                    new Request.Credentials(username, "pass123"))).isSuccess());
                }

                List<Future<Boolean>> futures = new ArrayList<>();
                for (int i = 0; i < bidderCount; i++) {
                    TestClient client = bidderClients.get(i);
                    double bidAmount = STARTING_PRICE + (i + 1) * 10.0;
                    futures.add(bidPool.submit(() -> {
                        ready.countDown();
                        start.await();
                        Response reply = client.sendAndWaitForReply(
                                new Request(Request.Action.PLACE_BID,
                                        new Request.BidSubmission(auctionId, bidAmount)));
                        return reply.isSuccess();
                    }));
                }

                assertTrue(ready.await(5, TimeUnit.SECONDS),
                        "All simulated clients must be ready before bidding");
                start.countDown();

                int acceptedCount = 0;
                for (Future<Boolean> future : futures) {
                    if (future.get(5, TimeUnit.SECONDS)) {
                        acceptedCount++;
                    }
                }

                assertTrue(acceptedCount >= 1, "At least one concurrent bid must succeed");

                Auction serverAuction = manager.getAuctionById(auctionId);
                assertNotNull(serverAuction);
                assertEquals(expectedMaxPrice, serverAuction.getCurrentPrice());

                List<Bid> history = serverAuction.getBidHistory();
                assertEquals(acceptedCount, history.size());
                double previous = STARTING_PRICE;
                for (Bid bid : history) {
                    assertTrue(bid.getAmount() > previous,
                            "Bid history must remain strictly increasing");
                    previous = bid.getAmount();
                }
                assertEquals(expectedMaxPrice, previous);

                // Verify connected Seller receives real-time PUSH_BID_UPDATE up to the max price.
                Auction pushedAuction = sellerClient.waitForBidPushWithPrice(expectedMaxPrice);
                assertEquals(auctionId, pushedAuction.getAuctionId());
                assertEquals(expectedMaxPrice, pushedAuction.getCurrentPrice());

                // Verify a Bidder querying GET_ALL_AUCTIONS sees consistent final state.
                Response listResp = bidderClients.get(0).sendAndWaitForReply(
                        new Request(Request.Action.GET_ALL_AUCTIONS, null));
                assertTrue(listResp.isSuccess());
                List<?> auctions = assertInstanceOf(List.class, listResp.getData());
                assertEquals(1, auctions.size());
                Auction fetched = assertInstanceOf(Auction.class, auctions.get(0));
                assertEquals(expectedMaxPrice, fetched.getCurrentPrice());
            } finally {
                start.countDown();
                bidPool.shutdownNow();
                bidPool.awaitTermination(5, TimeUnit.SECONDS);
                for (TestClient client : bidderClients) {
                    client.close();
                }
            }
        }
    }

    @Test
    void testAbruptClientDisconnectDoesNotBreakOtherClients() throws Exception {
        String auctionId = "auc-disconnect-1";

        try (TestClient sellerClient = new TestClient();
             TestClient bidderB = new TestClient()) {
            Seller seller = new Seller("s-dc", "seller_dc", "pass123", "sdc@e2e.com");
            Bidder b1 = new Bidder("b-dc-1", "bidder_dc_1", "pass123", "b1@e2e.com", 2_000.0);
            Bidder b2 = new Bidder("b-dc-2", "bidder_dc_2", "pass123", "b2@e2e.com", 2_000.0);

            assertTrue(sellerClient.sendAndWaitForReply(
                    new Request(Request.Action.REGISTER, seller)).isSuccess());
            assertTrue(sellerClient.sendAndWaitForReply(
                    new Request(Request.Action.LOGIN,
                            new Request.Credentials("seller_dc", "pass123"))).isSuccess());

            long startTime = System.currentTimeMillis() + 200L;
            Auction auction = new Auction(
                    auctionId,
                    new Electronics("item-dc", "Headphones", "Noise cancelling",
                            STARTING_PRICE, "Sony", 12),
                    seller,
                    startTime,
                    startTime + 60_000L);
            assertTrue(sellerClient.sendAndWaitForReply(
                    new Request(Request.Action.CREATE_AUCTION, auction)).isSuccess());
            awaitAuctionRunning(auctionId);

            TestClient bidderA = new TestClient();
            assertTrue(bidderA.sendAndWaitForReply(
                    new Request(Request.Action.REGISTER, b1)).isSuccess());
            assertTrue(bidderA.sendAndWaitForReply(
                    new Request(Request.Action.LOGIN,
                            new Request.Credentials("bidder_dc_1", "pass123"))).isSuccess());

            assertTrue(bidderB.sendAndWaitForReply(
                    new Request(Request.Action.REGISTER, b2)).isSuccess());
            assertTrue(bidderB.sendAndWaitForReply(
                    new Request(Request.Action.LOGIN,
                            new Request.Credentials("bidder_dc_2", "pass123"))).isSuccess());

            Response firstBid = bidderA.sendAndWaitForReply(
                    new Request(Request.Action.PLACE_BID,
                            new Request.BidSubmission(auctionId, 150.0)));
            assertTrue(firstBid.isSuccess());

            // Simulate abrupt window close on Bidder A without logout.
            bidderA.abruptClose();

            // Bidder B submits an invalid low bid (rejected) then a valid higher bid (accepted).
            Response lowBid = bidderB.sendAndWaitForReply(
                    new Request(Request.Action.PLACE_BID,
                            new Request.BidSubmission(auctionId, 120.0)));
            assertFalse(lowBid.isSuccess());

            Response secondBid = bidderB.sendAndWaitForReply(
                    new Request(Request.Action.PLACE_BID,
                            new Request.BidSubmission(auctionId, 250.0)));
            assertTrue(secondBid.isSuccess());
            assertEquals(250.0, (Double) secondBid.getData());

            Auction pushedToSeller = sellerClient.waitForBidPushWithPrice(250.0);
            assertEquals(250.0, pushedToSeller.getCurrentPrice());
        }
    }

    @Test
    void testBroadcastIgnoresNullAndReplyEventsAndDeliversPushEvents() throws Exception {
        try (TestClient client = new TestClient()) {
            server.broadcast(null);
            server.broadcast(new Response(true, "Reply ignored", null, Response.Type.REPLY));

            Response push = new Response(
                    true, "Manual close push", "closed", Response.Type.PUSH_AUCTION_CLOSED);
            server.broadcast(push);

            Response received = client.readNextResponse();
            assertTrue(received.isSuccess());
            assertEquals(Response.Type.PUSH_AUCTION_CLOSED, received.getType());
            assertEquals("closed", received.getData());
        }
    }

    @Test
    void testGracefulShutdownPersistsUsersAndAuctionsAcrossServerRestart() throws Exception {
        String auctionId = "auc-persist-1";

        try (TestClient sellerClient = new TestClient();
             TestClient bidderClient = new TestClient()) {
            Seller seller = new Seller("s-ps", "seller_ps", "pass123", "sps@e2e.com");
            Bidder bidder = new Bidder("b-ps", "bidder_ps", "pass123", "bps@e2e.com", 3_000.0);

            assertTrue(sellerClient.sendAndWaitForReply(
                    new Request(Request.Action.REGISTER, seller)).isSuccess());
            assertTrue(sellerClient.sendAndWaitForReply(
                    new Request(Request.Action.LOGIN,
                            new Request.Credentials("seller_ps", "pass123"))).isSuccess());

            long startTime = System.currentTimeMillis() + 200L;
            Auction auction = new Auction(
                    auctionId,
                    new Electronics("item-ps", "Mechanical Keyboard", "Hot-swap",
                            STARTING_PRICE, "Keychron", 12),
                    seller,
                    startTime,
                    startTime + 60_000L);
            assertTrue(sellerClient.sendAndWaitForReply(
                    new Request(Request.Action.CREATE_AUCTION, auction)).isSuccess());
            awaitAuctionRunning(auctionId);

            assertTrue(bidderClient.sendAndWaitForReply(
                    new Request(Request.Action.REGISTER, bidder)).isSuccess());
            assertTrue(bidderClient.sendAndWaitForReply(
                    new Request(Request.Action.LOGIN,
                            new Request.Credentials("bidder_ps", "pass123"))).isSuccess());

            Response bidResp = bidderClient.sendAndWaitForReply(
                    new Request(Request.Action.PLACE_BID,
                            new Request.BidSubmission(auctionId, 220.0)));
            assertTrue(bidResp.isSuccess());
            assertEquals(220.0, (Double) bidResp.getData());
        }

        // Trigger graceful shutdown hook flow and restart a fresh Server on the same data files.
        stopServerAndManager();
        assertTrue(Files.exists(usersFile) && Files.size(usersFile) > 0);
        assertTrue(Files.exists(auctionsFile) && Files.size(auctionsFile) > 0);

        startServerInstance();

        try (TestClient returningBidder = new TestClient()) {
            Response loginResp = returningBidder.sendAndWaitForReply(
                    new Request(Request.Action.LOGIN,
                            new Request.Credentials("bidder_ps", "pass123")));
            assertTrue(loginResp.isSuccess(), "Persisted user must log in after server restart");

            Response listResp = returningBidder.sendAndWaitForReply(
                    new Request(Request.Action.GET_ALL_AUCTIONS, null));
            assertTrue(listResp.isSuccess());
            List<?> auctions = assertInstanceOf(List.class, listResp.getData());
            assertEquals(1, auctions.size());
            Auction restored = assertInstanceOf(Auction.class, auctions.get(0));
            assertEquals(auctionId, restored.getAuctionId());
            assertEquals(220.0, restored.getCurrentPrice());
            assertEquals(1, restored.getBidHistory().size());
        }
    }

    @Test
    void testCorruptedAuctionFileRecoversFromBackupOnServerRestart() throws Exception {
        String auctionId = "auc-backup-1";

        try (TestClient sellerClient = new TestClient();
             TestClient bidderClient = new TestClient()) {
            Seller seller = new Seller("s-bak", "seller_bak", "pass123", "sbak@e2e.com");
            Bidder bidder = new Bidder("b-bak", "bidder_bak", "pass123", "bbak@e2e.com", 3_000.0);

            assertTrue(sellerClient.sendAndWaitForReply(
                    new Request(Request.Action.REGISTER, seller)).isSuccess());
            assertTrue(sellerClient.sendAndWaitForReply(
                    new Request(Request.Action.LOGIN,
                            new Request.Credentials("seller_bak", "pass123"))).isSuccess());

            long startTime = System.currentTimeMillis() + 200L;
            Auction auction = new Auction(
                    auctionId,
                    new Electronics("item-bak", "Studio Monitor", "4K IPS",
                            STARTING_PRICE, "Dell", 36),
                    seller,
                    startTime,
                    startTime + 60_000L);
            assertTrue(sellerClient.sendAndWaitForReply(
                    new Request(Request.Action.CREATE_AUCTION, auction)).isSuccess());
            awaitAuctionRunning(auctionId);

            assertTrue(bidderClient.sendAndWaitForReply(
                    new Request(Request.Action.REGISTER, bidder)).isSuccess());
            assertTrue(bidderClient.sendAndWaitForReply(
                    new Request(Request.Action.LOGIN,
                            new Request.Credentials("bidder_bak", "pass123"))).isSuccess());

            Response bidResp = bidderClient.sendAndWaitForReply(
                    new Request(Request.Action.PLACE_BID,
                            new Request.BidSubmission(auctionId, 310.0)));
            assertTrue(bidResp.isSuccess());
            assertEquals(310.0, (Double) bidResp.getData());
        }

        // Persist latest state before graceful shutdown so .bak captures the 310.0 snapshot.
        manager.persistState();
        stopServerAndManager();

        Path auctionsBackup = auctionsFile.resolveSibling(auctionsFile.getFileName() + ".bak");
        assertTrue(Files.exists(auctionsBackup) && Files.size(auctionsBackup) > 0,
                "Backup .bak file must be created before overwriting primary .dat file");

        // Corrupt primary auctions.dat to trigger automatic recovery from auctions.dat.bak.
        Files.write(auctionsFile, new byte[] {0x01, 0x02, 0x03, 0x04, 0x05});

        startServerInstance();

        try (TestClient client = new TestClient()) {
            Response loginResp = client.sendAndWaitForReply(
                    new Request(Request.Action.LOGIN,
                            new Request.Credentials("bidder_bak", "pass123")));
            assertTrue(loginResp.isSuccess());

            Response listResp = client.sendAndWaitForReply(
                    new Request(Request.Action.GET_ALL_AUCTIONS, null));
            assertTrue(listResp.isSuccess());
            List<?> auctions = assertInstanceOf(List.class, listResp.getData());
            assertEquals(1, auctions.size());
            Auction recovered = assertInstanceOf(Auction.class, auctions.get(0));
            assertEquals(auctionId, recovered.getAuctionId());
            assertEquals(310.0, recovered.getCurrentPrice());
            assertEquals(1, recovered.getBidHistory().size());
        }
    }

    private void startServerInstance() throws Exception {
        StorageManager storageManager = new StorageManager(
                usersFile.toString(),
                auctionsFile.toString());
        Constructor<AuctionManager> constructor =
                AuctionManager.class.getDeclaredConstructor(StorageManager.class);
        constructor.setAccessible(true);
        manager = constructor.newInstance(storageManager);

        server = new AuctionServer(manager, 0);
        serverExecutor = Executors.newSingleThreadExecutor();
        serverFuture = serverExecutor.submit(() -> {
            server.start();
            return null;
        });
        waitUntilServerReady();
    }

    private void stopServerAndManager() throws Exception {
        AuctionServer currentServer = server;
        server = null;

        if (currentServer != null) {
            currentServer.performGracefulShutdown();
        }
        if (serverFuture != null) {
            serverFuture.get(5, TimeUnit.SECONDS);
            serverFuture = null;
        }
        if (serverExecutor != null) {
            serverExecutor.shutdownNow();
            serverExecutor.awaitTermination(5, TimeUnit.SECONDS);
            serverExecutor = null;
        }
        if (currentServer != null) {
            Field clientExecutorField = AuctionServer.class.getDeclaredField("clientExecutor");
            clientExecutorField.setAccessible(true);
            ExecutorService clientExecutor = (ExecutorService) clientExecutorField.get(currentServer);
            clientExecutor.awaitTermination(5, TimeUnit.SECONDS);
        }
        if (manager != null) {
            manager.stopStatusChecker();
            awaitExecutorShutdown(manager, 2);
            manager = null;
        }
    }

    private void waitUntilServerReady() throws Exception {
        for (int attempt = 0; attempt < 40; attempt++) {
            if (serverFuture != null && serverFuture.isDone()) {
                serverFuture.get();
            }
            int port = server.getPort();
            if (port == 0) {
                Thread.sleep(50);
                continue;
            }
            try (Socket probe = new Socket(InetAddress.getLoopbackAddress(), port);
                 ObjectOutputStream out = new ObjectOutputStream(probe.getOutputStream())) {
                out.flush();
                try (ObjectInputStream ignored = new ObjectInputStream(probe.getInputStream())) {
                    serverPort = port;
                    return;
                }
            } catch (IOException ignored) {
                Thread.sleep(50);
            }
        }
        throw new IllegalStateException("AuctionServer failed to bind a port");
    }

    private void awaitAuctionRunning(String auctionId) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        while (System.nanoTime() < deadline) {
            Auction auction = manager.getAuctionById(auctionId);
            if (auction != null && auction.getStatus() == AuctionStatus.RUNNING) {
                return;
            }
            Thread.sleep(25L);
        }
        throw new AssertionError("Auction did not enter RUNNING: " + auctionId);
    }

    private void awaitExecutorShutdown(Object target, int depth) throws Exception {
        if (target == null || depth < 0) {
            return;
        }
        for (Field field : target.getClass().getDeclaredFields()) {
            field.setAccessible(true);
            Object value = field.get(target);
            if (value instanceof ExecutorService) {
                ((ExecutorService) value).awaitTermination(2, TimeUnit.SECONDS);
            } else if (depth > 0 && value != null
                    && value.getClass().getName().startsWith("ddc.server.")) {
                awaitExecutorShutdown(value, depth - 1);
            }
        }
    }

    private final class TestClient implements AutoCloseable {
        private final Socket socket;
        private final ObjectOutputStream output;
        private final ObjectInputStream input;
        private final List<Response> bufferedPushEvents = new ArrayList<>();

        private TestClient() throws IOException {
            this.socket = new Socket(InetAddress.getLoopbackAddress(), serverPort);
            this.socket.setSoTimeout(5_000);
            this.output = new ObjectOutputStream(socket.getOutputStream());
            this.output.flush();
            this.input = new ObjectInputStream(socket.getInputStream());
        }

        private Response sendAndWaitForReply(Request request)
                throws IOException, ClassNotFoundException {
            output.reset();
            output.writeObject(request);
            output.flush();

            while (true) {
                Response response = (Response) input.readObject();
                if (response.getType() == null || response.getType() == Response.Type.REPLY) {
                    return response;
                }
                bufferedPushEvents.add(response);
            }
        }

        private Auction waitForBidPushWithPrice(double expectedPrice)
                throws IOException, ClassNotFoundException {
            for (Response buffered : bufferedPushEvents) {
                if (buffered.getType() == Response.Type.PUSH_BID_UPDATE
                        && buffered.getData() instanceof Auction) {
                    Auction auction = (Auction) buffered.getData();
                    if (Double.compare(auction.getCurrentPrice(), expectedPrice) == 0) {
                        return auction;
                    }
                }
            }

            while (true) {
                Response event = (Response) input.readObject();
                if (event.getType() == Response.Type.PUSH_BID_UPDATE
                        && event.getData() instanceof Auction) {
                    Auction auction = (Auction) event.getData();
                    if (Double.compare(auction.getCurrentPrice(), expectedPrice) == 0) {
                        return auction;
                    }
                }
            }
        }

        private Response readNextResponse() throws IOException, ClassNotFoundException {
            return (Response) input.readObject();
        }

        private void abruptClose() throws IOException {
            socket.close();
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }
}
