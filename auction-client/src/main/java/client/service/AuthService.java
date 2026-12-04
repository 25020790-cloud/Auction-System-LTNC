package client.service;

public class AuthService {
    public String validateLoginInput(String email, String password) {

        if ((email == null || email.trim().isEmpty()) && (password == null || password.isEmpty())) {
            return "Vui lòng điền email và mật khẩu";
        }

        if (email == null || email.trim().isEmpty()) {
            return "Vui lòng điền email";
        }

        if (password == null || password.trim().isEmpty()) {
            return "Vui lòng điền mật khẩu";
        }

        return null;
    }
}
