package ddc.server.model.user;

public class Bidder extends User {
    private static final long serialVersionUID = 1L;

    private double balance; // thuoc tinh dac thu ring cua nguoi mua : so du tkhoan
    
    public Bidder(String userId, String userName, String password, String email, double balance) {
        super(userId, userName, password, email);
        setBalance(balance);
    }

    public Bidder(String userId, String userName, String password, String email) {
        this(userId, userName, password, email, INITIAL_WALLET_BALANCE);
    }

    // getters and setters for balance
    public double getBalance() {
        return balance;
    }
    public void setBalance(double balance) {
        if (!Double.isFinite(balance) || balance < 0) {
            throw new IllegalArgumentException("Wallet balance must be a non-negative finite number");
        }
        this.balance = balance;
    }

    // ham nap them tien vao tai khoan
    public void addBalance(double amount){
        if (amount > 0) {
            setBalance(this.balance + amount);
        }
    }

    public boolean withdraw(double amount) {
        if (!Double.isFinite(amount) || amount <= 0 || amount > balance) {
            return false;
        }
        balance -= amount;
        return true;
    }
}
