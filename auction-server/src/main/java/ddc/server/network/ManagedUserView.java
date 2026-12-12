package ddc.server.network;

import ddc.server.model.user.User;

import java.io.Serializable;

/** User fields needed by the administrator screen, without credentials or wallet data. */
public final class ManagedUserView implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String userId;
    private final String userName;
    private final String email;
    private final String role;
    private final boolean active;

    private ManagedUserView(User user) {
        userId = user.getUserId();
        userName = user.getUserName();
        email = user.getEmail();
        role = user.getClass().getSimpleName();
        active = user.isActive();
    }

    public static ManagedUserView from(User user) {
        if (user == null) {
            throw new IllegalArgumentException("User cannot be null");
        }
        return new ManagedUserView(user);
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
}
