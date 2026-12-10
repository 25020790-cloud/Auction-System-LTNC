package ddc.server.manager;

import ddc.server.dao.StorageManager;
import ddc.server.exception.AuctionClosedException;
import ddc.server.exception.AuthenticationException;
import ddc.server.exception.InvalidBidException;
import ddc.server.model.Auction;
import ddc.server.model.AuctionStatus;
import ddc.server.model.AutoBidConfig;
import ddc.server.model.Bid;
import ddc.server.model.user.Bidder;
import ddc.server.model.user.User;
import ddc.server.observer.AuctionObserver;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Lớp quản lý người dùng và phiên đấu giá, đồng thời lưu trạng thái xuống file.
 */
public class AuctionManager {

    private static volatile AuctionManager instance;

    // Các collection này an toàn khi luồng nền đang duyệt dữ liệu.
    private final Map<String, Auction> auctions;
    private final List<User> users;
    private final StorageManager storageManager;
    private final Object persistenceLock = new Object();
    private final List<AuctionObserver> observers = new CopyOnWriteArrayList<>();
    private final Map<String, Object> auctionOperationLocks = new ConcurrentHashMap<>();
    private final AutoBidEngine autoBidEngine = new AutoBidEngine();
    private final AuctionScheduler scheduler;

    private AuctionManager() {
        this(new StorageManager());
    }

    AuctionManager(StorageManager storageManager) {
        this.storageManager = Objects.requireNonNull(storageManager, "storageManager cannot be null");
        auctions = new ConcurrentHashMap<>();
        users = new CopyOnWriteArrayList<>();
        scheduler = new AuctionScheduler(this);
        loadPersistedData();
        startStatusChecker();
    }

    /**
     * Trả về đối tượng AuctionManager duy nhất của chương trình.
     */
    public static AuctionManager getInstance() {
        if (instance == null) {
            synchronized (AuctionManager.class) {
                if (instance == null) {
                    instance = new AuctionManager();
                }
            }
        }
        return instance;
    }

    /**
     * Thêm một người dùng để có thể xác thực khi đăng nhập.
     */
    public void addUser(User user) {
        if (user == null) {
            throw new IllegalArgumentException("User cannot be null");
        }
        users.add(user);
        persistState();
    }

    /** Registers a user and rejects duplicate IDs or usernames. */
    public synchronized void registerUser(User user) {
        if (user == null || isBlank(user.getUserId()) || isBlank(user.getUserName())) {
            throw new IllegalArgumentException("User, userId, and username are required");
        }

        boolean alreadyRegistered = users.stream().anyMatch(existing ->
                user.getUserId().equals(existing.getUserId())
                        || user.getUserName().equals(existing.getUserName()));
        if (alreadyRegistered) {
            throw new IllegalArgumentException("User ID or username is already registered");
        }

        addUser(user);
    }

    /**
     * Kiểm tra tên đăng nhập và mật khẩu trong danh sách users.
     */
    public User authenticateUser(String username, String password) throws AuthenticationException {
        if (username == null || password == null) {
            throw new AuthenticationException("Tên đăng nhập hoặc mật khẩu không chính xác.");
        }

        for (User user : users) {
            if (username.equals(user.getUserName()) && user.matchesPassword(password)) {
                if (!user.isActive()) {
                    throw new AuthenticationException("Tài khoản đã bị khóa hoặc chưa được kích hoạt.");
                }
                return user;
            }
        }

        throw new AuthenticationException("Tên đăng nhập hoặc mật khẩu không chính xác.");
    }

    /**
     * Thêm một phiên đấu giá mới theo auctionId.
     */
    public void addAuction(Auction auction) {
        if (auction == null || isBlank(auction.getAuctionId())) {
            throw new IllegalArgumentException("Auction and auctionId are required");
        }
        if (auctions.putIfAbsent(auction.getAuctionId(), auction) != null) {
            throw new IllegalArgumentException("Auction ID is already registered");
        }
        for (AuctionObserver observer : observers) auction.attach(observer);
        persistState();
    }

