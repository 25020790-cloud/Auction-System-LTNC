package client.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AuthServiceTest {

    private final AuthService authService = new AuthService();

    @Test
    void validatesRequiredLoginFields() {
        assertEquals("Vui lòng điền tên đăng nhập và mật khẩu",
                authService.validateLoginInput("", ""));
        assertEquals("Vui lòng điền tên đăng nhập",
                authService.validateLoginInput("", "password"));
        assertEquals("Vui lòng điền mật khẩu",
                authService.validateLoginInput("username", ""));
        assertNull(authService.validateLoginInput("username", "password"));
    }
}
