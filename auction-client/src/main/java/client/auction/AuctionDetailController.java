package client.auction;

import client.service.AuctionClientService;
import ddc.server.model.Auction;
import ddc.server.model.AuctionStatus;
import ddc.server.model.Bid;
import ddc.server.model.user.Bidder;
import ddc.server.network.Response;
import ddc.server.network.UserView;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.VBox;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.util.Duration;

import java.io.IOException;
import java.io.ByteArrayInputStream;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

public class AuctionDetailController {

    // THÀNH PHẦN GIAO DIỆN
    @FXML
    private ImageView productImage;

    @FXML
    private Label productNameLabel;

    @FXML
    private TextArea descriptionArea;

    @FXML
    private Label sellerLabel;

    @FXML
    private Label auctionTitleLabel;

    @FXML
    private Label statusLabel;

    @FXML
    private Label auctionIdLabel;

    @FXML
    private VBox upcomingSection;

    @FXML
    private VBox activeSection;

    @FXML
    private VBox biddingSection;

    @FXML
    private VBox autoBidSection;

    @FXML
    private VBox endedSection;

    @FXML
    private Label upcomingStartingPriceLabel;

    @FXML
    private Label startCountdownLabel;

    @FXML
    private Label activeStartingPriceLabel;

    @FXML
    private Label currentPriceLabel;

    @FXML
    private Label countdownLabel;

    @FXML
    private Label bidCountLabel;

    @FXML
    private TextField bidAmountField;

    @FXML
    private Label bidMessageLabel;

    @FXML
    private Button bidButton;

    @FXML
    private TextField autoBidMaxAmountField;

    @FXML
    private TextField autoBidIncrementField;

    @FXML
    private Label autoBidMessageLabel;

    @FXML
    private Button autoBidButton;

    @FXML
    private ListView<String> activeBidHistoryList;

    @FXML
    private Label endedStartingPriceLabel;

    @FXML
    private Label finalPriceLabel;

    @FXML
    private Label winnerLabel;

    @FXML
    private Label endTimeLabel;

    @FXML
    private ListView<String> endedBidHistoryList;

    // DỮ LIỆU
    private Auction auction;

    private AuctionClientService auctionClientService;

    private UserView authenticatedUser;

    private Consumer<Auction> auctionUpdateListener;

    private final Consumer<Response> pushListener = this::handleServerPush;

    private Runnable backAction;

    private Timeline countdownTimeline;

    private final NumberFormat currencyFormat =
            NumberFormat.getNumberInstance(new Locale("vi", "VN"));

    private final DateTimeFormatter dateFormatter =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");

    // NHẬN DỮ LIỆU TỪ MÀN DANH SÁCH
    public void setAuction(
            Auction auction,
            AuctionClientService auctionClientService,
            UserView authenticatedUser,
            Consumer<Auction> auctionUpdateListener,
            Runnable backAction
    ) {
        if (this.auctionClientService != null) {
            this.auctionClientService.removePushListener(pushListener);
        }
        this.auction = auction;
        this.auctionClientService = auctionClientService;
        this.authenticatedUser = authenticatedUser;
        this.auctionUpdateListener = auctionUpdateListener;
        this.backAction = backAction;

        if (this.auctionClientService != null) {
            this.auctionClientService.addPushListener(pushListener);
        }

        displayAuctionDetails();
    }

    private void handleServerPush(Response response) {
        if (!(response.getData() instanceof Auction) || auction == null) {
            return;
        }

        Auction pushedAuction = (Auction) response.getData();
        if (!auction.getAuctionId().equals(pushedAuction.getAuctionId())) {
            return;
        }

        if (response.getType() == Response.Type.PUSH_AUCTION_DELETED) {
            Platform.runLater(() -> {
                String itemName = auction.getItem() == null
                        ? auction.getAuctionId()
                        : auction.getItem().getName();
                handleBack();
                Alert alert = new Alert(Alert.AlertType.INFORMATION);
                alert.setTitle("Phiên đã bị xóa");
                alert.setHeaderText(null);
                alert.setContentText("Phiên đấu giá " + itemName + " đã bị người bán xóa.");
                alert.showAndWait();
            });
            return;
        }

        Platform.runLater(() -> {
            updateAuctionSnapshot(pushedAuction);
        });
    }

    private void updateAuctionSnapshot(Auction updatedAuction) {
        auction = updatedAuction;
        displayAuctionDetails();
        if (auctionUpdateListener != null) {
            auctionUpdateListener.accept(updatedAuction);
        }
    }

