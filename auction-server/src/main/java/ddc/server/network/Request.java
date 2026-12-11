package ddc.server.network;

import java.io.Serializable;

public class Request implements Serializable {
    private static final long serialVersionUID = 1L;

    /** Actions supported by the server's request dispatcher. */
    public enum Action {
        LOGIN,
        REGISTER,
        GET_ALL_AUCTIONS,
        CREATE_AUCTION,
        UPDATE_AUCTION,
        DELETE_AUCTION,
        PLACE_BID,
        REGISTER_AUTO_BID,
        GET_ALL_USERS,
        SET_USER_ACTIVE
    }

    /** Payload used for a LOGIN request. */
    public static final class Credentials implements Serializable {
        private static final long serialVersionUID = 1L;

        private final String username;
        private final String password;

        public Credentials(String username, String password) {
            this.username = username;
            this.password = password;
        }

        public String getUsername() {
            return username;
        }

        public String getPassword() {
            return password;
        }
    }

    /** Payload used for a PLACE_BID request after the connection has logged in. */
    public static final class BidSubmission implements Serializable {
        private static final long serialVersionUID = 1L;

        private final String auctionId;
        private final double amount;

        public BidSubmission(String auctionId, double amount) {
            this.auctionId = auctionId;
            this.amount = amount;
        }

        public String getAuctionId() {
            return auctionId;
        }

        public double getAmount() {
            return amount;
        }
    }

    /** Payload used to register an automatic bid after the connection has logged in. */
    public static final class AutoBidSubmission implements Serializable {
        private static final long serialVersionUID = 1L;

        private final String auctionId;
        private final double maxBid;
        private final double increment;

        public AutoBidSubmission(String auctionId, double maxBid, double increment) {
            this.auctionId = auctionId;
            this.maxBid = maxBid;
            this.increment = increment;
        }

        public String getAuctionId() {
            return auctionId;
        }

        public double getMaxBid() {
            return maxBid;
        }

        public double getIncrement() {
            return increment;
        }
    }

    /** Payload used by an administrator to enable or disable a user account. */
    public static final class UserStatusSubmission implements Serializable {
        private static final long serialVersionUID = 1L;

        private final String userId;
        private final boolean active;

        public UserStatusSubmission(String userId, boolean active) {
            this.userId = userId;
            this.active = active;
        }

        public String getUserId() {
            return userId;
        }

        public boolean isActive() {
            return active;
        }
    }

    private Action action;
    private Object payload;

    public Request(Action action, Object payload) {
        this.action = action;
        this.payload = payload;
    }

    public Action getAction() {
        return action;
    }

    public void setAction(Action action) {
        this.action = action;
    }

    public Object getPayload() {
        return payload;
    }

    public void setPayload(Object payload) {
        this.payload = payload;
    }
}
