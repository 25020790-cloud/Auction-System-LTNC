package ddc.server.model.user;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.util.ArrayList;
import java.util.List;

public class Seller extends User {
    private static final long serialVersionUID = 1L;

    // Thuoc tinh dac thu cua nguoi ban: danh sach cac san pham dang ban
    private List<String> postedItemIds;
    private double balance;

    public Seller(String userId, String userName, String password, String email) {
        super(userId, userName, password, email);
        this.postedItemIds = new ArrayList<>();
        this.balance = INITIAL_WALLET_BALANCE;
    }

    /** Fills the wallet introduced after the original user data files were created. */
    @SuppressWarnings("unchecked")
    private void readObject(ObjectInputStream input) throws IOException, ClassNotFoundException {
        ObjectInputStream.GetField fields = input.readFields();
        postedItemIds = (List<String>) fields.get("postedItemIds", null);
        balance = fields.defaulted("balance")
                ? INITIAL_WALLET_BALANCE
                : fields.get("balance", INITIAL_WALLET_BALANCE);
        if (postedItemIds == null) {
            postedItemIds = new ArrayList<>();
        }
    }

    // getters and setters for postedItemIds
    public List<String> getPostedItemIds() {
        return postedItemIds;
    }
    public void setPostedItemIds(List<String> postedItemIds) {
        this.postedItemIds = postedItemIds;
    }

    public double getBalance() {
        return balance;
    }

    public void setBalance(double balance) {
        if (!Double.isFinite(balance) || balance < 0) {
            throw new IllegalArgumentException("Wallet balance must be a non-negative finite number");
        }
        this.balance = balance;
    }

    public void addBalance(double amount) {
        if (amount > 0) {
            setBalance(balance + amount);
        }
    }

    public boolean withdraw(double amount) {
        if (!Double.isFinite(amount) || amount <= 0 || amount > balance) {
            return false;
        }
        balance -= amount;
        return true;
    }

    // ham tien ich : them mot ma san pham moi vao danh sach cac san pham dang ban
    public void addPostedItemId(String itemId) {
        if (itemId != null && !itemId.isEmpty()) {
            this.postedItemIds.add(itemId);
        }
    }
}