    // HIỂN THỊ THÔNG TIN PHIÊN
    private void displayAuctionDetails() {

        if (auction == null) {
            return;
        }

        if (auction.getItem() != null) {

            byte[] imageData = auction.getItem().getImageData();
            if (imageData == null || imageData.length == 0) {
                productImage.setImage(null);
            } else {
                Image image = new Image(new ByteArrayInputStream(imageData), 430, 320, true, true);
                productImage.setImage(image.isError() ? null : image);
            }

            productNameLabel.setText(
                    auction.getItem().getName()
            );

            auctionTitleLabel.setText(
                    auction.getItem().getName()
            );

            descriptionArea.setText(
                    auction.getItem().getDescription()
            );
        }

        if (auction.getSeller() != null) {
            sellerLabel.setText(
                    auction.getSeller().getUserName()
            );
        } else {
            sellerLabel.setText("Chưa xác định");
        }

        auctionIdLabel.setText(
                "Mã phiên: " + auction.getAuctionId()
        );

        displayStatus();

        displayBidHistory();

        updateStatusSection();

        startCountdown();
    }

    // HIỂN THỊ TRẠNG THÁI
    private void displayStatus() {

        AuctionStatus status = auction.getStatus();

        if (status == null) {
            statusLabel.setText("Không xác định");
            return;
        }

        switch (status) {

            case OPEN:
                statusLabel.setText("Sắp diễn ra");
                break;

            case RUNNING:
                statusLabel.setText("Đang diễn ra");
                break;

            case FINISHED:
                statusLabel.setText("Đã kết thúc");
                break;

            case PAID:
                statusLabel.setText("Đã thanh toán");
                break;

            case CANCELED:
                statusLabel.setText("Đã hủy");
                break;
        }
    }

    // HIỂN THỊ KHU VỰC THEO TRẠNG THÁI
    private void updateStatusSection() {

        AuctionStatus status = auction.getStatus();

        upcomingSection.setVisible(status == AuctionStatus.OPEN);
        upcomingSection.setManaged(status == AuctionStatus.OPEN);

        activeSection.setVisible(status == AuctionStatus.RUNNING);
        activeSection.setManaged(status == AuctionStatus.RUNNING);

        boolean bidder = authenticatedUser != null
                && "Bidder".equals(authenticatedUser.getRole());
        biddingSection.setVisible(status == AuctionStatus.RUNNING && bidder);
        biddingSection.setManaged(status == AuctionStatus.RUNNING && bidder);
        boolean canRegisterAutoBid = bidder
                && (status == AuctionStatus.OPEN || status == AuctionStatus.RUNNING);
        autoBidSection.setVisible(canRegisterAutoBid);
        autoBidSection.setManaged(canRegisterAutoBid);

        boolean ended = status == AuctionStatus.FINISHED
                || status == AuctionStatus.PAID
                || status == AuctionStatus.CANCELED;

        endedSection.setVisible(ended);
        endedSection.setManaged(ended);

        double startingPrice = auction.getItem() != null
                ? auction.getItem().getStartingPrice()
                : 0;

        String startingPriceText = formatCurrency(startingPrice);

        upcomingStartingPriceLabel.setText(startingPriceText);
        activeStartingPriceLabel.setText(startingPriceText);
        endedStartingPriceLabel.setText(startingPriceText);

        updateCurrentPrice();

        if (ended) {
            finalPriceLabel.setText(
                    formatCurrency(auction.getCurrentPrice())
            );

            displayWinner();

            endTimeLabel.setText(
                    formatDateTime(auction.getEndTime())
            );
        }
    }

    // CẬP NHẬT GIÁ HIỆN TẠI
    private void updateCurrentPrice() {

        currentPriceLabel.setText(
                formatCurrency(auction.getCurrentPrice())
        );

        finalPriceLabel.setText(
                formatCurrency(auction.getCurrentPrice())
        );
    }


    // HIỂN THỊ LỊCH SỬ TRẢ GIÁ
    private void displayBidHistory() {

        List<Bid> bids = auction.getBidHistory();

        List<String> history = FXCollections.observableArrayList();

        for (Bid bid : bids) {

            Bidder bidder = bid.getBidder();

            String bidderName = bidder != null
                    ? bidder.getUserName()
                    : "Không xác định";

            String bidInfo =
                    bidderName
                            + " - "
                            + formatCurrency(bid.getAmount())
                            + " - "
                            + formatDateTime(bid.getTimestamp());

            history.add(bidInfo);
        }

        activeBidHistoryList.setItems(
                FXCollections.observableArrayList(history)
        );

        endedBidHistoryList.setItems(
                FXCollections.observableArrayList(history)
        );

        bidCountLabel.setText(String.valueOf(bids.size()));
    }



    // HIỂN THỊ NGƯỜI THẮNG CUỘC
    private void displayWinner() {

        List<Bid> bids = auction.getBidHistory();

        if (bids == null || bids.isEmpty()) {
            winnerLabel.setText("Không có người thắng cuộc");
            return;
        }

        Bid lastBid = bids.get(bids.size() - 1);

        if (lastBid.getBidder() != null) {
            winnerLabel.setText(
                    lastBid.getBidder().getUserName()
            );
        } else {
            winnerLabel.setText("Không xác định");
        }
    }


