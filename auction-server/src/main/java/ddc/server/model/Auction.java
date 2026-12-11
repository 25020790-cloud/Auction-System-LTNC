package ddc.server.model;

import ddc.server.exception.AuctionClosedException;
import ddc.server.exception.InvalidBidException;
import ddc.server.model.item.Item;
import ddc.server.model.user.Bidder;
import ddc.server.model.user.Seller;
import ddc.server.model.user.User;
import ddc.server.observer.AuctionSubject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;

public class Auction extends AuctionSubject  implements Serializable {
    private static final long serialVersionUID = 1L;
    public static final long ANTI_SNIPING_THRESHOLD_SECONDS = 30;
    public static final long EXTENSION_SECONDS = 60;

    private String auctionId;
    private Item item;
    private Seller seller;
    private double currentPrice;
    private AuctionStatus status;
    private boolean paymentSettled;
    private List<Bid> bidHistory;
    private List<AutoBidConfig> autoBidConfigs;
    
    private final long startTime;
    private long endTime;

    private transient ReentrantLock lock = new ReentrantLock();

    public Auction(String auctionId, Item item, Seller seller) {
        this(auctionId, item, seller, System.currentTimeMillis(), Long.MAX_VALUE);
    }

    public Auction(String auctionId, Item item, Seller seller, long startTime, long endTime) {
        if (auctionId == null || auctionId.trim().isEmpty()) {
            throw new IllegalArgumentException("Auction ID is required");
        }
        if (item == null || seller == null) {
            throw new IllegalArgumentException("Item and seller are required");
        }
        if (!Double.isFinite(item.getStartingPrice()) || item.getStartingPrice() <= 0) {
            throw new IllegalArgumentException("Starting price must be a positive finite number");
        }
        if (startTime > endTime) {
            throw new IllegalArgumentException("Start time cannot be after end time");
        }

        this.auctionId = auctionId;
        this.item = item;
        this.seller = seller;
        this.currentPrice = item.getStartingPrice();
        this.status = AuctionStatus.OPEN;
        this.bidHistory = new ArrayList<>();
        this.autoBidConfigs = new ArrayList<>();
        this.startTime = startTime;
        this.endTime = endTime;
    }

    private void readObject(ObjectInputStream in) throws IOException, ClassNotFoundException {
        in.defaultReadObject();
        this.lock = new ReentrantLock();
        this.observers = new java.util.concurrent.CopyOnWriteArrayList<>();
        if (autoBidConfigs == null) {
            autoBidConfigs = new ArrayList<>();
        }
        if (status == AuctionStatus.PAID) {
            paymentSettled = true;
        }
    }

    private void writeObject(ObjectOutputStream out) throws IOException {
        lock.lock();
        try {
            out.defaultWriteObject();
        } finally {
            lock.unlock();
        }
    }

    public boolean placeBid(Bid newBid) throws InvalidBidException, AuctionClosedException{
        lock.lock();
        try {
            long currentTime = System.currentTimeMillis();
            if (status != AuctionStatus.RUNNING
                    || currentTime < startTime
                    || currentTime >= endTime) {
                throw new AuctionClosedException("Phiên đấu giá đã đóng hoặc chưa bắt đầu.");
            }

            if (newBid == null || newBid.getBidder() == null || !newBid.getBidder().isActive()) {
                throw new InvalidBidException("Bid không hợp lệ hoặc người đấu giá không hoạt động.");
            }

            if (isSeller(newBid)) {
                throw new InvalidBidException("Người bán không thể tự đặt giá sản phẩm của mình.");
            }

            if (newBid.getAmount() > newBid.getBidder().getBalance()) {
                throw new InvalidBidException("Số dư ví không đủ để đặt mức giá này.");
            }

            if (!Double.isFinite(newBid.getAmount()) || newBid.getAmount() <= 0) {
                throw new InvalidBidException("Bid amount must be a positive finite number.");
            }

            if (newBid.getAmount() <= currentPrice) {
                throw new InvalidBidException(("Giá đặt (" + newBid.getAmount() + ") phải lớn hơn giá hiện tại (" + currentPrice + ")."));
            }

            currentPrice = newBid.getAmount();
            bidHistory.add(newBid);
            notifyObservers(this, newBid);
            return true;
        } finally {
            lock.unlock();
        }
    }

