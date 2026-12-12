package client.auction;

import client.seller.SellerProductController;
import client.service.AuctionClientService;
import ddc.server.model.Auction;
import ddc.server.model.AuctionStatus;
import ddc.server.model.item.Item;
import ddc.server.model.user.Bidder;
import ddc.server.network.Response;
import ddc.server.network.UserView;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

import java.io.IOException;
import java.io.ByteArrayInputStream;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public class AuctionListController {
    static final String AUCTION_DETAIL_VIEW_RESOURCE =
            "/client/views/auction/auction-detail-view.fxml";

    @FXML
    private TextField searchField;

    @FXML
    private Label totalCount;

    @FXML
    private Label activeCount;

    @FXML
    private Label upcomingCount;

    @FXML
    private Label resultCount;

    @FXML
    private FlowPane auctionCards;

    @FXML
    private Label emptyLabel;

    @FXML
    private Label userLabel;

    @FXML
    private ComboBox<String> categoryComboBox;

    @FXML
    private ComboBox<String> statusComboBox;

    @FXML
    private Button createAuctionButton;

    @FXML
    private VBox balanceBox;

    @FXML
    private Label balanceLabel;

    //Dữ liệu phiên đấu giá nhận từ server
    private final List<Auction> auctionList = new ArrayList<>();

    //Định dạng tiền Việt Nam//
    private final NumberFormat currencyFormat = NumberFormat.getNumberInstance(new Locale("vi", "VN"));

    // Service giao tiếp với Server
    private AuctionClientService auctionClientService;
    private UserView authenticatedUser;
    private final Consumer<Response> pushListener = this::handleServerPush;

    //Khởi tạo giao diện
    public void initialize() {
        categoryComboBox.getItems().addAll("Tất cả danh mục", "Nghệ thuật", "Thiết bị điện tử", "Phương tiện");
        categoryComboBox.setValue("Tất cả danh mục");
        statusComboBox.getItems().addAll("Tất cả trạng thái", "Đang diễn ra", "Sắp diễn ra", "Đã kết thúc", "Đã thanh toán", "Đã hủy");
        statusComboBox.setValue("Tất cả trạng thái");
        updateStatistics();
        applyFilters();
    }

    // Lấy dữ liệu phiên đấu giá từ Server
    private void loadAuctionsFromServer() {
        if (auctionClientService == null) {
            return;
        }

        Thread thread = new Thread(() -> {

            try {
                // Kết nối Server
                if (!auctionClientService.isConnected()) {
                    throw new IOException(
                            "Kết nối Server đã bị đóng. Vui lòng đăng nhập lại."
                    );
                }

                // Yêu cầu lấy danh sách phiên đấu giá
                List<Auction> auctions = auctionClientService.getAllAuctions();

                // Cập nhật giao diện trên JavaFX Application Thread
                Platform.runLater(() -> {

                    auctionList.clear();

                    if (auctions != null) {
                        auctionList.addAll(auctions);
                    }

                    updateCategoryList();
                    updateStatistics();
                    applyFilters();
                });

            } catch (Exception e) {

                Platform.runLater(() -> {
                    Alert alert = new Alert(Alert.AlertType.ERROR);
                    alert.setTitle("Lỗi kết nối");
                    alert.setHeaderText(null);
                    alert.setContentText("Không thể tải danh sách phiên đấu giá: " + e.getMessage());
                    alert.showAndWait();
                });
            }

        });

        thread.setDaemon(true);
        thread.start();
    }

    private void handleServerPush(Response response) {
        if (!(response.getData() instanceof Auction)) {
            return;
        }

        Auction pushedAuction = (Auction) response.getData();
        if (response.getType() == Response.Type.PUSH_AUCTION_DELETED) {
            Platform.runLater(() -> {
                auctionList.removeIf(auction -> auction.getAuctionId()
                        .equals(pushedAuction.getAuctionId()));
                updateStatistics();
                applyFilters();
            });
            return;
        }
        Platform.runLater(() -> updateAuction(pushedAuction));
    }

    private void updateAuction(Auction updatedAuction) {
        refreshWalletFromAuction(updatedAuction);
        boolean found = false;
        for (int index = 0; index < auctionList.size(); index++) {
            Auction currentAuction = auctionList.get(index);
            if (currentAuction.getAuctionId().equals(updatedAuction.getAuctionId())) {
                auctionList.set(index, updatedAuction);
                found = true;
                break;
            }
        }
        if (!found) {
            auctionList.add(updatedAuction);
        }
        updateStatistics();
        applyFilters();
    }

    private void refreshWalletFromAuction(Auction auction) {
        if (authenticatedUser == null || (auction.getStatus() != AuctionStatus.FINISHED
                && auction.getStatus() != AuctionStatus.PAID)) {
            return;
        }
        if ("Seller".equals(authenticatedUser.getRole())
                && auction.getSeller() != null
                && authenticatedUser.getUserId().equals(auction.getSeller().getUserId())) {
            updateWalletLabel(auction.getSeller().getBalance());
            return;
        }
        if ("Bidder".equals(authenticatedUser.getRole()) && !auction.getBidHistory().isEmpty()) {
            Bidder winner = auction.getBidHistory().get(auction.getBidHistory().size() - 1).getBidder();
            if (winner != null && authenticatedUser.getUserId().equals(winner.getUserId())) {
                updateWalletLabel(winner.getBalance());
            }
        }
    }

    private void updateWalletLabel(Double balance) {
        if (balance == null) {
            balanceLabel.setText("");
            return;
        }
        balanceLabel.setText(currencyFormat.format(balance) + " VNĐ");
    }

    // Cập nhật danh sách danh mục từ dữ liệu Server
    private void updateCategoryList() {
        categoryComboBox.getItems().clear();
        categoryComboBox.getItems().add("Tất cả danh mục");

        List<String> categories = auctionList.stream()
                .filter(a -> a.getItem() != null)
                .map(a -> a.getItem().getType())
                .filter(type -> type != null && !type.isBlank())
                .distinct()
                .collect(Collectors.toList());

        categoryComboBox.getItems().addAll(categories);
        categoryComboBox.setValue("Tất cả danh mục");
    }

    // Chuyển trạng thái Enum thành tiếng Việt
    private String getStatusText(AuctionStatus status) {
        if (status == null) {
            return "Không xác định";
        }

        switch (status) {
            case OPEN:
                return "Sắp diễn ra";
            case RUNNING:
                return "Đang diễn ra";
            case FINISHED:
                return "Đã kết thúc";
            case PAID:
                return "Đã thanh toán";
            case CANCELED:
                return "Đã hủy";
            default:
                return "Không xác định";
        }
    }

    //Cập nhật các ô thống kê
    private void updateStatistics() {
        //Tổng số phiên
        totalCount.setText(String.valueOf(auctionList.size()));
        //Phiên đang diễn ra
        long active = auctionList.stream().filter(a -> a.getStatus() == AuctionStatus.RUNNING).count();
        activeCount.setText(String.valueOf(active));
        //Phiên sắp diễn ra
        long upcoming = auctionList.stream().filter(a -> a.getStatus() == AuctionStatus.OPEN).count();
        upcomingCount.setText(String.valueOf(upcoming));
    }

    //Tìm kiếm và lọc
    @FXML
    private void handleSearch() {
        applyFilters();
    }

    @FXML
    private void handleFilter() {
        applyFilters();
    }

    public void applyFilters() {
        String keyword = searchField.getText();

        if (keyword == null) {
            keyword = "";
        }

        String category = categoryComboBox.getValue();

        String status = statusComboBox.getValue();

        keyword = keyword.trim().toLowerCase();
        final String searchKeyword = keyword;

        List<Auction> filteredList = auctionList.stream()

                // Lọc theo tên sản phẩm
                .filter(auction -> {

                    Item item = auction.getItem();

                    if (item == null) {
                        return false;
                    }

                    return searchKeyword.isEmpty()
                            || item.getName()
                            .toLowerCase()
                            .contains(searchKeyword);
                })

                // Lọc theo danh mục
                .filter(auction -> {

                    if (category == null
                            || category.equals("Tất cả danh mục")) {
                        return true;
                    }

                    Item item = auction.getItem();

                    return item != null
                            && category.equals(item.getType());
                })

                // Lọc theo trạng thái
                .filter(auction -> {

                    if (status == null
                            || status.equals("Tất cả trạng thái")) {
                        return true;
                    }

                    return status.equals(
                            getStatusText(auction.getStatus())
                    );
                })

                .collect(Collectors.toList());

        displayAuctions(filteredList);
    }

    //Hiển thị giao diện
    private void displayAuctions(List<Auction> auctions) {
        auctionCards.getChildren().clear();
        resultCount.setText(auctions.size() + " kết quả");
        boolean isEmpty = auctions.isEmpty();
        emptyLabel.setVisible(isEmpty);
        emptyLabel.setManaged(isEmpty);

        for (Auction auction : auctions) {
            auctionCards.getChildren().add(createAuctionCard(auction));
        }
    }

    //Tạo thẻ giao diện
    private VBox createAuctionCard(Auction auction) {
        Item item = auction.getItem();

        // Thẻ chính
        VBox card = new VBox(12);
        card.getStyleClass().add("auction-card");
        card.setPrefWidth(280);

        // Ảnh sản phẩm; giữ biểu tượng mặc định nếu sản phẩm chưa có ảnh.
        StackPane productImage = createProductImage(item);

        // Tên sản phẩm
        Label nameLabel = new Label(item != null ? item.getName() : "Chưa có tên");
        nameLabel.getStyleClass().add("product-name");

        // Danh mục
        Label categoryLabel = new Label(item != null ? item.getType() : "Chưa phân loại");
        categoryLabel.getStyleClass().add("product-category");

        // Trạng thái
        String status = getStatusText(auction.getStatus());
        Label statusLabel = new Label(status);
        statusLabel.getStyleClass().add("status-label");

        // Thêm CSS tương ứng với trạng thái
        switch (status) {
            case "Đang diễn ra":
                statusLabel.getStyleClass().add("status-active");
                break;
            case "Sắp diễn ra":
                statusLabel.getStyleClass().add("status-upcoming");
                break;
            case "Đã kết thúc":
                statusLabel.getStyleClass().add("status-finished");
                break;
        }

        // Giá khởi điểm
        double startingPrice = item != null ? item.getStartingPrice() : 0;
        Label startingPriceDescription = new Label("Giá khởi điểm");
        startingPriceDescription.getStyleClass().add("price-description");
        Label startingPriceLabel = new Label(currencyFormat.format(startingPrice) + " VNĐ");
        startingPriceLabel.getStyleClass().add("price-description");

        // Giá hiện tại
        Label currentPriceDescription = new Label("Giá hiện tại");
        currentPriceDescription.getStyleClass().add("price-description");
        Label currentPriceLabel = new Label(currencyFormat.format(auction.getCurrentPrice()) + " VNĐ");
        currentPriceLabel.getStyleClass().add("current-price");

        // Nút xem chi tiết
        Button detailButton = new Button("Xem chi tiết");
        detailButton.getStyleClass().add("detail-button");

        // Khi nhấn nút sẽ hiển thị thông tin phiên
        detailButton.setOnAction(event -> openAuctionDetail(auction));

        // Thêm các thành phần vào thẻ
        card.getChildren().addAll(
                productImage,
                nameLabel,
                categoryLabel,
                statusLabel,
                startingPriceDescription,
                startingPriceLabel,
                currentPriceDescription,
                currentPriceLabel,
                detailButton
        );

        if (isOwnedByCurrentSeller(auction)) {
            Button editButton = new Button("Sửa phiên");
            editButton.getStyleClass().add("edit-auction-button");
            editButton.setMaxWidth(Double.MAX_VALUE);
            editButton.setDisable(!canManageAuction(auction));
            Tooltip.install(editButton, new Tooltip(
                    "Chỉ sửa được phiên OPEN chưa có lượt đặt giá."));
            editButton.setOnAction(event -> openEditAuction(auction));

            Button deleteButton = new Button("Xóa phiên");
            deleteButton.getStyleClass().add("delete-auction-button");
            deleteButton.setMaxWidth(Double.MAX_VALUE);
            deleteButton.setDisable(!canManageAuction(auction));
            Tooltip.install(deleteButton, new Tooltip(
                    "Chỉ xóa được phiên OPEN chưa có lượt đặt giá."));
            deleteButton.setOnAction(event -> confirmDeleteAuction(auction, deleteButton));

            HBox sellerActions = new HBox(8, editButton, deleteButton);
            sellerActions.getStyleClass().add("seller-auction-actions");
            HBox.setHgrow(editButton, javafx.scene.layout.Priority.ALWAYS);
            HBox.setHgrow(deleteButton, javafx.scene.layout.Priority.ALWAYS);
            card.getChildren().add(sellerActions);
        }

        return card;
    }

    private StackPane createProductImage(Item item) {
        StackPane container = new StackPane();
        container.getStyleClass().add("product-image-card");
        container.setPrefHeight(120);
        container.setMinHeight(120);
        container.setMaxWidth(Double.MAX_VALUE);

        byte[] imageData = item == null ? null : item.getImageData();
        if (imageData != null && imageData.length > 0) {
            try {
                ImageView imageView = new ImageView();
                imageView.setFitWidth(244);
                imageView.setFitHeight(120);
                imageView.setPreserveRatio(true);
                imageView.setSmooth(true);

                Label placeholder = createImagePlaceholder();
                container.getChildren().addAll(placeholder, imageView);
                CompletableFuture.supplyAsync(() -> new Image(
                                new ByteArrayInputStream(imageData), 244, 120, true, true))
                        .whenComplete((image, failure) -> {
                            if (failure != null) {
                                System.err.println("Could not load auction image: "
                                        + failure.getMessage());
                                return;
                            }
                            if (image == null || image.isError()
                                    || image.getWidth() <= 0 || image.getHeight() <= 0) {
                                return;
                            }
                            Platform.runLater(() -> {
                                imageView.setImage(image);
                                placeholder.setVisible(false);
                            });
                        });
                return container;
            } catch (RuntimeException ignored) {
                // Fall through to the placeholder for legacy or unreadable image data.
            }
        }

        container.getChildren().add(createImagePlaceholder());
        return container;
    }

    private Label createImagePlaceholder() {
        Label placeholder = new Label("◇");
        placeholder.getStyleClass().add("product-icon");
        return placeholder;
    }

    private boolean isOwnedByCurrentSeller(Auction auction) {
        return authenticatedUser != null
                && "Seller".equals(authenticatedUser.getRole())
                && auction.getSeller() != null
                && authenticatedUser.getUserId().equals(auction.getSeller().getUserId());
    }

    private boolean canManageAuction(Auction auction) {
        return auction.getStatus() == AuctionStatus.OPEN
                && auction.getBidHistory().isEmpty();
    }

    private void openEditAuction(Auction auction) {
        if (!isOwnedByCurrentSeller(auction) || !canManageAuction(auction)) {
            return;
        }

        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource(
                    "/client/views/seller/seller-product-view.fxml"));
            Parent root = loader.load();
            SellerProductController controller = loader.getController();
            controller.setSession(auctionClientService, authenticatedUser);
            controller.setAuctionToEdit(auction);
            auctionClientService.removePushListener(pushListener);

            Stage stage = (Stage) auctionCards.getScene().getWindow();
            stage.setMaximized(false);
            stage.setScene(new Scene(root));
            stage.setTitle("Auction - Chỉnh sửa phiên đấu giá");
            stage.sizeToScene();
            Platform.runLater(() -> stage.setMaximized(true));
        } catch (IOException exception) {
            showAuctionManagementError("Không thể mở form sửa phiên đấu giá",
                    exception.getMessage());
        }
    }

    private void confirmDeleteAuction(Auction auction, Button deleteButton) {
        if (!isOwnedByCurrentSeller(auction) || !canManageAuction(auction)) {
            return;
        }

        Alert confirmation = new Alert(Alert.AlertType.CONFIRMATION);
        confirmation.setTitle("Xóa phiên đấu giá");
        confirmation.setHeaderText("Bạn có chắc muốn xóa phiên này?");
        confirmation.setContentText("Chỉ phiên OPEN chưa có lượt đặt giá mới được xóa.");
        if (confirmation.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
            return;
        }

        deleteButton.setDisable(true);
        Thread deleteThread = new Thread(() -> {
            try {
                Response response = auctionClientService.deleteAuction(auction.getAuctionId());
                Platform.runLater(() -> {
                    deleteButton.setDisable(false);
                    if (response != null && response.isSuccess()) {
                        auctionList.removeIf(current -> current.getAuctionId()
                                .equals(auction.getAuctionId()));
                        updateStatistics();
                        applyFilters();
                        showAuctionManagementMessage("Đã xóa phiên đấu giá.");
                    } else {
                        showAuctionManagementError("Không thể xóa phiên đấu giá",
                                response == null ? "Server không phản hồi." : response.getMessage());
                    }
                });
            } catch (IOException | ClassNotFoundException exception) {
                Platform.runLater(() -> {
                    deleteButton.setDisable(false);
                    showAuctionManagementError("Lỗi kết nối khi xóa phiên đấu giá",
                            exception.getMessage());
                });
            }
        }, "Delete-Auction-Thread");
        deleteThread.setDaemon(true);
        deleteThread.start();
    }

    private void showAuctionManagementMessage(String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("Thành công");
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    private void showAuctionManagementError(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    //Thông tin phiên
    private void showAuctionDetails(Auction auction) {
        Item item = auction.getItem();

        String name = item != null ? item.getName() : "Chưa có tên";

        String category = item != null ? item.getType() : "Chưa phân loại";

        double startingPrice = item != null ? item.getStartingPrice() : 0;

        Alert alert = new Alert(Alert.AlertType.INFORMATION);

        alert.setTitle("Chi tiết phiên đấu giá");
        alert.setHeaderText(name);

        alert.setContentText(
                "Mã phiên: " + auction.getAuctionId()
                        + "\nDanh mục: " + category
                        + "\nGiá khởi điểm: "
                        + currencyFormat.format(startingPrice)
                        + " VNĐ"
                        + "\nGiá hiện tại: "
                        + currencyFormat.format(
                        auction.getCurrentPrice())
                        + " VNĐ"
                        + "\nTrạng thái: "
                        + getStatusText(auction.getStatus())
        );

        alert.showAndWait();
    }

    //Đăng xuất
    @FXML
    private void handleLogout() {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Đăng xuất");
        confirm.setHeaderText("Bạn có chắc chắn muốn đăng xuất?");
        confirm.setContentText("Bạn sẽ quay về màn hình đăng nhập.");

        if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
            return;
        }

        try {
            // Ngắt kết nối với Server
            if (auctionClientService != null) {
                auctionClientService.removePushListener(pushListener);
                auctionClientService.disconnect();
            }

            // Quay về màn hình đăng nhập
            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource("/client/views/login/login-view.fxml")
            );

            Parent root = loader.load();

            Stage stage = (Stage) auctionCards.getScene().getWindow();
            stage.setMaximized(false);
            stage.setScene(new Scene(root));
            stage.setTitle("Auction - Đăng nhập");
            stage.sizeToScene();
            Platform.runLater(() -> stage.setMaximized(true));
            stage.show();

        } catch (IOException e) {
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("Lỗi");
            alert.setHeaderText("Không thể đăng xuất");
            alert.setContentText(e.getMessage());
            alert.showAndWait();
        }
    }

    private void openAuctionDetail(Auction auction) {
        try {
            Scene scene = auctionCards.getScene();

            // Lưu giao diện danh sách để quay lại
            Parent listRoot = scene.getRoot();

            // Tải giao diện chi tiết phiên đấu giá
            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource(AUCTION_DETAIL_VIEW_RESOURCE)
            );

            Parent detailRoot = loader.load();

            // Lấy Controller của màn hình chi tiết
            AuctionDetailController controller = loader.getController();

            // Truyền dữ liệu phiên đấu giá và kết nối hiện tại
            controller.setAuction(
                    auction,
                    auctionClientService,
                    authenticatedUser,
                    this::updateAuction,
                    () -> scene.setRoot(listRoot)
            );

            // Chuyển sang màn hình chi tiết
            scene.setRoot(detailRoot);

        } catch (IOException e) {
            e.printStackTrace();

            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("Lỗi");
            alert.setHeaderText("Không thể mở chi tiết phiên đấu giá");
            alert.setContentText(e.getMessage());
            alert.showAndWait();
        }
    }

    //Nhận phiên đăng nhập
    public void setSession(AuctionClientService service, UserView user) {
        if (auctionClientService != null) {
            auctionClientService.removePushListener(pushListener);
        }
        this.auctionClientService = service;
        this.authenticatedUser = user;
        auctionClientService.addPushListener(pushListener);
        boolean isSeller = "Seller".equals(user.getRole());
        createAuctionButton.setVisible(isSeller);
        createAuctionButton.setManaged(isSeller);
        displayUserInfo();
        loadAuctionsFromServer();
    }

    @FXML
    private void openCreateAuction() {
        if (authenticatedUser == null || !"Seller".equals(authenticatedUser.getRole())) {
            return;
        }

        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/client/views/seller/seller-product-view.fxml"));

            Parent root = loader.load();

            SellerProductController controller = loader.getController();

            controller.setSession(auctionClientService, authenticatedUser);
            auctionClientService.removePushListener(pushListener);

            Stage stage = (Stage) auctionCards.getScene().getWindow();

            stage.setMaximized(false);
            stage.setScene(new Scene(root));
            stage.setTitle("Auction - Tạo phiên đấu giá");
            stage.sizeToScene();
            Platform.runLater(() -> stage.setMaximized(true));

        } catch (IOException e) {

            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("Lỗi");
            alert.setHeaderText("Không thể mở màn hình tạo phiên đấu giá");
            alert.setContentText(e.getMessage());
            alert.showAndWait();
        }
    }

    //Thông tin người dùng
    private void displayUserInfo() {
        if (authenticatedUser == null) {
            return;
        }

        userLabel.setText("Xin chào, " + authenticatedUser.getUserName());

        Double walletBalance = authenticatedUser.getWalletBalance();
        boolean hasWallet = walletBalance != null;
        balanceBox.setVisible(hasWallet);
        balanceBox.setManaged(hasWallet);
        updateWalletLabel(walletBalance);
    }
}
