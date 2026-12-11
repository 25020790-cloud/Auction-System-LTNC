package ddc.server.network;

import ddc.server.exception.AuctionClosedException;
import ddc.server.exception.AuthenticationException;
import ddc.server.exception.InvalidBidException;
import ddc.server.manager.AuctionManager;
import ddc.server.model.Auction;
import ddc.server.model.Bid;
import ddc.server.model.user.Admin;
import ddc.server.model.user.Bidder;
import ddc.server.model.user.Seller;
import ddc.server.model.user.User;
import ddc.server.model.item.Item;
import ddc.server.model.AuctionStatus;
import ddc.server.observer.AuctionObserver;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;
import java.util.Objects;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;

public class ClientHandler implements Runnable, AuctionObserver {
    private final Socket clientSocket;
    private final AuctionManager auctionManager;
    private final AuctionServer server;
    private volatile ObjectOutputStream output;
    private User authenticatedUser;
    private final ThreadLocal<Boolean> processingRequest = ThreadLocal.withInitial(() -> false);

    public ClientHandler(Socket clientSocket) {
        this(clientSocket, AuctionManager.getInstance());
    }

    public ClientHandler(Socket clientSocket, AuctionManager auctionManager) {
        this(clientSocket, auctionManager, null);
    }

    ClientHandler(Socket clientSocket, AuctionManager auctionManager, AuctionServer server) {
        this.clientSocket = Objects.requireNonNull(clientSocket, "clientSocket cannot be null");
        this.auctionManager = Objects.requireNonNull(auctionManager, "auctionManager cannot be null");
        this.server = server;
    }

    @Override
    public void run() {
        try (Socket socket = clientSocket;
             ObjectOutputStream stream = new ObjectOutputStream(socket.getOutputStream())) {
            this.output = stream;
            auctionManager.attachObserver(this);
            stream.flush();
            try (ObjectInputStream input = new ObjectInputStream(socket.getInputStream())) {
                while (!socket.isClosed()) {
                    Object incoming;
                    try {
                        incoming = input.readObject();
                    } catch (EOFException exception) {
                        break;
                    }

                    Response response;
                    if (incoming instanceof Request) {
                        processingRequest.set(true);
                        try {
                            response = handleRequest((Request) incoming);
                        } finally {
                            processingRequest.remove();
                        }
                    } else {
                        response = failure("Invalid request: expected a Request object");
                    }

                    sendResponse(response);
                }
            }
        } catch (IOException | ClassNotFoundException exception) {
            System.err.println("Client connection failed: " + exception.getMessage());
        } finally {
            auctionManager.detachObserver(this);
            output = null;
            if (server != null) server.removeClient(this);
            try {
                clientSocket.close();
            } catch (IOException ignored) {
            }
        }
    }

    public synchronized void sendResponse(Response response) {
        ObjectOutputStream stream = output;
        if (stream == null || response == null) return;
        try {
            stream.reset();
            stream.writeObject(response);
            stream.flush();
        } catch (IOException exception) {
            try { clientSocket.close(); } catch (IOException ignored) { }
        }
    }

    void closeConnection() {
        try {
            clientSocket.close();
        } catch (IOException ignored) {
        }
    }

    @Override
    public void update(Auction auction, Bid newBid) {
        if (output == null || auction == null) return;
        if (newBid != null) {
            if (!processingRequest.get()) {
                sendResponse(new Response(true, "Bid updated", auction,
                        Response.Type.PUSH_BID_UPDATE));
            }
        } else if (auction.getStatus() == AuctionStatus.RUNNING) {
            sendResponse(new Response(true, "Auction started", auction,
                    Response.Type.PUSH_AUCTION_STATUS));
        } else if (auction.getStatus() == AuctionStatus.OPEN) {
            sendResponse(new Response(true, "Auction updated", auction,
                    Response.Type.PUSH_AUCTION_UPDATED));
        } else if (auction.getStatus() == AuctionStatus.FINISHED
                || auction.getStatus() == AuctionStatus.CANCELED
                || auction.getStatus() == AuctionStatus.PAID) {
            sendResponse(new Response(true, "Auction closed", auction, Response.Type.PUSH_AUCTION_CLOSED));
        }
    }

    @Override
    public void onAuctionDeleted(Auction auction) {
        if (output == null || auction == null || processingRequest.get()) {
            return;
        }
        sendResponse(new Response(true, "Auction deleted", auction,
                Response.Type.PUSH_AUCTION_DELETED));
    }