    /**
     * Updates an auction before it starts and before any bid has been accepted.
     * The auction ID remains the identity of the stored record.
     */
    public synchronized boolean updateAuction(Auction updatedAuction) {
        if (updatedAuction == null || isBlank(updatedAuction.getAuctionId())) {
            throw new IllegalArgumentException("Auction and auctionId cannot be null");
        }

        Auction currentAuction = auctions.get(updatedAuction.getAuctionId());
        if (currentAuction == null) {
            return false;
        }
        ensureAuctionEditable(currentAuction);
        if (updatedAuction.getStatus() != AuctionStatus.OPEN) {
            throw new IllegalArgumentException("Updated auction must remain OPEN");
        }

        auctions.put(updatedAuction.getAuctionId(), updatedAuction);
        for (AuctionObserver observer : observers) {
            updatedAuction.attach(observer);
        }
        persistState();
        return true;
    }

    /** Deletes an auction before it strts and before any bid has been accepted. */
    public synchronized boolean deleteAuction(String auctionId) {
        if (isBlank(auctionId)) {
            return false;
        }

        Auction auction = auctions.get(auctionId);
        if (auction == null) {
            return false;
        }
        ensureAuctionEditable(auction);
        Auction removed = auctions.remove(auctionId);
        if (removed != null) {
            for (AuctionObserver observer : observers) {
                removed.detach(observer);
            }
            persistState();
            return true;
        }
        return false;
    }

    public boolean deleteAuction(int auctionId) {
        return deleteAuction(String.valueOf(auctionId));
    }

    public void attachObserver(AuctionObserver observer) {
        if (observer == null) return;
        observers.add(observer);
        for (Auction auction : auctions.values()) auction.attach(observer);
    }

    public void detachObserver(AuctionObserver observer) {
        observers.remove(observer);
        for (Auction auction : auctions.values()) auction.detach(observer);
    }

    public Auction getAuctionById(String auctionId) {
        if (auctionId == null) {
            return null;
        }
        return auctions.get(auctionId);
    }

    public Auction getAuctionById(int auctionId) {
        return getAuctionById(String.valueOf(auctionId));
    }

    /**
     * Trả về bản sao để code bên ngoài không sửa trực tiếp collection bên trong.
     */
    public List<Auction> getAllAuctions() {
        return new ArrayList<>(auctions.values());
    }

    public List<User> getAllUsers() {
        return new ArrayList<>(users);
    }

    /**
     * Tìm phiên đấu giá, sau đó ủy quyền việc kiểm tra và cập nhật giá cho Auction.
     */
    public boolean processBid(int auctionId, Bid bid)
            throws InvalidBidException, AuctionClosedException {
        return processBid(String.valueOf(auctionId), bid);
    }

    /**
     * Phiên bản dùng String để phù hợp với auctionId trong lớp Auction hiện tại.
     */
    public boolean processBid(String auctionId, Bid bid)
            throws InvalidBidException, AuctionClosedException {
        Auction auction = getAuctionById(auctionId);

        if (auction == null) {
            throw new AuctionClosedException("Không tìm thấy phiên đấu giá với ID: " + auctionId);
        }

        synchronized (operationLock(auctionId)) {
            boolean accepted = auction.placeBid(bid);
            if (accepted) {
                extendAuctionForBid(auction, bid);
                autoBidEngine.processAuction(auction);
                persistState();
            }
            return accepted;
        }
    }

    /** Registers or replaces a bidder's automatic bidding limit for an auction. */
    public int registerAutoBid(String auctionId, Bidder bidder, double maxBid, double increment)
            throws InvalidBidException, AuctionClosedException {
        Auction auction = getAuctionById(auctionId);
        if (auction == null) {
            throw new AuctionClosedException("Không tìm thấy phiên đấu giá với ID: " + auctionId);
        }
        if (bidder == null || !bidder.isActive()) {
            throw new InvalidBidException("Người đấu giá không hợp lệ hoặc không hoạt động.");
        }
        if (auction.isSeller(bidder)) {
            throw new InvalidBidException("Người bán không thể tự đặt giá sản phẩm của mình.");
        }

        synchronized (operationLock(auctionId)) {
            AuctionStatus status = auction.getStatus();
            if (status != AuctionStatus.OPEN && status != AuctionStatus.RUNNING) {
                throw new AuctionClosedException("Không thể đăng ký Auto-Bid khi phiên đã kết thúc.");
            }
            if (!Double.isFinite(maxBid) || maxBid <= auction.getCurrentPrice()) {
                throw new InvalidBidException("Giá tối đa phải cao hơn giá hiện tại.");
            }

            auction.registerAutoBid(new AutoBidConfig(bidder, maxBid, increment, LocalDateTime.now()));
            int automaticBidCount = autoBidEngine.processAuction(auction);
            persistState();
            return automaticBidCount;
        }
    }

