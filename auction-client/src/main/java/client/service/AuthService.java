package client.service;

public class AuthService {
    public String validateLoginInput(String username, String password) {

        if ((username == null || username.trim().isEmpty()) && (password == null || password.isEmpty())) {
            return "Vui lòng điền tên đăng nhập và mật khẩu";
        }

        if (username == null || username.trim().isEmpty()) {
            return "Vui lòng điền tên đăng nhập";
        }

        if (password == null || password.trim().isEmpty()) {
            return "Vui lòng điền mật khẩu";
        }

        return null;
    }
}
