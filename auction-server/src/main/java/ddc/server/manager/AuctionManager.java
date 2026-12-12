package ddc.server.manager;

import ddc.server.dao.StorageManager;
import ddc.server.exception.AuctionClosedException;
import ddc.server.exception.AuthenticationException;
import ddc.server.exception.InvalidBidException;
import ddc.server.model.Auction;
import ddc.server.model.AuctionStatus;
import ddc.server.model.AutoBidConfig;
import ddc.server.model.Bid;
import ddc.server.model.user.Admin;
import ddc.server.model.user.Bidder;
import ddc.server.model.user.Seller;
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
    private final Object walletLock = new Object();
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

        if (user instanceof Bidder) {
            ((Bidder) user).setBalance(User.INITIAL_WALLET_BALANCE);
        } else if (user instanceof Seller) {
            ((Seller) user).setBalance(User.INITIAL_WALLET_BALANCE);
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

        if (auction.getItem() == null || auction.getSeller() == null) {
            throw new IllegalArgumentException("Item and seller are required");
        }

        if (!Double.isFinite(auction.getItem().getStartingPrice())
                || auction.getItem().getStartingPrice() <= 0) {
            throw new IllegalArgumentException("Starting price must be positive");
        }

        if (auctions.putIfAbsent(auction.getAuctionId(), auction) != null) {
            throw new IllegalArgumentException("Auction ID is already registered");
        }

        for (AuctionObserver observer : observers) {
            auction.attach(observer);
        }

        persistState();
        auction.notifyObservers(auction, null);
    }

    /**
     * Updates an auction before it starts and before any bid has been accepted.
     * The auction ID remains the identity of the stored record.
     */
    public boolean updateAuction(Auction updatedAuction) {
        if (updatedAuction == null || isBlank(updatedAuction.getAuctionId())) {
            throw new IllegalArgumentException("Auction and auctionId cannot be null");
        }

        String auctionId = updatedAuction.getAuctionId();
        synchronized (operationLock(auctionId)) {
            Auction currentAuction = auctions.get(auctionId);
            if (currentAuction == null) {
                return false;
            }
            ensureAuctionEditable(currentAuction);
            if (updatedAuction.getStatus() != AuctionStatus.OPEN) {
                throw new IllegalArgumentException("Updated auction must remain OPEN");
            }
            if (!sameUser(currentAuction.getSeller(), updatedAuction.getSeller())) {
                throw new IllegalArgumentException("Auction seller cannot be changed");
            }
            if (updatedAuction.getItem() == null
                    || !Double.isFinite(updatedAuction.getItem().getStartingPrice())
                    || updatedAuction.getItem().getStartingPrice() <= 0) {
                throw new IllegalArgumentException("Starting price must be positive");
            }
            if (updatedAuction.getStartTime() <= System.currentTimeMillis()) {
                throw new IllegalStateException("Auction start time must be in the future");
            }
            if (updatedAuction.getEndTime() <= updatedAuction.getStartTime()) {
                throw new IllegalArgumentException("Auction end time must be after start time");
            }

            for (AutoBidConfig config : currentAuction.getAutoBidConfigs()) {
                updatedAuction.registerAutoBid(config);
            }
            for (AuctionObserver observer : observers) {
                currentAuction.detach(observer);
                updatedAuction.attach(observer);
            }
            auctions.put(auctionId, updatedAuction);
            try {
                persistState();
            } catch (RuntimeException exception) {
                auctions.put(auctionId, currentAuction);
                for (AuctionObserver observer : observers) {
                    updatedAuction.detach(observer);
                    currentAuction.attach(observer);
                }
                throw exception;
            }
            updatedAuction.notifyObservers(updatedAuction, null);
            return true;
        }
    }

    /** Deletes an auction before it strts and before any bid has been accepted. */
    public boolean deleteAuction(String auctionId) {
        if (isBlank(auctionId)) {
            return false;
        }

        synchronized (operationLock(auctionId)) {
            Auction auction = auctions.get(auctionId);
            if (auction == null) {
                return false;
            }
            ensureAuctionEditable(auction);
            if (!auctions.remove(auctionId, auction)) {
                return false;
            }
            for (AuctionObserver observer : observers) {
                auction.detach(observer);
            }
            try {
                persistState();
            } catch (RuntimeException exception) {
                auctions.put(auctionId, auction);
                for (AuctionObserver observer : observers) {
                    auction.attach(observer);
                }
                throw exception;
            }
            for (AuctionObserver observer : observers) {
                observer.onAuctionDeleted(auction);
            }
            return true;
        }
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

    /** Returns user records only to a currently active, registered administrator. */
    public List<User> getUsersForAdmin(User requester) throws AuthenticationException {
        requireAdministrator(requester);
        return getAllUsers();
    }

    /** Changes an account's login/access status and persists it before returning. */
    public User setUserActive(User requester, String userId, boolean active)
            throws AuthenticationException {
        synchronized (walletLock) {
            requireAdministrator(requester);
            if (isBlank(userId)) {
                throw new IllegalArgumentException("User ID is required");
            }

            User target = users.stream()
                    .filter(user -> Objects.equals(user.getUserId(), userId))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy tài khoản."));
            if (!active && Objects.equals(requester.getUserId(), target.getUserId())) {
                throw new IllegalArgumentException("Admin không thể tự khóa tài khoản của mình.");
            }
            if (target.isActive() == active) {
                return target;
            }

            boolean previousStatus = target.isActive();
            target.setActive(active);
            try {
                persistState();
            } catch (RuntimeException exception) {
                target.setActive(previousStatus);
                throw exception;
            }
            return target;
        }
    }

    private void requireAdministrator(User requester) throws AuthenticationException {
        if (!(requester instanceof Admin) || !requester.isActive()) {
            throw new AuthenticationException("Chỉ Admin đang hoạt động mới được quản lý tài khoản.");
        }
        boolean registeredAdmin = users.stream().anyMatch(user -> user instanceof Admin
                && user.isActive()
                && Objects.equals(user.getUserId(), requester.getUserId()));
        if (!registeredAdmin) {
            throw new AuthenticationException("Tài khoản Admin không hợp lệ.");
        }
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
            if (auctions.get(auctionId) != auction) {
                throw new AuctionClosedException("Phiên đấu giá không còn khả dụng.");
            }
            synchronized (walletLock) {
                if (bid == null || bid.getBidder() == null) {
                    throw new InvalidBidException("Bid hoặc người đấu giá không hợp lệ.");
                }
                Bidder authenticatedBidder = canonicalBidder(bid.getBidder());
                bid.setBidder(authenticatedBidder);
                double availableFunds = availableFundsForBidder(authenticatedBidder, auctionId);
                if (bid.getAmount() > availableFunds) {
                    throw new InvalidBidException("Số dư khả dụng không đủ cho mức giá này.");
                }

                boolean accepted = auction.placeBid(bid);
                if (accepted) {
                    extendAuctionForBid(auction, bid);
                    autoBidEngine.processAuction(auction,
                            bidder -> availableFundsForBidder(bidder, auctionId));
                    persistState();
                }
                return accepted;
            }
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
        bidder = canonicalBidder(bidder);

        synchronized (operationLock(auctionId)) {
            if (auctions.get(auctionId) != auction) {
                throw new AuctionClosedException("Phiên đấu giá không còn khả dụng.");
            }
            synchronized (walletLock) {
                AuctionStatus status = auction.getStatus();
                if (status != AuctionStatus.OPEN && status != AuctionStatus.RUNNING) {
                    throw new AuctionClosedException("Không thể đăng ký Auto-Bid khi phiên đã kết thúc.");
                }
                if (!Double.isFinite(maxBid) || maxBid <= auction.getCurrentPrice()) {
                    throw new InvalidBidException("Giá tối đa phải cao hơn giá hiện tại.");
                }
                if (maxBid > availableFundsForBidder(bidder, auctionId)) {
                    throw new InvalidBidException("Số dư khả dụng không đủ cho mức Auto-Bid tối đa này.");
                }

                auction.registerAutoBid(new AutoBidConfig(bidder, maxBid, increment, LocalDateTime.now()));
                int automaticBidCount = autoBidEngine.processAuction(auction,
                        candidate -> availableFundsForBidder(candidate, auctionId));
                persistState();
                return automaticBidCount;
            }
        }
    }

    /** Confirms payment after an auction has finished; already-paid auctions are idempotent. */
    public boolean confirmPayment(String auctionId) {
        Auction auction = getAuctionById(auctionId);
        if (auction == null) {
            return false;
        }

        synchronized (operationLock(auctionId)) {
            synchronized (walletLock) {
                if (auction.getStatus() == AuctionStatus.PAID) {
                    return true;
                }
                if (auction.getStatus() != AuctionStatus.FINISHED) {
                    return false;
                }
                if (!auction.getBidHistory().isEmpty()) {
                    return settleFinishedAuction(auction);
                }
                if (!auction.setStatus(AuctionStatus.PAID, false)) {
                    return false;
                }
                try {
                    persistState();
                    auction.notifyObservers(auction, null);
                    return true;
                } catch (RuntimeException exception) {
                    auction.rollbackPaidStatus();
                    auction.rollbackPaymentSettlement();
                    throw exception;
                }
            }
        }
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

        synchronized (operationLock(auctionId)) {
            synchronized (walletLock) {
                if (auction.isPaymentSettled()) {
                    return false;
                }
                boolean changed = auction.setStatus(AuctionStatus.CANCELED);
                if (changed) {
                    persistState();
                }
                return changed;
            }
        }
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
     * Advances auction states by time. A finished auction with bids is settled and changed to PAID;
     * an auction that expires without bids is canceled.
     */
    public void checkAuctionStatuses() {
        long currentTime = System.currentTimeMillis();
        boolean statusChanged = false;

        for (Auction auction : auctions.values()) {
            synchronized (operationLock(auction.getAuctionId())) {
                synchronized (walletLock) {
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
                            autoBidEngine.processAuction(auction,
                                    bidder -> availableFundsForBidder(bidder, auction.getAuctionId()));
                        }
                    }
                    if (newStatus == AuctionStatus.FINISHED
                            && settleFinishedAuction(auction)) {
                        statusChanged = true;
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
            Map<String, User> usersById = new ConcurrentHashMap<>();
            for (User user : users) {
                if (user.getUserId() != null) {
                    usersById.put(user.getUserId(), user);
                }
            }
            for (Auction auction : auctions.values()) {
                auction.rebindUsers(usersById);
            }
        } catch (IOException | ClassNotFoundException exception) {
            throw new IllegalStateException("Could not load auction data from storage", exception);
        }
    }

    public void persistState() {
        synchronized (walletLock) {
            synchronized (persistenceLock) {
                try {
                    storageManager.saveAll(new ArrayList<>(users), new ArrayList<>(auctions.values()));
                } catch (IOException exception) {
                    throw new IllegalStateException("Could not save auction data to storage", exception);
                }
            }
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private Object operationLock(String auctionId) {
        return auctionOperationLocks.computeIfAbsent(auctionId, ignored -> new Object());
    }

    /** Funds left after reserving each bidder's maximum possible spend in other auctions. */
    private double availableFundsForBidder(Bidder bidder, String excludedAuctionId) {
        if (bidder == null) {
            return 0;
        }
        double reserved = 0;
        for (Auction otherAuction : auctions.values()) {
            if (Objects.equals(excludedAuctionId, otherAuction.getAuctionId())) {
                continue;
            }
            AuctionStatus status = otherAuction.getStatus();
            if (status != AuctionStatus.OPEN && status != AuctionStatus.RUNNING
                    && status != AuctionStatus.FINISHED) {
                continue;
            }
            if (status == AuctionStatus.FINISHED && otherAuction.isPaymentSettled()) {
                continue;
            }

            double auctionCommitment = 0;
            List<Bid> history = otherAuction.getBidHistory();
            if (!history.isEmpty()) {
                Bid leadingBid = history.get(history.size() - 1);
                if (sameUser(leadingBid.getBidder(), bidder)) {
                    auctionCommitment = leadingBid.getAmount();
                }
            }
            if (status == AuctionStatus.OPEN || status == AuctionStatus.RUNNING) {
                for (AutoBidConfig config : otherAuction.getAutoBidConfigs()) {
                    if (sameUser(config.getBidder(), bidder)) {
                        auctionCommitment = Math.max(auctionCommitment, config.getMaxBid());
                    }
                }
            }
            reserved += auctionCommitment;
        }
        return Math.max(0, bidder.getBalance() - reserved);
    }

    /** Transfers the winning amount once and persists the auction as PAID. */
    private boolean settleFinishedAuction(Auction auction) {
        if (auction.getStatus() != AuctionStatus.FINISHED) {
            return false;
        }
        List<Bid> history = auction.getBidHistory();
        if (history.isEmpty()) {
            return false;
        }

        boolean alreadySettled = auction.isPaymentSettled();
        Bidder bidder = null;
        Seller seller = null;
        double bidderBalanceBefore = 0;
        double sellerBalanceBefore = 0;
        if (!alreadySettled) {
            Bid winningBid = history.get(history.size() - 1);
            bidder = canonicalBidder(winningBid.getBidder());
            seller = canonicalSeller(auction.getSeller());
            double amount = winningBid.getAmount();
            if (bidder == null || seller == null || sameUser(bidder, seller)
                    || !Double.isFinite(amount) || amount <= 0 || bidder.getBalance() < amount
                    || !Double.isFinite(seller.getBalance() + amount)) {
                return false;
            }

            bidderBalanceBefore = bidder.getBalance();
            sellerBalanceBefore = seller.getBalance();
            if (!bidder.withdraw(amount)) {
                return false;
            }
            seller.addBalance(amount);
        }
        if (!auction.setStatus(AuctionStatus.PAID, false)) {
            if (!alreadySettled) {
                bidder.setBalance(bidderBalanceBefore);
                seller.setBalance(sellerBalanceBefore);
            }
            return false;
        }

        try {
            persistState();
            auction.notifyObservers(auction, null);
            return true;
        } catch (RuntimeException exception) {
            auction.rollbackPaidStatus();
            if (!alreadySettled) {
                bidder.setBalance(bidderBalanceBefore);
                seller.setBalance(sellerBalanceBefore);
                auction.rollbackPaymentSettlement();
            }
            throw exception;
        }
    }

    private Bidder canonicalBidder(Bidder bidder) {
        if (bidder == null) {
            return null;
        }
        return users.stream()
                .filter(user -> user instanceof Bidder && Objects.equals(user.getUserId(), bidder.getUserId()))
                .map(user -> (Bidder) user)
                .findFirst()
                .orElse(bidder);
    }

    private Seller canonicalSeller(Seller seller) {
        if (seller == null) {
            return null;
        }
        return users.stream()
                .filter(user -> user instanceof Seller && Objects.equals(user.getUserId(), seller.getUserId()))
                .map(user -> (Seller) user)
                .findFirst()
                .orElse(seller);
    }

    private boolean sameUser(User first, User second) {
        return first != null && second != null && first.getUserId() != null
                && first.getUserId().equals(second.getUserId());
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
