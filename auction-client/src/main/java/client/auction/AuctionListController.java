package client.auction;

import client.service.AuctionClientService;
import ddc.server.model.Auction;
import ddc.server.model.AuctionStatus;
import ddc.server.model.item.Item;
import ddc.server.model.user.Bidder;
import ddc.server.network.Response;
import ddc.server.network.UserView;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;

import java.io.IOException;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public class AuctionListController {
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
    private Label walletLabel;

    @FXML
    private ComboBox<String> categoryComboBox;

    @FXML
    private ComboBox<String> statusComboBox;

    //Dữ liệu phiên đấu giá nhận từ server
    private final List<Auction> auctionList = new ArrayList<>();

    //Định dạng tiền Việt Nam//
    private final NumberFormat currencyFormat = NumberFormat.getNumberInstance(new Locale("vi", "VN"));

    // Service giao tiếp với Server, được truyền từ LoginController sau khi đăng nhập.
    private AuctionClientService auctionClientService;
    private UserView currentUser;
    private boolean initialized;
    private final Consumer<Response> pushListener = this::handleServerPush;

    //Khởi tạo giao diện
    public void initialize() {
        categoryComboBox.getItems().addAll("Tất cả danh mục", "Nghệ thuật", "Thiết bị điện tử", "Phương tiện");
        categoryComboBox.setValue("Tất cả danh mục");
        statusComboBox.getItems().addAll("Tất cả trạng thái", "Đang diễn ra", "Sắp diễn ra", "Đã kết thúc", "Đã thanh toán", "Đã hủy");
        statusComboBox.setValue("Tất cả trạng thái");
        updateStatistics();
        applyFilters();
        initialized = true;
    }

    /** Reuses the authenticated Socket connection created by LoginController. */
    public void setAuctionClientService(AuctionClientService service) {
        if (service == null) {
            throw new IllegalArgumentException("Auction client service is required");
        }

        if (auctionClientService != null) {
            auctionClientService.removePushListener(pushListener);
        }
        auctionClientService = service;
        auctionClientService.addPushListener(pushListener);

        if (initialized) {
            loadAuctionsFromServer();
        }
    }

    /** Displays the signed-in user's name and wallet balance in the header. */
    public void setCurrentUser(UserView user) {
        currentUser = user;
        if (user == null) {
            return;
        }
        userLabel.setText("Xin chào, " + user.getUserName());
        updateWalletLabel(user.getWalletBalance());
    }

    // Lấy dữ liệu phiên đấu giá từ Server
    private void loadAuctionsFromServer() {
        if (auctionClientService == null) {
            return;
        }

        Thread thread = new Thread(() -> {

            try {
                // Kết nối Server
                auctionClientService.connect();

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
        Platform.runLater(() -> {
            refreshWalletFromAuction(pushedAuction);
            for (int index = 0; index < auctionList.size(); index++) {
                Auction currentAuction = auctionList.get(index);
                if (currentAuction.getAuctionId().equals(pushedAuction.getAuctionId())) {
                    auctionList.set(index, pushedAuction);
                    updateStatistics();
                    applyFilters();
                    break;
                }
            }
        });
    }

    private void refreshWalletFromAuction(Auction auction) {
        if (currentUser == null || (auction.getStatus() != AuctionStatus.FINISHED
                && auction.getStatus() != AuctionStatus.PAID)) {
            return;
        }
        if ("Seller".equals(currentUser.getRole())
                && auction.getSeller() != null
                && currentUser.getUserId().equals(auction.getSeller().getUserId())) {
            updateWalletLabel(auction.getSeller().getBalance());
            return;
        }
        if ("Bidder".equals(currentUser.getRole()) && !auction.getBidHistory().isEmpty()) {
            Bidder winner = auction.getBidHistory().get(auction.getBidHistory().size() - 1).getBidder();
            if (winner != null && currentUser.getUserId().equals(winner.getUserId())) {
                updateWalletLabel(winner.getBalance());
            }
        }
    }

    private void updateWalletLabel(Double balance) {
        if (balance == null) {
            walletLabel.setText("");
            return;
        }
        walletLabel.setText("Ví: " + currencyFormat.format(balance) + " VNĐ");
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

        // Biểu tượng sản phẩm
        Label iconLabel = new Label("◇");
        iconLabel.getStyleClass().add("product-icon");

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
                iconLabel,
                nameLabel,
                categoryLabel,
                statusLabel,
                startingPriceDescription,
                startingPriceLabel,
                currentPriceDescription,
                currentPriceLabel,
                detailButton
        );

        return card;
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

        if (auctionClientService != null) {
            auctionClientService.disconnect();
        }

        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("Đăng xuất");
        alert.setHeaderText(null);
        alert.setContentText("Chức năng đăng xuất sẽ được hoàn thiện sau.");
        alert.showAndWait();
    }

    private void openAuctionDetail(Auction auction) {
        try {
            Scene scene = auctionCards.getScene();

            // Lưu giao diện danh sách để quay lại
            Parent listRoot = scene.getRoot();

            // Tải giao diện chi tiết phiên đấu giá
            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource("/client/views/auction-detail-view.fxml")
            );

            Parent detailRoot = loader.load();

            // Lấy Controller của màn hình chi tiết
            AuctionDetailController controller = loader.getController();

            // Truyền dữ liệu phiên đấu giá và kết nối hiện tại
            controller.setAuction(
                    auction,
                    auctionClientService,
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
}