    private Response handleRequest(Request request) {
        if (request.getAction() == null) {
            return failure("Request action is required");
        }

        try {
            switch (request.getAction()) {
                case LOGIN:
                    return login(request.getPayload());
                case REGISTER:
                    return register(request.getPayload());
                case GET_ALL_AUCTIONS:
                    return new Response(true, "Auction list loaded", auctionManager.getAllAuctions());
                case CREATE_AUCTION:
                    return createAuction(request.getPayload());
                case UPDATE_AUCTION:
                    return updateAuction(request.getPayload());
                case DELETE_AUCTION:
                    return deleteAuction(request.getPayload());
                case PLACE_BID:
                    return placeBid(request.getPayload());
                case REGISTER_AUTO_BID:
                    return registerAutoBid(request.getPayload());
                case GET_ALL_USERS:
                    return getAllUsers();
                case SET_USER_ACTIVE:
                    return setUserActive(request.getPayload());
                default:
                    return failure("Unsupported request action");
            }
        } catch (AuthenticationException | InvalidBidException | AuctionClosedException exception) {
            return failure(exception.getMessage());
        } catch (IllegalArgumentException exception) {
            return failure(exception.getMessage());
        } catch (RuntimeException exception) {
            System.err.println("Could not process client request: " + exception.getMessage());
            return failure("The server could not process the request");
        }
    }

    private Response login(Object payload) throws AuthenticationException {
        authenticatedUser = null;
        Request.Credentials credentials = requirePayload(payload, Request.Credentials.class);
        User user = auctionManager.authenticateUser(credentials.getUsername(), credentials.getPassword());
        if (!user.isActive()) {
            throw new AuthenticationException("Tài khoản đã bị khóa hoặc chưa được kích hoạt.");
        }

        authenticatedUser = user;
        return new Response(true, "Login successful", UserView.from(user));
    }

    private Response register(Object payload) {
        User user = requirePayload(payload, User.class);
        if (user instanceof Admin) {
            throw new IllegalArgumentException("Admin accounts cannot be registered from the client");
        }
        if (!(user instanceof Bidder) && !(user instanceof Seller)) {
            throw new IllegalArgumentException("Only bidder or seller accounts can be registered");
        }
        auctionManager.registerUser(user);
        return new Response(true, "Registration successful", user.getUserId());
    }

    private Response createAuction(Object payload) throws AuthenticationException {
        User user = requireAuthenticatedUser();
        if (!(user instanceof Seller)) {
            throw new AuthenticationException("Only a seller can create an auction");
        }

        Auction submittedAuction = requirePayload(payload, Auction.class);
        validateAuctionImage(submittedAuction.getItem());
        long now = System.currentTimeMillis();
        if (submittedAuction.getStartTime() < now) {
            throw new IllegalArgumentException("Thời gian bắt đầu phải ở hiện tại hoặc trong tương lai.");
        }
        if (submittedAuction.getEndTime() <= submittedAuction.getStartTime()) {
            throw new IllegalArgumentException("Thời gian kết thúc phải sau thời gian bắt đầu.");
        }

        Auction auction = new Auction(
                submittedAuction.getAuctionId(),
                submittedAuction.getItem(),
                (Seller) user,
                submittedAuction.getStartTime(),
                submittedAuction.getEndTime());
        auctionManager.addAuction(auction);
        return new Response(true, "Auction created", auction.getAuctionId());
    }

    private Response updateAuction(Object payload) throws AuthenticationException {
        User user = requireAuthenticatedUser();
        if (!(user instanceof Seller)) {
            throw new AuthenticationException("Only a seller can update an auction");
        }

        Auction submittedAuction = requirePayload(payload, Auction.class);
        validateAuctionImage(submittedAuction.getItem());
        Auction currentAuction = auctionManager.getAuctionById(submittedAuction.getAuctionId());
        if (currentAuction == null) {
            return failure("Không tìm thấy phiên đấu giá.");
        }
        requireAuctionOwner(currentAuction, user);

        try {
            Auction updatedAuction = new Auction(
                    currentAuction.getAuctionId(),
                    submittedAuction.getItem(),
                    (Seller) currentAuction.getSeller(),
                    submittedAuction.getStartTime(),
                    submittedAuction.getEndTime());
            if (!auctionManager.updateAuction(updatedAuction)) {
                return failure("Không thể cập nhật phiên đấu giá.");
            }
            return new Response(true, "Auction updated",
                    auctionManager.getAuctionById(updatedAuction.getAuctionId()));
        } catch (IllegalArgumentException | IllegalStateException exception) {
            return failure(exception.getMessage());
        }
    }

    private Response deleteAuction(Object payload) throws AuthenticationException {
        User user = requireAuthenticatedUser();
        if (!(user instanceof Seller)) {
            throw new AuthenticationException("Only a seller can delete an auction");
        }

        String auctionId = requirePayload(payload, String.class);
        Auction auction = auctionManager.getAuctionById(auctionId);
        if (auction == null) {
            return failure("Không tìm thấy phiên đấu giá.");
        }
        requireAuctionOwner(auction, user);

        try {
            if (!auctionManager.deleteAuction(auctionId)) {
                return failure("Không thể xóa phiên đấu giá.");
            }
            return new Response(true, "Auction deleted", auctionId);
        } catch (IllegalStateException exception) {
            return failure(exception.getMessage());
        }
    }

    private void requireAuctionOwner(Auction auction, User user) throws AuthenticationException {
        if (auction.getSeller() == null
                || !Objects.equals(auction.getSeller().getUserId(), user.getUserId())) {
            throw new AuthenticationException("Bạn chỉ được quản lý phiên đấu giá của mình.");
        }
    }

