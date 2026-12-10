package client.register;

import client.service.AuctionClientService;
import ddc.server.model.user.Bidder;
import ddc.server.model.user.Seller;
import ddc.server.model.user.User;
import ddc.server.network.Response;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.stage.Stage;

import java.io.IOException;
import java.util.UUID;

public class RegisterController {

    @FXML
    private TextField usernameField;

    @FXML
    private TextField emailField;

    @FXML
    private PasswordField passwordField;

    @FXML
    private PasswordField confirmPasswordField;

    @FXML
    private RadioButton bidderRadio;

    @FXML
    private RadioButton sellerRadio;

    @FXML
    private ToggleGroup userTypeGroup;

    private final AuctionClientService service = new AuctionClientService();

    @FXML
    public void initialize() {
        bidderRadio.setSelected(true);
    }

    @FXML
    private void handleRegister() {

        String username = usernameField.getText().trim();
        String email = emailField.getText().trim();
        String password = passwordField.getText();
        String confirmPassword = confirmPasswordField.getText();

        // Kiểm tra dữ liệu
        if (username.isEmpty() || email.isEmpty()
                || password.isEmpty() || confirmPassword.isEmpty()) {

            showAlert(Alert.AlertType.WARNING,
                    "Vui lòng nhập đầy đủ thông tin.");

            return;
        }

        if (!email.matches("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+$")) {
            showAlert(Alert.AlertType.WARNING,
                    "Email không hợp lệ.");
            return;
        }

        if (password.length() < 6) {
            showAlert(Alert.AlertType.WARNING,
                    "Mật khẩu phải có ít nhất 6 ký tự.");
            return;
        }

        if (!password.equals(confirmPassword)) {
            showAlert(Alert.AlertType.WARNING,
                    "Mật khẩu xác nhận không khớp.");
            return;
        }

        // Tạo tài khoản
        String userId = UUID.randomUUID().toString();

        User user;

        if (bidderRadio.isSelected()) {
            user = new Bidder(userId, username, password, email, 0);
        } else {
            user = new Seller(userId, username, password, email);
        }

        // Gửi yêu cầu đăng ký đến Server
        new Thread(() -> {

            try {
                service.connect();

                Response response = service.register(user);

                Platform.runLater(() -> {

                    if (response.isSuccess()) {
                        showAlert(Alert.AlertType.INFORMATION, "Đăng ký thành công! Bạn có thể đăng nhập.");
                        clearFields();
                    } else {
                        showAlert(Alert.AlertType.ERROR, response.getMessage());
                    }
                });

            } catch (IOException | ClassNotFoundException e) {
                Platform.runLater(() -> showAlert(Alert.AlertType.ERROR, "Không thể kết nối Server: " + e.getMessage()));
            } finally {
                service.disconnect();
            }

        }).start();
    }

    private void clearFields() {
        usernameField.clear();
        emailField.clear();
        passwordField.clear();
        confirmPasswordField.clear();
        bidderRadio.setSelected(true);
    }

    private void showAlert(Alert.AlertType type, String message) {
        Alert alert = new Alert(type);
        alert.setTitle("Thông báo");
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    @FXML
    private void handleBackToLogin() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/client/views/login/login-view.fxml"));

            Scene scene = new Scene(loader.load());

            Stage stage = (Stage) usernameField.getScene().getWindow();
            stage.setScene(scene);
            stage.setTitle("Auction - Đăng nhập");

        } catch (IOException e) {
            e.printStackTrace();

            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("Lỗi");
            alert.setHeaderText("Không thể mở màn hình đăng nhập");
            alert.setContentText(e.getMessage());
            alert.showAndWait();
        }
    }
}
