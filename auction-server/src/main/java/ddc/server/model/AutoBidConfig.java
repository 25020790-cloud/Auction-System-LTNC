package ddc.server.model;

import ddc.server.model.user.Bidder;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.Objects;

/** Configuration for the maximum amount a bidder will offer automatically. */
public class AutoBidConfig implements Serializable {
    private static final long serialVersionUID = 1L;

    private final Bidder bidder;
    private final double maxBid;
    private final double increment;
    private final LocalDateTime registeredAt;

    public AutoBidConfig(Bidder bidder, double maxBid, double increment,
            LocalDateTime registeredAt) {
        if (bidder == null || !bidder.isActive()) {
            throw new IllegalArgumentException("An active bidder is required");
        }
        if (!Double.isFinite(maxBid) || maxBid <= 0) {
            throw new IllegalArgumentException("Maximum bid must be a positive finite number");
        }
        if (!Double.isFinite(increment) || increment <= 0) {
            throw new IllegalArgumentException("Bid increment must be a positive finite number");
        }

        this.bidder = bidder;
        this.maxBid = maxBid;
        this.increment = increment;
        this.registeredAt = Objects.requireNonNull(registeredAt, "registeredAt cannot be null");
    }

    public Bidder getBidder() {
        return bidder;
    }

    public double getMaxBid() {
        return maxBid;
    }

    public double getIncrement() {
        return increment;
    }

    public LocalDateTime getRegisteredAt() {
        return registeredAt;
    }
}
