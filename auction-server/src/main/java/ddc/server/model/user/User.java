package ddc.server.model.user;

import ddc.server.util.PasswordUtils;

import java.io.Serializable;

public abstract class User implements Serializable {
    private static final long serialVersionUID = 1L;
    public static final double INITIAL_WALLET_BALANCE = 100_000_000.0;
    protected String userId;
    protected String userName;
    /** Raw password is transient and is never written to storage or network responses. */
    protected transient String password;
    private String passwordHash;
    private String passwordSalt;
    protected String email;
    protected volatile boolean active = true;

    public User(String userId, String userName, String password, String email) {
        this.userId = userId;
        this.userName = userName;
        this.email = email;
        setPassword(password);
    }

    // Các hàm Getters và Setters (Thể hiện tính Đóng gói - Encapsulation)
    public String getUserId() {
        return userId;
    }
    public void setUserId(String userId) {
        this.userId = userId;
    }

    public String getUserName() {
        return userName;
    }
    public void setUserName(String userName) {
        this.userName = userName;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        if (password == null || password.isEmpty()) {
            throw new IllegalArgumentException("Password is required");
        }
        this.passwordSalt = PasswordUtils.createSalt();
        this.passwordHash = PasswordUtils.hash(password, passwordSalt);
        // Kept only for compatibility with the existing model API. The field is transient,
        // so it is not written to data files or sent through ObjectOutputStream.
        this.password = password;
    }

    public boolean matchesPassword(String password) {
        return PasswordUtils.matches(password, passwordSalt, passwordHash);
    }

    public String getEmail() {
        return email;
    }
    public void setEmail(String email) {
        this.email = email;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }
}