    private void validateAuctionImage(Item item) {
        if (item == null) {
            throw new IllegalArgumentException("Phiên đấu giá cần có sản phẩm hợp lệ.");
        }

        byte[] imageData = item.getImageData();
        if (imageData == null) {
            return;
        }
        if (imageData.length == 0 || imageData.length > Item.MAX_IMAGE_SIZE_BYTES) {
            throw new IllegalArgumentException("Ảnh phải có dung lượng từ 1 byte đến 5 MB.");
        }

        try (ImageInputStream input = ImageIO.createImageInputStream(
                new ByteArrayInputStream(imageData))) {
            if (input == null) {
                throw new IllegalArgumentException("Không đọc được tệp ảnh đã chọn.");
            }
            java.util.Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new IllegalArgumentException("Tệp đã chọn không phải ảnh PNG, JPG, GIF hoặc BMP hợp lệ.");
            }

            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!Objects.equals(format, "png") && !Objects.equals(format, "jpeg")
                        && !Objects.equals(format, "jpg") && !Objects.equals(format, "gif")
                        && !Objects.equals(format, "bmp")) {
                    throw new IllegalArgumentException("Chỉ chấp nhận ảnh PNG, JPG, GIF hoặc BMP.");
                }

                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || width > 8192 || height > 8192
                        || (long) width * height > 40_000_000L) {
                    throw new IllegalArgumentException("Kích thước ảnh tối đa là 8192 × 8192 pixel.");
                }

                ImageReadParam readParam = reader.getDefaultReadParam();
                int xSubsampling = Math.max(1, (width + 511) / 512);
                int ySubsampling = Math.max(1, (height + 511) / 512);
                readParam.setSourceSubsampling(xSubsampling, ySubsampling, 0, 0);
                if (reader.read(0, readParam) == null) {
                    throw new IllegalArgumentException("Ảnh bị lỗi hoặc không đầy đủ.");
                }
            } finally {
                reader.dispose();
            }
        } catch (IOException exception) {
            throw new IllegalArgumentException("Không thể đọc ảnh đã chọn.", exception);
        }
    }

    private Response placeBid(Object payload)
            throws AuthenticationException, InvalidBidException, AuctionClosedException {
        User user = requireAuthenticatedUser();
        if (!(user instanceof Bidder)) {
            throw new AuthenticationException("Only a bidder can place a bid");
        }

        Request.BidSubmission submission = requirePayload(payload, Request.BidSubmission.class);
        Bid bid = new Bid(UUID.randomUUID().toString(), (Bidder) user,
                submission.getAmount(), System.currentTimeMillis());
        auctionManager.processBid(submission.getAuctionId(), bid);
        Auction auction = auctionManager.getAuctionById(submission.getAuctionId());
        return new Response(true, "Bid placed successfully", auction.getCurrentPrice());
    }

    private Response registerAutoBid(Object payload)
            throws AuthenticationException, InvalidBidException, AuctionClosedException {
        User user = requireAuthenticatedUser();
        if (!(user instanceof Bidder)) {
            throw new AuthenticationException("Only a bidder can register an automatic bid");
        }

        Request.AutoBidSubmission submission = requirePayload(
                payload, Request.AutoBidSubmission.class);
        int automaticBidCount = auctionManager.registerAutoBid(
                submission.getAuctionId(), (Bidder) user,
                submission.getMaxBid(), submission.getIncrement());
        return new Response(true, "Auto-Bid registered", automaticBidCount);
    }

    private Response getAllUsers() throws AuthenticationException {
        User user = requireAuthenticatedUser();
        if (!(user instanceof Admin)) {
            throw new AuthenticationException("Chỉ Admin mới được xem danh sách người dùng.");
        }
        return new Response(true, "User list loaded", auctionManager.getUsersForAdmin(user)
                .stream()
                .map(ManagedUserView::from)
                .collect(Collectors.toList()));
    }

    private Response setUserActive(Object payload) throws AuthenticationException {
        User user = requireAuthenticatedUser();
        if (!(user instanceof Admin)) {
            throw new AuthenticationException("Chỉ Admin mới được khóa hoặc mở khóa tài khoản.");
        }
        Request.UserStatusSubmission submission = requirePayload(
                payload, Request.UserStatusSubmission.class);
        User updatedUser = auctionManager.setUserActive(
                user, submission.getUserId(), submission.isActive());
        return new Response(true, "Trạng thái tài khoản đã được cập nhật.",
                ManagedUserView.from(updatedUser));
    }

    private User requireAuthenticatedUser() throws AuthenticationException {
        if (authenticatedUser == null || !authenticatedUser.isActive()) {
            throw new AuthenticationException("Please log in before performing this action");
        }
        return authenticatedUser;
    }

    private <T> T requirePayload(Object payload, Class<T> payloadType) {
        if (!payloadType.isInstance(payload)) {
            throw new IllegalArgumentException("Invalid payload for request; expected "
                    + payloadType.getSimpleName());
        }
        return payloadType.cast(payload);
    }

    private Response failure(String message) {
        String errorMessage = (message == null || message.trim().isEmpty())
                ? "Request failed"
                : message;
        return new Response(false, errorMessage, null);
    }
}
