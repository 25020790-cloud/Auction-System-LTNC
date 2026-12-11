package client.auction;

import client.service.AuctionClientService;
import ddc.server.model.Auction;
import ddc.server.model.AuctionStatus;
import ddc.server.model.Bid;
import ddc.server.network.Response;
import ddc.server.model.user.Bidder;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.layout.VBox;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.util.Duration;

import java.text.NumberFormat;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

public class AuctionDetailController {

    // =========================
    // THÀNH PHẦN GIAO DIỆN
    // =========================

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


    // =========================
    // DỮ LIỆU
    // =========================

    private Auction auction;

    private AuctionClientService auctionClientService;

    private final Consumer<Response> pushListener = this::handleServerPush;

    private Runnable backAction;

    private Timeline countdownTimeline;

    private final NumberFormat currencyFormat =
            NumberFormat.getNumberInstance(new Locale("vi", "VN"));

    private final DateTimeFormatter dateFormatter =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");


    // =========================
    // NHẬN DỮ LIỆU TỪ MÀN DANH SÁCH
    // =========================

    public void setAuction(
            Auction auction,
            AuctionClientService auctionClientService,
            Runnable backAction
    ) {
        if (this.auctionClientService != null) {
            this.auctionClientService.removePushListener(pushListener);
        }
        this.auction = auction;
        this.auctionClientService = auctionClientService;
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

        Platform.runLater(() -> {
            auction = pushedAuction;
            displayAuctionDetails();
        });
    }


    // =========================
    // HIỂN THỊ THÔNG TIN PHIÊN
    // =========================

    private void displayAuctionDetails() {

        if (auction == null) {
            return;
        }

        if (auction.getItem() != null) {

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


    // =========================
    // HIỂN THỊ TRẠNG THÁI
    // =========================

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


    // =========================
    // HIỂN THỊ KHU VỰC THEO TRẠNG THÁI
    // =========================

    private void updateStatusSection() {

        AuctionStatus status = auction.getStatus();

        upcomingSection.setVisible(status == AuctionStatus.OPEN);
        upcomingSection.setManaged(status == AuctionStatus.OPEN);

        activeSection.setVisible(status == AuctionStatus.RUNNING);
        activeSection.setManaged(status == AuctionStatus.RUNNING);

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


    // =========================
    // CẬP NHẬT GIÁ HIỆN TẠI
    // =========================

    private void updateCurrentPrice() {

        currentPriceLabel.setText(
                formatCurrency(auction.getCurrentPrice())
        );

        finalPriceLabel.setText(
                formatCurrency(auction.getCurrentPrice())
        );
    }


    // =========================
    // HIỂN THỊ LỊCH SỬ TRẢ GIÁ
    // =========================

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


    // =========================
    // HIỂN THỊ NGƯỜI THẮNG CUỘC
    // =========================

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


    // =========================
    // ĐẾM NGƯỢC THỜI GIAN
    // =========================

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


    // =========================
    // ĐẶT GIÁ
    // =========================

    @FXML
    private void handlePlaceBid() {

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

                Platform.runLater(() -> {

                    if (response.isSuccess()) {

                        bidMessageLabel.setText(
                                "Đặt giá thành công!"
                        );

                        bidAmountField.clear();

                        // Cập nhật giá hiện tại theo dữ liệu Server trả về.
                        if (response.getData() instanceof Number) {
                            // Server trả về giá hiện tại.
                            double newPrice =
                                    ((Number) response.getData()).doubleValue();

                            if (newPrice > auction.getCurrentPrice()) {
                                auction.setCurrentPrice(newPrice);
                            }
                        } else {
                            auction.setCurrentPrice(amount);
                        }

                        updateCurrentPrice();

                    } else {

                        bidMessageLabel.setText(
                                response.getMessage()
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


    // =========================
    // QUAY LẠI
    // =========================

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


    // =========================
    // HÀM HỖ TRỢ
    // =========================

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