    // ĐẾM NGƯỢC THỜI GIAN
    private void startCountdown() {

        if (countdownTimeline != null) {
            countdownTimeline.stop();
        }

        countdownTimeline = new Timeline(
                new KeyFrame(Duration.seconds(1), event -> updateCountdown())
        );

        countdownTimeline.setCycleCount(Timeline.INDEFINITE);

        updateCountdown();

        countdownTimeline.play();
    }


    private void updateCountdown() {

        if (auction == null) {
            return;
        }

        AuctionStatus status = auction.getStatus();

        long targetTime;

        if (status == AuctionStatus.OPEN) {
            targetTime = auction.getStartTime();

        } else if (status == AuctionStatus.RUNNING) {
            targetTime = auction.getEndTime();

        } else {
            stopCountdown();
            return;
        }

        long remaining = targetTime - System.currentTimeMillis();

        if (remaining <= 0) {
            startCountdownLabel.setText("Đang cập nhật trạng thái...");
            countdownLabel.setText("Đang cập nhật trạng thái...");
            return;
        }

        long totalSeconds = remaining / 1000;

        long days = totalSeconds / 86400;
        long hours = (totalSeconds % 86400) / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;

        String timeText = String.format(
                "%02d ngày %02d:%02d:%02d",
                days, hours, minutes, seconds
        );

        if (status == AuctionStatus.OPEN) {
            startCountdownLabel.setText(timeText);
        } else {
            countdownLabel.setText(timeText);
        }
    }


    private void stopCountdown() {

        if (countdownTimeline != null) {
            countdownTimeline.stop();
        }
    }


    // ĐẶT GIÁ
    @FXML
    private void handlePlaceBid() {

        if (authenticatedUser == null || !"Bidder".equals(authenticatedUser.getRole())) {
            bidMessageLabel.setText("Chỉ tài khoản Bidder mới được đặt giá.");
            return;
        }

        String input = bidAmountField.getText();

        if (input == null || input.isBlank()) {
            bidMessageLabel.setText("Vui lòng nhập số tiền.");
            return;
        }

        double amount;

        try {
            amount = Double.parseDouble(input.trim());

        } catch (NumberFormatException e) {
            bidMessageLabel.setText("Số tiền không hợp lệ.");
            return;
        }

        if (!Double.isFinite(amount) || amount <= 0) {
            bidMessageLabel.setText("Số tiền phải là số dương hợp lệ.");
            return;
        }

        if (amount <= auction.getCurrentPrice()) {
            bidMessageLabel.setText(
                    "Giá đặt phải cao hơn giá hiện tại."
            );
            return;
        }

        if (auctionClientService == null
                || !auctionClientService.isConnected()) {

            bidMessageLabel.setText("Chưa kết nối đến Server.");
            return;
        }

        bidButton.setDisable(true);
        bidMessageLabel.setText("Đang gửi yêu cầu đặt giá...");

        Thread thread = new Thread(() -> {

            try {

                Response response = auctionClientService.placeBid(
                        auction.getAuctionId(),
                        amount
                );
                Auction latestAuction = null;
                String refreshError = "Không tìm thấy phiên đấu giá sau khi đặt giá.";
                if (response != null && response.isSuccess()) {
                    try {
                        latestAuction = fetchLatestAuction();
                    } catch (IOException | ClassNotFoundException exception) {
                        refreshError = exception.getMessage();
                    }
                }
                Auction refreshedAuction = latestAuction;
                String snapshotError = refreshError;

                Platform.runLater(() -> {

                    if (response != null && response.isSuccess()) {
                        bidAmountField.clear();
                        if (refreshedAuction != null) {
                            updateAuctionSnapshot(refreshedAuction);
                            bidMessageLabel.setText("Đặt giá thành công. Lịch sử đã cập nhật.");
                        } else {
                            if (response.getData() instanceof Number) {
                                double newPrice = ((Number) response.getData()).doubleValue();
                                if (newPrice > auction.getCurrentPrice()) {
                                    auction.setCurrentPrice(newPrice);
                                }
                            }
                            updateCurrentPrice();
                            bidMessageLabel.setText(
                                    "Đặt giá thành công; chưa tải được lịch sử: "
                                            + snapshotError);
                        }
                    } else {
                        bidMessageLabel.setText(
                                response == null ? "Server không phản hồi."
                                        : response.getMessage()
                        );
                    }

                    bidButton.setDisable(false);
                });

            } catch (Exception e) {

                Platform.runLater(() -> {

                    bidMessageLabel.setText(
                            "Lỗi đặt giá: " + e.getMessage()
                    );

                    bidButton.setDisable(false);
                });
            }

        });

        thread.setDaemon(true);
        thread.start();
    }

