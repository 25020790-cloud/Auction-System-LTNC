package client.login;

import client.auction.AuctionListController;
import client.service.AuctionClientService;
import client.service.AuthService;
import ddc.server.network.Response;
import ddc.server.network.UserView;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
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
    private final AuctionClientService auctionClientService = new AuctionClientService();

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

        loginButton.setDisable(true);
        Thread loginThread = new Thread(() -> {
            try {
                auctionClientService.connect();
                Response response = auctionClientService.login(username, password);

                if (!response.isSuccess()) {
                    auctionClientService.disconnect();
                    showLoginError(response.getMessage());
                    return;
                }

                UserView currentUser = (UserView) response.getData();
                Platform.runLater(() -> openAuctionScreen(currentUser));
            } catch (IOException | ClassNotFoundException exception) {
                auctionClientService.disconnect();
                showLoginError("Không thể đăng nhập vào Server: " + exception.getMessage());
            }
        }, "login-request");
        loginThread.setDaemon(true);
        loginThread.start();
    }

    private void openAuctionScreen(UserView currentUser) {
        try {
            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource("/client/views/auction/auction-view.fxml"));
            Parent root = loader.load();
            AuctionListController controller = loader.getController();
            controller.setCurrentUser(currentUser);
            controller.setAuctionClientService(auctionClientService);

            Stage stage = (Stage) loginButton.getScene().getWindow();
            stage.setScene(new Scene(root));
            stage.setTitle("Auction System");
            stage.setMaximized(true);
        } catch (IOException exception) {
            auctionClientService.disconnect();
            showLoginError("Không thể mở màn hình đấu giá: " + exception.getMessage());
        }
    }

    private void showLoginError(String message) {
        Platform.runLater(() -> {
            loginButton.setDisable(false);
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("Đăng nhập thất bại");
            alert.setHeaderText(null);
            alert.setContentText(message);
            alert.showAndWait();
        });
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
