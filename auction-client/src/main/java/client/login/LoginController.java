package client.login;

import client.admin.AdminController;
import client.auction.AuctionListController;
import client.service.AuthService;
import client.service.AuctionClientService;

import ddc.server.network.UserView;
import ddc.server.network.Response;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.layout.StackPane;
import javafx.scene.image.ImageView;
import javafx.stage.Stage;
import java.io.IOException;
import java.util.prefs.Preferences;

public class LoginController {
    private static final String REMEMBERED_USERNAME_KEY = "remembered-username";

    @FXML
    private TextField emailField;

    @FXML
    private PasswordField passwordField;

    @FXML
    private CheckBox rememberCheckBox;

    @FXML
    private HBox loginRoot;

    @FXML
    private VBox loginLeft;

    @FXML
    private StackPane loginRight;

    @FXML
    private ImageView loginImage;

    @FXML
    private Button loginButton;

    private final AuthService authService = new AuthService();

    @FXML
    public void initialize() {
        String rememberedUsername = loginPreferences().get(REMEMBERED_USERNAME_KEY, "");
        if (!rememberedUsername.isBlank()) {
            emailField.setText(rememberedUsername);
            rememberCheckBox.setSelected(true);
        }
        loginLeft.prefWidthProperty().bind(loginRoot.widthProperty().multiply(0.48));
        loginImage.fitWidthProperty().bind(loginRight.widthProperty().multiply(0.88));
        loginImage.fitHeightProperty().bind(loginRight.heightProperty().multiply(0.86));
    }

    @FXML
    private void handleLogin() {
        String username = emailField.getText();
        String password = passwordField.getText();

        // Kiểm tra dữ liệu đầu vào
        String errorMessage = authService.validateLoginInput(username, password);

        if (errorMessage != null) {
            showAlert(
                    Alert.AlertType.WARNING,
                    "Thông báo",
                    errorMessage
            );
            return;
        }

        // Vô hiệu hóa nút trong khi đăng nhập
        loginButton.setDisable(true);
        boolean rememberUsername = rememberCheckBox.isSelected();
        if (!rememberUsername) {
            loginPreferences().remove(REMEMBERED_USERNAME_KEY);
        }

        // Xử lý giao tiếp mạng trên luồng nền
        Thread loginThread = new Thread(() -> {

            AuctionClientService service = new AuctionClientService();

            try {

                // Bước 1: Kết nối Server
                service.connect();

                // Bước 2: Gửi yêu cầu đăng nhập
                Response response = service.login(username, password);

                // Bước 3: Kiểm tra kết quả
                if (response == null || !response.isSuccess()) {

                    service.disconnect();

                    String message = response == null
                            ? "Không nhận được phản hồi từ Server."
                            : response.getMessage();

                    Platform.runLater(() -> {
                        loginButton.setDisable(false);

                        showAlert(
                                Alert.AlertType.ERROR,
                                "Đăng nhập thất bại",
                                message
                        );
                    });

                    return;
                }

                // Lấy thông tin User do Server trả về
                if (!(response.getData() instanceof UserView)) {
                    service.disconnect();

                    Platform.runLater(() -> {
                        loginButton.setDisable(false);

                        showAlert(
                                Alert.AlertType.ERROR,
                                "Lỗi",
                                "Dữ liệu người dùng từ Server không hợp lệ."
                        );
                    });

                    return;
                }

                UserView authenticatedUser = (UserView) response.getData();
                if (rememberUsername) {
                    loginPreferences().put(REMEMBERED_USERNAME_KEY, username.trim());
                } else {
                    loginPreferences().remove(REMEMBERED_USERNAME_KEY);
                }

                // Mở màn hình chính trên JavaFX Thread
                Platform.runLater(() ->
                        openAuctionScreen(service, authenticatedUser)
                );

            } catch (Exception e) {

                service.disconnect();

                Platform.runLater(() -> {
                    loginButton.setDisable(false);

                    showAlert(
                            Alert.AlertType.ERROR,
                            "Lỗi kết nối",
                            "Không thể đăng nhập: " + e.getMessage()
                    );
                });
            }

        }, "Login-Thread");

        loginThread.setDaemon(true);
        loginThread.start();
    }

    // Mở màn hình danh sách phiên đấu giá
    private void openAuctionScreen(
            AuctionClientService service,
            UserView authenticatedUser) {

        if ("Admin".equals(authenticatedUser.getRole())) {
            openAdminScreen(service, authenticatedUser);
            return;
        }

        try {

            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource(
                            "/client/views/auction/auction-view.fxml"
                    )
            );

            Parent root = loader.load();

            // Lấy Controller màn hình danh sách
            AuctionListController controller =
                    loader.getController();

            // Truyền kết nối và User đã xác thực
            controller.setSession(service, authenticatedUser);

            Scene scene = new Scene(root);

            Stage stage = (Stage) loginButton.getScene().getWindow();

            stage.setMaximized(false);
            stage.setScene(scene);
            stage.setTitle("Auction System");
            stage.sizeToScene();
            Platform.runLater(() -> stage.setMaximized(true));

        } catch (IOException | RuntimeException e) {

            service.disconnect();

            loginButton.setDisable(false);

            showAlert(
                    Alert.AlertType.ERROR,
                    "Lỗi",
                    "Không thể mở màn hình đấu giá: " + e.getMessage()
            );
        }
    }

    private void openAdminScreen(
            AuctionClientService service,
            UserView authenticatedUser) {
        try {
            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource("/client/views/admin/admin-view.fxml"));
            Parent root = loader.load();
            AdminController controller = loader.getController();
            controller.setSession(service, authenticatedUser);

            Stage stage = (Stage) loginButton.getScene().getWindow();
            stage.setMaximized(false);
            stage.setScene(new Scene(root));
            stage.setTitle("Auction - Quản lý người dùng");
            stage.sizeToScene();
            Platform.runLater(() -> stage.setMaximized(true));
        } catch (IOException | RuntimeException exception) {
            service.disconnect();
            loginButton.setDisable(false);
            showAlert(Alert.AlertType.ERROR, "Lỗi",
                    "Không thể mở màn hình Admin: " + exception.getMessage());
        }
    }

    @FXML
    private void handleOpenRegister() {

        try {

            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource("/client/views/register/register-view.fxml"
                    )
            );

            Scene scene = new Scene(loader.load());

            Stage stage = (Stage) loginButton.getScene().getWindow();

            stage.setScene(scene);
            stage.setTitle("Auction - Đăng ký");

        } catch (IOException e) {

            showAlert(
                    Alert.AlertType.ERROR,
                    "Lỗi",
                    "Không thể mở màn hình đăng ký: " + e.getMessage()
            );
        }
    }

    @FXML
    private void handleForgotPassword() {
        showAlert(
                Alert.AlertType.INFORMATION,
                "Quên mật khẩu",
                "Ứng dụng chưa có quy trình xác minh email để đặt lại mật khẩu. "
                        + "Vui lòng liên hệ người quản lý hệ thống để được hỗ trợ."
        );
    }

    private Preferences loginPreferences() {
        return Preferences.userNodeForPackage(LoginController.class);
    }

    private void showAlert(
            Alert.AlertType type,
            String title,
            String message) {

        Alert alert = new Alert(type);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }
}