    public void checkTimeAndUpdateStatus(long currentTime) {
        lock.lock();
        try {
            if (status == AuctionStatus.OPEN && currentTime >= startTime) {
                status = AuctionStatus.RUNNING;
                notifyObservers(this, null);
            }

            if (status == AuctionStatus.RUNNING && currentTime >= endTime) {
                status = AuctionStatus.FINISHED;
                notifyObservers(this, null);
            }
        } finally {
            lock.unlock();
        }
    }

    public boolean setStatus(AuctionStatus newStatus) {
        return setStatus(newStatus, true);
    }

    /** Changes status without publishing until the caller commits its persistence work. */
    public boolean setStatus(AuctionStatus newStatus, boolean publishUpdate) {
        lock.lock();
        try {
            boolean allowed =
                    (status == AuctionStatus.OPEN
                            && (newStatus == AuctionStatus.RUNNING || newStatus == AuctionStatus.CANCELED))
                    || (status == AuctionStatus.RUNNING
                            && (newStatus == AuctionStatus.FINISHED || newStatus == AuctionStatus.CANCELED))
                    || (status == AuctionStatus.FINISHED
                            && (newStatus == AuctionStatus.PAID
                            || newStatus == AuctionStatus.CANCELED));

            if (allowed) {
                status = newStatus;
                if (newStatus == AuctionStatus.PAID) {
                    paymentSettled = true;
                }
                if (publishUpdate) {
                    notifyObservers(this, null);
                }
            }
            return allowed;
        } finally {
            lock.unlock();
        }
    }

    /** Restores FINISHED after a wallet transfer could not be persisted. */
    public boolean rollbackPaidStatus() {
        lock.lock();
        try {
            if (status != AuctionStatus.PAID) {
                return false;
            }
            status = AuctionStatus.FINISHED;
            notifyObservers(this, null);
            return true;
        } finally {
            lock.unlock();
        }
    }

    /** Reverts the payment marker when its wallet transfer could not be persisted. */
    public boolean rollbackPaymentSettlement() {
        lock.lock();
        try {
            if (status != AuctionStatus.FINISHED || !paymentSettled) {
                return false;
            }
            paymentSettled = false;
            notifyObservers(this, null);
            return true;
        } finally {
            lock.unlock();
        }
    }

    public boolean isPaymentSettled() {
        lock.lock();
        try {
            return paymentSettled;
        } finally {
            lock.unlock();
        }
    }

    public String getAuctionId() {
        return auctionId;
    }

    public void setAuctionId(String auctionId) {
        this.auctionId = auctionId;
    }

    public Item getItem() {
        return item;
    }

    public void setItem(Item item) {
        this.item = item;
    }

    public Seller getSeller() {
        return seller;
    }

    public void setSeller(Seller seller) {
        this.seller = seller;
    }

    public double getCurrentPrice() {
        lock.lock();
        try {
            return currentPrice;
        } finally {
            lock.unlock();
        }
    }

    public void setCurrentPrice(double currentPrice) {
        if (!Double.isFinite(currentPrice) || currentPrice <= 0) {
            throw new IllegalArgumentException("Current price must be a positive finite number");
        }
        lock.lock();
        try {
            this.currentPrice = currentPrice;
        } finally {
            lock.unlock();
        }
    }

    public AuctionStatus getStatus() {
        lock.lock();
        try {
            return status;
        } finally {
            lock.unlock();
        }
    }

    public List<Bid> getBidHistory() {
        lock.lock();
        try {
            return new ArrayList<>(bidHistory);
        } finally {
            lock.unlock();
        }
    }

