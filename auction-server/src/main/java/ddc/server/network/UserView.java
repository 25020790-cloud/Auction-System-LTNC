package ddc.server.network;

import ddc.server.model.user.Bidder;
import ddc.server.model.user.Seller;
import ddc.server.model.user.User;

import java.io.Serializable;

/** Safe user information sent to a client after login. */
public final class UserView implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String userId;
    private final String userName;
    private final String email;
    private final String role;
    private final boolean active;
    private final Double walletBalance;

    private UserView(User user) {
        this.userId = user.getUserId();
        this.userName = user.getUserName();
        this.email = user.getEmail();
        this.role = user.getClass().getSimpleName();
        this.active = user.isActive();
        if (user instanceof Bidder) {
            walletBalance = ((Bidder) user).getBalance();
        } else if (user instanceof Seller) {
            walletBalance = ((Seller) user).getBalance();
        } else {
            walletBalance = null;
        }
    }

    public static UserView from(User user) {
        if (user == null) {
            throw new IllegalArgumentException("User cannot be null");
        }
        return new UserView(user);
    }

    public String getUserId() {
        return userId;
    }

    public String getUserName() {
        return userName;
    }

    public String getEmail() {
        return email;
    }

    public String getRole() {
        return role;
    }

    public boolean isActive() {
        return active;
    }

    /** Returns the authenticated user's wallet, or null for roles without a wallet. */
    public Double getWalletBalance() {
        return walletBalance;
    }
}
