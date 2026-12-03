package client.login;

import client.service.AuthService;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.layout.StackPane;
import javafx.scene.image.ImageView;
import javafx.scene.Scene;
import javafx.stage.Stage;
import java.io.IOException;

public class LoginController {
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

    //Đối tượng xử lý xác thực
    private final AuthService authService = new AuthService();

    @FXML
    public void initialize() {
        loginLeft.prefWidthProperty().bind(loginRoot.widthProperty().multiply(0.48));
        loginImage.fitWidthProperty().bind(loginRight.widthProperty().multiply(0.88));
        loginImage.fitHeightProperty().bind(loginRight.heightProperty().multiply(0.86));
    }

    @FXML
    private void handleLogin() {
        String username = emailField.getText();
        String password = passwordField.getText();

        String errorMessage = authService.validateLoginInput(username, password);

        if (errorMessage != null) {
            Alert alert = new Alert(Alert.AlertType.WARNING);
            alert.setTitle("Thông báo");
            alert.setHeaderText(null);
            alert.setContentText(errorMessage);
            alert.showAndWait();

            return;
        }

        //Lưu lựa chọn ghi nhớ đăng nhập
        System.out.println("Username: " + username);
        System.out.println("Password: " + password);
        System.out.println("Ghi nhớ đăng nhập: " + rememberCheckBox.isSelected());

        Stage stage = (Stage) loginButton.getScene().getWindow();

        try {
            // Tải giao diện đấu giá
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/client/views/auction/auction-view.fxml"));

            Scene scene = new Scene(loader.load());

            // Chuyển sang màn hình đấu giá
            stage.setScene(scene);
            stage.setTitle("Auction System");
            stage.setMaximized(true);

        } catch (IOException e) {
            e.printStackTrace();

            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("Lỗi");
            alert.setHeaderText("Không thể mở màn hình đấu giá");
            alert.setContentText(e.getMessage());
            alert.showAndWait();
        }
    }

    @FXML
    private void handleOpenRegister() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/client/views/register/register-view.fxml"));

            Scene scene = new Scene(loader.load());

            Stage stage = (Stage) loginButton.getScene().getWindow();
            stage.setScene(scene);
            stage.setTitle("Auction - Đăng ký");

        } catch (IOException e) {
            e.printStackTrace();

            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("Lỗi");
            alert.setHeaderText("Không thể mở màn hình đăng ký");
            alert.setContentText(e.getMessage());
            alert.showAndWait();
        }
    }
}