    /** Confirms payment after an auction has finished. */
    public boolean confirmPayment(String auctionId) {
        Auction auction = getAuctionById(auctionId);
        if (auction == null) {
            return false;
        }

        boolean changed = auction.setStatus(AuctionStatus.PAID);
        if (changed) {
            persistState();
        }
        return changed;
    }

    public boolean confirmPayment(int auctionId) {
        return confirmPayment(String.valueOf(auctionId));
    }

    /** Cancels an auction that has not been paid. */
    public boolean cancelAuction(String auctionId) {
        Auction auction = getAuctionById(auctionId);
        if (auction == null) {
            return false;
        }

        boolean changed = auction.setStatus(AuctionStatus.CANCELED);
        if (changed) {
            persistState();
        }
        return changed;
    }

    public boolean cancelAuction(int auctionId) {
        return cancelAuction(String.valueOf(auctionId));
    }

    /**
     * Giữ lại tên hàm cũ để các lớp gọi trước đây vẫn hoạt động.
     */
    public boolean placeBid(String auctionId, Bid bid)
            throws InvalidBidException, AuctionClosedException {
        return processBid(auctionId, bid);
    }

    /** Starts the scheduled status checker; repeated calls are idempotent. */
    public synchronized void startStatusChecker() {
        scheduler.start();
    }

    /** Stops the scheduled status checker when the manager is no longer needed. */
    public synchronized void stopStatusChecker() {
        scheduler.stop();
    }

    public boolean isStatusCheckerRunning() {
        return scheduler.isRunning();
    }

    /**
     * Auction tự chuyển OPEN -> RUNNING và RUNNING -> FINISHED theo thời gian hiện tại.
     * Nếu hết giờ mà chưa có lượt đặt giá, phiên được chuyển sang CANCELED.
     */
    public void checkAuctionStatuses() {
        long currentTime = System.currentTimeMillis();
        boolean statusChanged = false;

        for (Auction auction : auctions.values()) {
            synchronized (operationLock(auction.getAuctionId())) {
                AuctionStatus currentStatus = auction.getStatus();
                boolean expiredWithoutBids = (currentStatus == AuctionStatus.OPEN
                        || currentStatus == AuctionStatus.RUNNING)
                        && currentTime >= auction.getEndTime()
                        && auction.getBidHistory().isEmpty();

                if (expiredWithoutBids) {
                    if (auction.setStatus(AuctionStatus.CANCELED)) {
                        statusChanged = true;
                    }
                    continue;
                }

                AuctionStatus previousStatus = auction.getStatus();
                auction.checkTimeAndUpdateStatus(currentTime);
                AuctionStatus newStatus = auction.getStatus();
                if (previousStatus != newStatus) {
                    statusChanged = true;
                    if (newStatus == AuctionStatus.RUNNING) {
                        autoBidEngine.processAuction(auction);
                    }
                }
            }
        }

        if (statusChanged) {
            persistState();
        }
    }

    private void loadPersistedData() {
        try {
            for (User user : storageManager.loadUsers()) {
                users.add(user);
            }
            for (Auction auction : storageManager.loadAuctions()) {
                auctions.put(auction.getAuctionId(), auction);
            }
        } catch (IOException | ClassNotFoundException exception) {
            throw new IllegalStateException("Could not load auction data from storage", exception);
        }
    }

    public void persistState() {
        synchronized (persistenceLock) {
            try {
                storageManager.saveAll(new ArrayList<>(users), new ArrayList<>(auctions.values()));
            } catch (IOException exception) {
                throw new IllegalStateException("Could not save auction data to storage", exception);
            }
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private Object operationLock(String auctionId) {
        return auctionOperationLocks.computeIfAbsent(auctionId, ignored -> new Object());
    }

    private void extendAuctionForBid(Auction auction, Bid bid) {
        LocalDateTime bidTime = LocalDateTime.ofInstant(
                Instant.ofEpochMilli(bid.getTimestamp()), ZoneId.systemDefault());
        if (auction.extendEndTimeIfNeeded(bidTime)) {
            // Push the updated auction so clients receive the extended endTime immediately.
            auction.notifyObservers(auction, bid);
        }
    }

    private void ensureAuctionEditable(Auction auction) {
        if (auction.getStatus() != AuctionStatus.OPEN) {
            throw new IllegalStateException("Only an OPEN auction can be edited or deleted");
        }
        if (!auction.getBidHistory().isEmpty()) {
            throw new IllegalStateException("An auction with bids cannot be edited or deleted");
        }
    }
}
