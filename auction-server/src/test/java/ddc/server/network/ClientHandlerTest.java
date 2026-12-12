package ddc.server.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ddc.server.dao.StorageManager;
import ddc.server.manager.AuctionManager;
import ddc.server.model.Auction;
import ddc.server.model.AuctionStatus;
import ddc.server.model.Bid;
import ddc.server.model.item.Electronics;
import ddc.server.model.user.Admin;
import ddc.server.model.user.Bidder;
import ddc.server.model.user.Seller;
import ddc.server.model.user.User;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ClientHandlerTest {

    @TempDir
    Path tempDir;

    private AuctionManager manager;
    private StorageManager storageManager;

    @BeforeEach
    void setUp() throws Exception {
        storageManager = new StorageManager(
                tempDir.resolve("handler-users.dat").toString(),
                tempDir.resolve("handler-auctions.dat").toString());
        Constructor<AuctionManager> constructor =
                AuctionManager.class.getDeclaredConstructor(StorageManager.class);
        constructor.setAccessible(true);
        manager = constructor.newInstance(storageManager);
    }

    @AfterEach
    void tearDown() throws Exception {
        manager.stopStatusChecker();
        awaitExecutorShutdown(manager, 2);
    }

    @Test
    void testConstructorRejectsNullArguments() throws Exception {
        assertThrows(NullPointerException.class, () -> new ClientHandler(null, manager));
        try (Socket socket = new Socket()) {
            assertThrows(NullPointerException.class, () -> new ClientHandler(socket, null));
        }
    }

    @Test
    void testRequestAndResponseGettersAndSetters() {
        Request request = new Request(Request.Action.LOGIN, "initial");
        assertEquals(Request.Action.LOGIN, request.getAction());
        assertEquals("initial", request.getPayload());

        request.setAction(Request.Action.GET_ALL_AUCTIONS);
        request.setPayload("updated");
        assertEquals(Request.Action.GET_ALL_AUCTIONS, request.getAction());
        assertEquals("updated", request.getPayload());

        Response response = new Response(false, "err", null);
        assertFalse(response.isSuccess());
        assertEquals("err", response.getMessage());

        response.setSuccess(true);
        response.setMessage("ok");
        response.setData("payload");
        assertTrue(response.isSuccess());
        assertEquals("ok", response.getMessage());
        assertEquals("payload", response.getData());
    }

    @Test
    void testRegisterLoginCreateAuctionAndPlaceBidFlows() throws Exception {
        Seller seller = new Seller("seller-1", "seller_user", "pass123", "seller@test.com");
        Bidder bidder = new Bidder("bidder-1", "bidder_user", "pass123", "bidder@test.com", 5_000.0);
        Admin admin = new Admin("admin-1", "admin_user", "pass123", "admin@test.com", "SUPER_ADMIN");

        runWithHandler((output, input) -> {
            // 1. Gửi đối tượng không phải Request
            Response nonRequestResp = sendObject(output, input, "not-a-request");
            assertFalse(nonRequestResp.isSuccess());
            assertTrue(nonRequestResp.getMessage().contains("Invalid request"));

            // 2. Gửi Request có action là null
            Response nullActionResp = sendObject(output, input, new Request(null, null));
            assertFalse(nullActionResp.isSuccess());
            assertTrue(nullActionResp.getMessage().contains("action is required"));

            // 3. REGISTER với payload sai kiểu và đúng kiểu
            Response invalidRegister = sendObject(output, input,
                    new Request(Request.Action.REGISTER, "wrong-payload"));
            assertFalse(invalidRegister.isSuccess());

            Response adminRegister = sendObject(output, input,
                    new Request(Request.Action.REGISTER, admin));
            assertFalse(adminRegister.isSuccess());

            Response registerSeller = sendObject(output, input,
                    new Request(Request.Action.REGISTER, seller));
            assertTrue(registerSeller.isSuccess());
            assertEquals("seller-1", registerSeller.getData());

            Response registerBidder = sendObject(output, input,
                    new Request(Request.Action.REGISTER, bidder));
            assertTrue(registerBidder.isSuccess());
            assertEquals("bidder-1", registerBidder.getData());

            // 4. CREATE_AUCTION khi chưa đăng nhập
            long startTime = System.currentTimeMillis() + 60_000L;
            long endTime = startTime + 60_000L;
            Auction draftAuction = new Auction(
                    "auc-1",
                    new Electronics("item-1", "MacBook", "Pro M3", 1_000.0, "Apple", 12),
                    seller,
                    startTime,
                    endTime);
            draftAuction.setStatus(AuctionStatus.RUNNING);
            draftAuction.setCurrentPrice(9_000.0);
            draftAuction.setBidHistory(List.of(new Bid("fake-bid", bidder, 8_000.0, startTime)));

            Response unauthCreate = sendObject(output, input,
                    new Request(Request.Action.CREATE_AUCTION, draftAuction));
            assertFalse(unauthCreate.isSuccess());

            // 5. LOGIN với tư cách Seller rồi tạo phiên đấu giá
            Response sellerLogin = sendObject(output, input,
                    new Request(Request.Action.LOGIN,
                            new Request.Credentials("seller_user", "pass123")));
            assertTrue(sellerLogin.isSuccess());
            UserView sellerView = assertInstanceOf(UserView.class, sellerLogin.getData());
            assertEquals(seller.getUserName(), sellerView.getUserName());

            Response invalidAuctionPayload = sendObject(output, input,
                    new Request(Request.Action.CREATE_AUCTION, "not-an-auction"));
            assertFalse(invalidAuctionPayload.isSuccess());

            Auction expiredAuction = new Auction(
                    "expired-auction",
                    new Electronics("expired-item", "Old laptop", "Test item",
                            1_000.0, "Apple", 12),
                    seller,
                    System.currentTimeMillis() - 10_000L,
                    System.currentTimeMillis() - 5_000L);
            Response expiredAuctionResp = sendObject(output, input,
                    new Request(Request.Action.CREATE_AUCTION, expiredAuction));
            assertFalse(expiredAuctionResp.isSuccess());

            long zeroDurationStart = System.currentTimeMillis() + 60_000L;
            Auction zeroDurationAuction = new Auction(
                    "zero-duration-auction",
                    new Electronics("zero-duration-item", "Instant laptop", "Test item",
                            1_000.0, "Apple", 12),
                    seller,
                    zeroDurationStart,
                    zeroDurationStart);
            Response zeroDurationResp = sendObject(output, input,
                    new Request(Request.Action.CREATE_AUCTION, zeroDurationAuction));
            assertFalse(zeroDurationResp.isSuccess());

            Response createAuctionResp = sendObject(output, input,
                    new Request(Request.Action.CREATE_AUCTION, draftAuction));
            assertTrue(createAuctionResp.isSuccess());
            assertEquals("auc-1", createAuctionResp.getData());
            Auction storedAuction = manager.getAuctionById("auc-1");
            assertNotNull(storedAuction);
            assertEquals(AuctionStatus.OPEN, storedAuction.getStatus());
            assertEquals(1_000.0, storedAuction.getCurrentPrice());
            assertTrue(storedAuction.getBidHistory().isEmpty());
            assertEquals(seller.getUserId(), storedAuction.getSeller().getUserId());

            // 6. Seller thử đặt giá (phải bị từ chối)
            Response sellerBidResp = sendObject(output, input,
                    new Request(Request.Action.PLACE_BID,
                            new Request.BidSubmission("auc-1", 1_200.0)));
            assertFalse(sellerBidResp.isSuccess());
            assertTrue(sellerBidResp.getMessage().contains("Only a bidder"));
            Response sellerAutoBidResp = sendObject(output, input,
                    new Request(Request.Action.REGISTER_AUTO_BID,
                            new Request.AutoBidSubmission("auc-1", 1_500.0, 50.0)));
            assertFalse(sellerAutoBidResp.isSuccess());
            assertTrue(sellerAutoBidResp.getMessage().contains("Only a bidder"));

            // 7. Chuyển sang LOGIN với tư cách Bidder
            Response bidderLogin = sendObject(output, input,
                    new Request(Request.Action.LOGIN,
                            new Request.Credentials("bidder_user", "pass123")));
            assertTrue(bidderLogin.isSuccess());
            UserView bidderView = assertInstanceOf(UserView.class, bidderLogin.getData());
            assertEquals(bidder.getUserName(), bidderView.getUserName());

            // 8. Bidder thử tạo phiên đấu giá (phải bị từ chối)
            Response bidderCreateResp = sendObject(output, input,
                    new Request(Request.Action.CREATE_AUCTION, draftAuction));
            assertFalse(bidderCreateResp.isSuccess());
            assertTrue(bidderCreateResp.getMessage().contains("Only a seller"));

            assertTrue(manager.deleteAuction("auc-1"));
            Auction runningAuction = new Auction(
                    "auc-1",
                    storedAuction.getItem(),
                    seller,
                    System.currentTimeMillis() - 1_000L,
                    System.currentTimeMillis() + 60_000L);
            assertTrue(runningAuction.setStatus(AuctionStatus.RUNNING));
            manager.addAuction(runningAuction);

            // 9. Lấy danh sách phiên đấu giá
            Response allAuctionsResp = sendObject(output, input,
                    new Request(Request.Action.GET_ALL_AUCTIONS, null));
            assertTrue(allAuctionsResp.isSuccess());
            assertInstanceOf(List.class, allAuctionsResp.getData());
            assertEquals(1, ((List<?>) allAuctionsResp.getData()).size());

            // 10. Đặt giá sai payload, giá thấp hơn giá hiện tại và đặt giá hợp lệ
            Response invalidBidPayload = sendObject(output, input,
                    new Request(Request.Action.PLACE_BID, "not-a-bid"));
            assertFalse(invalidBidPayload.isSuccess());

            Response lowBidResp = sendObject(output, input,
                    new Request(Request.Action.PLACE_BID,
                            new Request.BidSubmission("auc-1", 500.0)));
            assertFalse(lowBidResp.isSuccess());

            Response validBidResp = sendObject(output, input,
                    new Request(Request.Action.PLACE_BID,
                            new Request.BidSubmission("auc-1", 1_250.0)));
            assertTrue(validBidResp.isSuccess());
            assertEquals(1_250.0, (Double) validBidResp.getData());

            Response invalidAutoBidPayload = sendObject(output, input,
                    new Request(Request.Action.REGISTER_AUTO_BID, "not-an-auto-bid"));
            assertFalse(invalidAutoBidPayload.isSuccess());

            Response autoBidResp = sendObject(output, input,
                    new Request(Request.Action.REGISTER_AUTO_BID,
                            new Request.AutoBidSubmission("auc-1", 1_500.0, 50.0)));
            assertTrue(autoBidResp.isSuccess());
            assertEquals(0, ((Number) autoBidResp.getData()).intValue());
            assertEquals(1, manager.getAuctionById("auc-1").getAutoBidConfigs().size());
            assertEquals(1_250.0, manager.getAuctionById("auc-1").getCurrentPrice());
        });
    }

    @Test
    void testSellerCanUpdateAndDeleteOwnOpenAuctionThroughRequests() throws Exception {
        Seller seller = new Seller("seller-edit", "seller_edit", "pass123", "seller-edit@test.com");
        long startTime = System.currentTimeMillis() + 60_000L;
        Auction auction = new Auction(
                "editable-auction",
                new Electronics("editable-item", "Old title", "Old description",
                        1_000.0, "Apple", 12),
                seller,
                startTime,
                startTime + 60_000L);
        manager.addUser(seller);
        manager.addAuction(auction);

        runWithHandler((output, input) -> {
            Response login = sendObject(output, input, new Request(
                    Request.Action.LOGIN, new Request.Credentials("seller_edit", "pass123")));
            assertTrue(login.isSuccess());

            Auction editedAuction = new Auction(
                    auction.getAuctionId(),
                    new Electronics("editable-item", "Updated title", "Updated description",
                            2_000.0, "Apple", 24),
                    null,
                    startTime + 60_000L,
                    startTime + 120_000L);
            Response update = sendObject(output, input,
                    new Request(Request.Action.UPDATE_AUCTION, editedAuction));
            assertTrue(update.isSuccess());
            assertEquals("Updated title", manager.getAuctionById(auction.getAuctionId())
                    .getItem().getName());

            Response delete = sendObject(output, input,
                    new Request(Request.Action.DELETE_AUCTION, auction.getAuctionId()));
            assertTrue(delete.isSuccess());
            assertNull(manager.getAuctionById(auction.getAuctionId()));
        });
    }

    @Test
    void testAdminLockAndUnlockPersistsAndControlsSellerLogin() throws Exception {
        Admin admin = new Admin("admin-lock", "admin_lock", "pass123",
                "admin-lock@test.com", "SUPER_ADMIN");
        Seller seller = new Seller("seller-lock", "seller_lock", "pass123",
                "seller-lock@test.com");
        manager.addUser(admin);
        manager.addUser(seller);

        runWithHandler((output, input) -> {
            Response adminLogin = sendObject(output, input, new Request(
                    Request.Action.LOGIN, new Request.Credentials("admin_lock", "pass123")));
            assertTrue(adminLogin.isSuccess());

            Response lock = sendObject(output, input, new Request(
                    Request.Action.SET_USER_ACTIVE,
                    new Request.UserStatusSubmission(seller.getUserId(), false)));
            assertTrue(lock.isSuccess());
            ManagedUserView lockedUser = assertInstanceOf(ManagedUserView.class, lock.getData());
            assertFalse(lockedUser.isActive());
            assertFalse(storageManager.loadUsers().stream()
                    .filter(user -> seller.getUserId().equals(user.getUserId()))
                    .findFirst().orElseThrow().isActive());

            Response blockedLogin = sendObject(output, input, new Request(
                    Request.Action.LOGIN, new Request.Credentials("seller_lock", "pass123")));
            assertFalse(blockedLogin.isSuccess());

            Response reauthenticateAdmin = sendObject(output, input, new Request(
                    Request.Action.LOGIN, new Request.Credentials("admin_lock", "pass123")));
            assertTrue(reauthenticateAdmin.isSuccess());
            Response unlock = sendObject(output, input, new Request(
                    Request.Action.SET_USER_ACTIVE,
                    new Request.UserStatusSubmission(seller.getUserId(), true)));
            assertTrue(unlock.isSuccess());

            Response allowedLogin = sendObject(output, input, new Request(
                    Request.Action.LOGIN, new Request.Credentials("seller_lock", "pass123")));
            assertTrue(allowedLogin.isSuccess());
            assertTrue(storageManager.loadUsers().stream()
                    .filter(user -> seller.getUserId().equals(user.getUserId()))
                    .findFirst().orElseThrow().isActive());
        });
    }

    @Test
    void testAuctionCloseIsPushedToConnectedClient() throws Exception {
        long now = System.currentTimeMillis();
        Auction auction = new Auction(
                "closing-auction",
                new Electronics("closing-item", "Closing laptop", "Test item",
                        100.0, "TestBrand", 12),
                new Seller("closing-seller", "closing-seller", "password", "seller@test.com"),
                now + 100,
                now + 300);
        manager.addAuction(auction);

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try (ServerSocket serverSocket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Future<?> handlerTask = executor.submit(() -> {
                try (Socket accepted = serverSocket.accept()) {
                    new ClientHandler(accepted, manager).run();
                } catch (Exception exception) {
                    throw new RuntimeException(exception);
                }
            });

            try (Socket clientSocket = new Socket(
                    InetAddress.getLoopbackAddress(), serverSocket.getLocalPort());
                 ObjectOutputStream output = new ObjectOutputStream(clientSocket.getOutputStream())) {
                clientSocket.setSoTimeout(4_000);
                output.flush();
                try (ObjectInputStream input = new ObjectInputStream(clientSocket.getInputStream())) {
                    Response push = (Response) input.readObject();
                    assertTrue(push.isSuccess());
                    assertEquals(Response.Type.PUSH_AUCTION_CLOSED, push.getType());
                    assertInstanceOf(Auction.class, push.getData());
                }
            }

            handlerTask.get(3, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void testAuctionCreationAndStartArePushedToConnectedClient() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try (ServerSocket serverSocket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Future<?> handlerTask = executor.submit(() -> {
                try (Socket accepted = serverSocket.accept()) {
                    new ClientHandler(accepted, manager).run();
                } catch (Exception exception) {
                    throw new RuntimeException(exception);
                }
            });

            try (Socket clientSocket = new Socket(
                    InetAddress.getLoopbackAddress(), serverSocket.getLocalPort());
                 ObjectOutputStream output = new ObjectOutputStream(clientSocket.getOutputStream())) {
                clientSocket.setSoTimeout(4_000);
                output.flush();
                try (ObjectInputStream input = new ObjectInputStream(clientSocket.getInputStream())) {
                    long now = System.currentTimeMillis();
                    long startTime = now + 60_000L;
                    Auction auction = new Auction(
                            "starting-auction",
                            new Electronics("starting-item", "Starting laptop", "Test item",
                                    100.0, "TestBrand", 12),
                            new Seller("starting-seller", "starting-seller", "password", "seller@test.com"),
                            startTime,
                            startTime + 10_000L);
                    manager.addAuction(auction);
                    Response createdPush = (Response) input.readObject();
                    assertTrue(createdPush.isSuccess());
                    assertEquals(Response.Type.PUSH_AUCTION_UPDATED, createdPush.getType());
                    Auction createdAuction = assertInstanceOf(Auction.class, createdPush.getData());
                    assertEquals(auction.getAuctionId(), createdAuction.getAuctionId());

                    auction.checkTimeAndUpdateStatus(startTime);

                    Response statusPush = (Response) input.readObject();
                    assertTrue(statusPush.isSuccess());
                    assertEquals(Response.Type.PUSH_AUCTION_STATUS, statusPush.getType());
                    Auction pushedAuction = assertInstanceOf(Auction.class, statusPush.getData());
                    assertEquals(AuctionStatus.RUNNING, pushedAuction.getStatus());
                }
            }

            handlerTask.get(3, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }
    }

    private void runWithHandler(ClientSession session) throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try (ServerSocket serverSocket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Future<?> handlerTask = executor.submit(() -> {
                try (Socket accepted = serverSocket.accept()) {
                    new ClientHandler(accepted, manager).run();
                } catch (Exception exception) {
                    throw new RuntimeException(exception);
                }
            });

            try (Socket clientSocket = new Socket(
                    InetAddress.getLoopbackAddress(), serverSocket.getLocalPort());
                 ObjectOutputStream output = new ObjectOutputStream(clientSocket.getOutputStream())) {
                clientSocket.setSoTimeout(3_000);
                output.flush();
                try (ObjectInputStream input = new ObjectInputStream(clientSocket.getInputStream())) {
                    session.execute(output, input);
                }
            }

            handlerTask.get(3, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }
    }

    private Response sendObject(
            ObjectOutputStream output, ObjectInputStream input, Object payload) throws Exception {
        output.reset();
        output.writeObject(payload);
        output.flush();
        Response response;
        do {
            response = (Response) input.readObject();
        } while (response.getType() != Response.Type.REPLY);
        return response;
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

    @FunctionalInterface
    private interface ClientSession {
        void execute(ObjectOutputStream output, ObjectInputStream input) throws Exception;
    }
}
