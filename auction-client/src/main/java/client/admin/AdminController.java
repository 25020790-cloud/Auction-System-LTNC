package client.admin;

import client.service.AuctionClientService;
import ddc.server.network.ManagedUserView;
import ddc.server.network.Response;
import ddc.server.network.UserView;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.stage.Stage;

import java.io.IOException;
import java.util.List;

/** Controller for the minimal administrator account-management screen. */
public class AdminController {
    @FXML private Label administratorLabel;
    @FXML private Label messageLabel;
    @FXML private Button refreshButton;
    @FXML private TableView<ManagedUserView> userTable;
    @FXML private TableColumn<ManagedUserView, String> userNameColumn;
    @FXML private TableColumn<ManagedUserView, String> emailColumn;
    @FXML private TableColumn<ManagedUserView, String> roleColumn;
    @FXML private TableColumn<ManagedUserView, String> statusColumn;
    @FXML private TableColumn<ManagedUserView, ManagedUserView> actionColumn;

    private AuctionClientService auctionClientService;
    private UserView authenticatedUser;

    @FXML
    public void initialize() {
        userNameColumn.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(cell.getValue().getUserName()));
        emailColumn.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(cell.getValue().getEmail()));
        roleColumn.setCellValueFactory(cell ->
                new ReadOnlyStringWrapper(cell.getValue().getRole()));
        statusColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                cell.getValue().isActive() ? "Đang hoạt động" : "Đã khóa"));
        actionColumn.setCellValueFactory(cell ->
                new ReadOnlyObjectWrapper<>(cell.getValue()));
        actionColumn.setCellFactory(column -> new TableCell<>() {
            private final Button statusButton = new Button();

            {
                statusButton.setOnAction(event -> {
                    ManagedUserView selectedUser = getItem();
                    if (selectedUser != null) {
                        updateUserStatus(selectedUser, statusButton);
                    }
                });
            }

            @Override
            protected void updateItem(ManagedUserView user, boolean empty) {
                super.updateItem(user, empty);
                if (empty || user == null) {
                    setGraphic(null);
                    return;
                }
                boolean ownAccount = authenticatedUser != null
                        && authenticatedUser.getUserId().equals(user.getUserId());
                statusButton.setText(user.isActive() ? "Khóa" : "Mở khóa");
                statusButton.setDisable(ownAccount);
                statusButton.setTooltip(new javafx.scene.control.Tooltip(ownAccount
                        ? "Không thể khóa chính tài khoản Admin đang đăng nhập."
                        : user.isActive() ? "Khóa tài khoản" : "Mở khóa tài khoản"));
                setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
                setGraphic(statusButton);
            }
        });
        userTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
    }

    public void setSession(AuctionClientService service, UserView user) {
        auctionClientService = service;
        authenticatedUser = user;
        administratorLabel.setText(user == null ? "" : "Admin: " + user.getUserName());
        loadUsers();
    }

    @FXML
    private void handleRefresh() {
        loadUsers();
    }

    @FXML
    private void handleLogout() {
        if (auctionClientService != null) {
            auctionClientService.disconnect();
        }
        try {
            Parent root = FXMLLoader.load(getClass().getResource(
                    "/client/views/login/login-view.fxml"));
            Stage stage = (Stage) userTable.getScene().getWindow();
            stage.setMaximized(false);
            stage.setScene(new Scene(root));
            stage.setTitle("Auction - Đăng nhập");
            stage.sizeToScene();
            Platform.runLater(() -> stage.setMaximized(true));
        } catch (IOException exception) {
            messageLabel.setText("Không thể mở màn hình đăng nhập: " + exception.getMessage());
        }
    }

    private void loadUsers() {
        if (auctionClientService == null || !auctionClientService.isConnected()) {
            messageLabel.setText("Không có kết nối tới server.");
            return;
        }
        refreshButton.setDisable(true);
        messageLabel.setText("Đang tải danh sách người dùng...");
        Thread thread = new Thread(() -> {
            try {
                List<ManagedUserView> users = auctionClientService.getAllUsers();
                Platform.runLater(() -> {
                    userTable.getItems().setAll(users);
                    messageLabel.setText("Đã tải " + users.size() + " tài khoản.");
                    refreshButton.setDisable(false);
                });
            } catch (Exception exception) {
                Platform.runLater(() -> {
                    messageLabel.setText("Không thể tải danh sách: " + exception.getMessage());
                    refreshButton.setDisable(false);
                });
            }
        }, "Admin-Load-Users");
        thread.setDaemon(true);
        thread.start();
    }

    private void updateUserStatus(ManagedUserView selectedUser, Button statusButton) {
        if (authenticatedUser != null
                && authenticatedUser.getUserId().equals(selectedUser.getUserId())) {
            messageLabel.setText("Không thể khóa chính tài khoản Admin đang đăng nhập.");
            return;
        }
        if (auctionClientService == null || !auctionClientService.isConnected()) {
            messageLabel.setText("Không có kết nối tới server.");
            return;
        }

        statusButton.setDisable(true);
        boolean newActiveStatus = !selectedUser.isActive();
        messageLabel.setText(newActiveStatus ? "Đang mở khóa tài khoản..." : "Đang khóa tài khoản...");
        Thread thread = new Thread(() -> {
            try {
                Response response = auctionClientService.setUserActive(
                        selectedUser.getUserId(), newActiveStatus);
                Platform.runLater(() -> applyStatusResponse(response));
            } catch (Exception exception) {
                Platform.runLater(() -> {
                    messageLabel.setText("Không thể cập nhật tài khoản: " + exception.getMessage());
                    userTable.refresh();
                });
            }
        }, "Admin-Update-User");
        thread.setDaemon(true);
        thread.start();
    }

    private void applyStatusResponse(Response response) {
        if (response == null || !response.isSuccess()
                || !(response.getData() instanceof ManagedUserView)) {
            messageLabel.setText(response == null
                    ? "Server không phản hồi."
                    : response.getMessage());
            userTable.refresh();
            return;
        }

        ManagedUserView updatedUser = (ManagedUserView) response.getData();
        for (int index = 0; index < userTable.getItems().size(); index++) {
            if (userTable.getItems().get(index).getUserId().equals(updatedUser.getUserId())) {
                userTable.getItems().set(index, updatedUser);
                break;
            }
        }
        messageLabel.setText(updatedUser.isActive()
                ? "Đã mở khóa tài khoản " + updatedUser.getUserName() + "."
                : "Đã khóa tài khoản " + updatedUser.getUserName() + ".");
        userTable.refresh();
    }
}