    /** Adds or replaces one automatic bidding configuration for a bidder. */
    public void registerAutoBid(AutoBidConfig config) {
        Objects.requireNonNull(config, "config cannot be null");
        lock.lock();
        try {
            autoBidConfigs.removeIf(existing -> sameUser(
                    existing.getBidder(), config.getBidder()));
            autoBidConfigs.add(config);
        } finally {
            lock.unlock();
        }
    }

    public List<AutoBidConfig> getAutoBidConfigs() {
        lock.lock();
        try {
            return new ArrayList<>(autoBidConfigs);
        } finally {
            lock.unlock();
        }
    }

    /** Reconnects deserialized auction references to the manager's canonical user objects. */
    public void rebindUsers(Map<String, User> usersById) {
        lock.lock();
        try {
            User canonicalSeller = seller == null ? null : usersById.get(seller.getUserId());
            if (canonicalSeller instanceof Seller) {
                seller = (Seller) canonicalSeller;
            }
            for (Bid bid : bidHistory) {
                if (bid.getBidder() != null) {
                    User canonicalBidder = usersById.get(bid.getBidder().getUserId());
                    if (canonicalBidder instanceof Bidder) {
                        bid.setBidder((Bidder) canonicalBidder);
                    }
                }
            }
            List<AutoBidConfig> reboundConfigs = new ArrayList<>();
            for (AutoBidConfig config : autoBidConfigs) {
                User canonicalBidder = config.getBidder() == null
                        ? null : usersById.get(config.getBidder().getUserId());
                if (canonicalBidder instanceof Bidder) {
                    reboundConfigs.add(new AutoBidConfig((Bidder) canonicalBidder,
                            config.getMaxBid(), config.getIncrement(), config.getRegisteredAt()));
                } else {
                    reboundConfigs.add(config);
                }
            }
            autoBidConfigs = reboundConfigs;
        } finally {
            lock.unlock();
        }
    }

    public void setBidHistory(List<Bid> bidHistory) {
        lock.lock();
        try {
            if (bidHistory == null) {
                this.bidHistory = new ArrayList<>();
            } else {
                this.bidHistory = new ArrayList<>(bidHistory);
            }
        } finally {
            lock.unlock();
        }
    }

    public long getStartTime() {
        return startTime;
    }

    public long getEndTime() {
        lock.lock();
        try {
            return endTime;
        } finally {
            lock.unlock();
        }
    }

    /** Extends the auction when a bid arrives within the anti-sniping window. */
    public boolean extendEndTimeIfNeeded(LocalDateTime bidTime) {
        if (bidTime == null) return false;
        lock.lock();
        try {
            LocalDateTime currentEndTime = LocalDateTime.ofInstant(
                    java.time.Instant.ofEpochMilli(endTime), ZoneId.systemDefault());
            long secondsRemaining = Duration.between(bidTime, currentEndTime).getSeconds();
            if (secondsRemaining < 0 || secondsRemaining > ANTI_SNIPING_THRESHOLD_SECONDS) {
                return false;
            }
            endTime += EXTENSION_SECONDS * 1_000L;
            return true;
        } finally {
            lock.unlock();
        }
    }

    private boolean isSeller(Bid bid) {
        return bid != null && isSeller(bid.getBidder());
    }

    /** Returns whether a bidder owns this auction. */
    public boolean isSeller(Bidder bidder) {
        return seller != null && bidder != null && sameUser(seller, bidder);
    }

    private boolean sameUser(User first, User second) {
        if (first == null || second == null) {
            return false;
        }
        String firstId = first.getUserId();
        String secondId = second.getUserId();
        if (firstId != null && secondId != null && Objects.equals(firstId, secondId)) {
            return true;
        }

        String firstName = first.getUserName();
        String secondName = second.getUserName();
        return firstName != null && secondName != null && Objects.equals(firstName, secondName);
    }
}
