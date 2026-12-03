package ddc.server.manager;

import ddc.server.dao.StorageManager;
import ddc.server.exception.AuctionClosedException;
import ddc.server.exception.AuthenticationException;
import ddc.server.exception.InvalidBidException;
import ddc.server.model.Auction;
import ddc.server.model.AuctionStatus;
import ddc.server.model.Bid;
import ddc.server.model.user.User;
import ddc.server.observer.AuctionObserver;

import java.io.IOException;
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

    private Thread statusCheckerThread;
    private volatile boolean isRunning;

    private AuctionManager() {
        this(new StorageManager());
    }

    AuctionManager(StorageManager storageManager) {
        this.storageManager = Objects.requireNonNull(storageManager, "storageManager cannot be null");
        auctions = new ConcurrentHashMap<>();
        users = new CopyOnWriteArrayList<>();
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
            if (username.equals(user.getUserName()) && password.equals(user.getPassword())) {
                return user;
            }
        }

        throw new AuthenticationException("Tên đăng nhập hoặc mật khẩu không chính xác.");
    }

    /**
     * Thêm hoặc cập nhật một phiên đấu giá theo auctionId.
     */
    public void addAuction(Auction auction) {
        if (auction == null || auction.getAuctionId() == null) {
            throw new IllegalArgumentException("Auction and auctionId cannot be null");
        }
        auctions.put(auction.getAuctionId(), auction);
        for (AuctionObserver observer : observers) auction.attach(observer);
        persistState();
    }

    private final List<AuctionObserver> observers = new CopyOnWriteArrayList<>();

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

        boolean accepted = auction.placeBid(bid);
        if (accepted) {
            persistState();
        }
        return accepted;
    }

    /**
     * Giữ lại tên hàm cũ để các lớp gọi trước đây vẫn hoạt động.
     */
    public boolean placeBid(String auctionId, Bid bid)
            throws InvalidBidException, AuctionClosedException {
        return processBid(auctionId, bid);
    }

    /**
     * Khởi động một daemon thread để quét trạng thái mỗi giây.
     */
    public synchronized void startStatusChecker() {
        if (isRunning) {
            return;
        }

        isRunning = true;
        statusCheckerThread = new Thread(() -> {
            while (isRunning) {
                checkAuctionStatuses();

                try {
                    Thread.sleep(1000);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    isRunning = false;
                }
            }
        }, "Auction-Status-Checker");

        statusCheckerThread.setDaemon(true);
        statusCheckerThread.start();
    }

    /**
     * Dừng daemon thread khi ứng dụng không cần quản lý đấu giá nữa.
     */
    public synchronized void stopStatusChecker() {
        isRunning = false;

        if (statusCheckerThread != null) {
            statusCheckerThread.interrupt();
        }
    }

    /**
     * Auction tự chuyển OPEN -> RUNNING và RUNNING -> FINISHED theo thời gian hiện tại.
     */
    public void checkAuctionStatuses() {
        long currentTime = System.currentTimeMillis();
        boolean statusChanged = false;

        for (Auction auction : auctions.values()) {
            AuctionStatus previousStatus = auction.getStatus();
            auction.checkTimeAndUpdateStatus(currentTime);
            if (previousStatus != auction.getStatus()) {
                statusChanged = true;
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

    private void persistState() {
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
}