    @FXML
    private void handleRegisterAutoBid() {
        if (authenticatedUser == null || !"Bidder".equals(authenticatedUser.getRole())) {
            autoBidMessageLabel.setText("Chỉ tài khoản Bidder mới được đăng ký Auto-Bid.");
            return;
        }

        double maxBid;
        double increment;
        try {
            maxBid = parsePositiveAmount(autoBidMaxAmountField.getText(), "Giá tối đa");
            increment = parsePositiveAmount(autoBidIncrementField.getText(), "Bước tăng");
        } catch (IllegalArgumentException exception) {
            autoBidMessageLabel.setText(exception.getMessage());
            return;
        }

        if (maxBid <= auction.getCurrentPrice()) {
            autoBidMessageLabel.setText("Giá tối đa phải cao hơn giá hiện tại.");
            return;
        }
        if (auctionClientService == null || !auctionClientService.isConnected()) {
            autoBidMessageLabel.setText("Chưa kết nối đến Server.");
            return;
        }

        autoBidButton.setDisable(true);
        autoBidMessageLabel.setText("Đang đăng ký Auto-Bid...");
        String auctionId = auction.getAuctionId();

        Thread thread = new Thread(() -> {
            try {
                Response response = auctionClientService.registerAutoBid(
                        auctionId, maxBid, increment);
                Auction latestAuction = null;
                String refreshError = "Không tìm thấy phiên đấu giá sau khi đăng ký.";
                if (response != null && response.isSuccess()) {
                    try {
                        latestAuction = fetchLatestAuction();
                        if (latestAuction != null) {
                            refreshError = null;
                        }
                    } catch (IOException | ClassNotFoundException exception) {
                        refreshError = exception.getMessage();
                    }
                }
                Auction refreshedAuction = latestAuction;
                String snapshotError = refreshError;

                Platform.runLater(() -> {
                    autoBidButton.setDisable(false);
                    if (response != null && response.isSuccess()) {
                        autoBidMaxAmountField.clear();
                        autoBidIncrementField.clear();
                        if (refreshedAuction != null) {
                            updateAuctionSnapshot(refreshedAuction);
                        }
                        int placedBids = response.getData() instanceof Number
                                ? ((Number) response.getData()).intValue() : 0;
                        String message = "Auto-Bid đã đăng ký. " + placedBids
                                + " lượt giá tự động được đặt ngay.";
                        if (snapshotError != null) {
                            message += " Chưa thể làm mới lịch sử: " + snapshotError;
                        }
                        autoBidMessageLabel.setText(message);
                    } else {
                        autoBidMessageLabel.setText(response == null
                                ? "Server không phản hồi."
                                : response.getMessage());
                    }
                });
            } catch (Exception exception) {
                Platform.runLater(() -> {
                    autoBidButton.setDisable(false);
                    autoBidMessageLabel.setText("Lỗi đăng ký Auto-Bid: "
                            + exception.getMessage());
                });
            }
        }, "Register-Auto-Bid-Thread");
        thread.setDaemon(true);
        thread.start();
    }

    private double parsePositiveAmount(String input, String fieldName) {
        if (input == null || input.isBlank()) {
            throw new IllegalArgumentException("Vui lòng nhập " + fieldName.toLowerCase() + ".");
        }
        try {
            double amount = Double.parseDouble(input.trim());
            if (!Double.isFinite(amount) || amount <= 0) {
                throw new IllegalArgumentException(fieldName + " phải là số dương hợp lệ.");
            }
            return amount;
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(fieldName + " không hợp lệ.");
        }
    }

    private Auction fetchLatestAuction() throws IOException, ClassNotFoundException {
        List<Auction> auctions = auctionClientService.getAllAuctions();
        for (Auction latestAuction : auctions) {
            if (auction.getAuctionId().equals(latestAuction.getAuctionId())) {
                return latestAuction;
            }
        }
        return null;
    }


    // QUAY LẠI
    @FXML
    private void handleBack() {

        stopCountdown();

        if (auctionClientService != null) {
            auctionClientService.removePushListener(pushListener);
        }

        if (backAction != null) {
            backAction.run();
        }
    }


    // HÀM HỖ TRỢ
    private String formatCurrency(double amount) {
        return currencyFormat.format(amount) + " VNĐ";
    }


    private String formatDateTime(long timestamp) {
        if (timestamp <= 0 || timestamp == Long.MAX_VALUE) {
            return "Chưa xác định";
        }

        LocalDateTime dateTime = Instant.ofEpochMilli(timestamp)
                .atZone(ZoneId.systemDefault())
                .toLocalDateTime();

        return dateTime.format(dateFormatter);
    }
}
