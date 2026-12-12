
package client.seller;

import client.auction.AuctionListController;
import client.service.AuctionClientService;

import ddc.server.model.Auction;
import ddc.server.model.item.Item;
import ddc.server.model.item.Art;
import ddc.server.model.item.Electronics;
import ddc.server.model.item.Vehicle;
import ddc.server.model.AuctionStatus;
import ddc.server.network.UserView;
import ddc.server.network.Response;

import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.util.StringConverter;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.UUID;

public class SellerProductController {

    // Các thành phần giao diện
    @FXML private TextField itemNameField;
    @FXML private TextArea descriptionArea;
    @FXML private ComboBox<String> categoryComboBox;
    @FXML private ImageView imagePreviewView;
    @FXML private Label imageFileNameLabel;
    @FXML private Label imagePlaceholderLabel;

    // Thông tin nghệ thuật
    @FXML private VBox artFields;
    @FXML private TextField artistField;
    @FXML private TextField yearCreatedField;

    // Thông tin thiết bị điện tử
    @FXML private VBox electronicsFields;
    @FXML private TextField brandField;
    @FXML private TextField warrantyMonthsField;

    // Thông tin phương tiện
    @FXML private VBox vehicleFields;
    @FXML private TextField vinField;
    @FXML private TextField mileageField;

    // Giá và thời gian
    @FXML private TextField startingPriceField;
    @FXML private DatePicker startDatePicker;
    @FXML private TextField startTimeField;
    @FXML private DatePicker endDatePicker;
    @FXML private TextField endTimeField;

    // Các thành phần khác
    @FXML private Label formTitleLabel;
    @FXML private Label formSubtitleLabel;
    @FXML private Label categoryHintLabel;
    @FXML private Label messageLabel;
    @FXML private Button createButton;

    // Phiên đăng nhập
    private AuctionClientService auctionClientService;
    private UserView authenticatedUser;
    private Auction auctionBeingEdited;
    private byte[] selectedImageData;

    private final DateTimeFormatter dateFormatter =
            DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ROOT);
    private final DateTimeFormatter timeFormatter =
            DateTimeFormatter.ofPattern("HH:mm");

    @FXML
    public void initialize() {

        // Khởi tạo danh mục
        categoryComboBox.getItems().addAll(
                "Nghệ thuật",
                "Thiết bị điện tử",
                "Phương tiện"
        );

        // Khi chọn danh mục, hiển thị thông tin tương ứng
        categoryComboBox.setOnAction(event -> updateCategoryFields());

        configureDatePicker(startDatePicker);
        configureDatePicker(endDatePicker);

        // Mặc định chọn thời gian trong tương lai để Seller có thể tạo phiên ngay.
        ZoneId zone = ZoneId.systemDefault();
        LocalDateTime defaultStart = LocalDateTime.now(zone)
                .plusMinutes(15)
                .withSecond(0)
                .withNano(0);
        LocalDateTime defaultEnd = defaultStart.plusHours(1);
        setAuctionDateTime(startDatePicker, startTimeField, defaultStart);
        setAuctionDateTime(endDatePicker, endTimeField, defaultEnd);

        messageLabel.setText("");
    }

    private void configureDatePicker(DatePicker datePicker) {
        datePicker.setPromptText("dd/MM/yyyy");
        datePicker.setConverter(new StringConverter<LocalDate>() {
            @Override
            public String toString(LocalDate date) {
                return date == null ? "" : dateFormatter.format(date);
            }

            @Override
            public LocalDate fromString(String value) {
                if (value == null || value.trim().isEmpty()) {
                    return null;
                }
                return LocalDate.parse(value.trim(), dateFormatter);
            }
        });
    }

    private void setAuctionDateTime(
            DatePicker datePicker,
            TextField timeField,
            LocalDateTime dateTime) {
        datePicker.setValue(dateTime.toLocalDate());
        timeField.setText(dateTime.format(timeFormatter));
    }

    // Nhận kết nối và tài khoản từ màn hình trước
    public void setSession(AuctionClientService service, UserView user) {
        this.auctionClientService = service;
        this.authenticatedUser = user;
    }

    public void setAuctionToEdit(Auction auction) {
        if (auction == null || auction.getItem() == null) {
            throw new IllegalArgumentException("Phiên đấu giá cần sửa không hợp lệ.");
        }
        if (auction.getStatus() != AuctionStatus.OPEN || !auction.getBidHistory().isEmpty()) {
            throw new IllegalArgumentException(
                    "Chỉ sửa được phiên OPEN chưa có lượt đặt giá.");
        }

        auctionBeingEdited = auction;
        formTitleLabel.setText("CHỈNH SỬA PHIÊN ĐẤU GIÁ");
        formSubtitleLabel.setText("Cập nhật thông tin sản phẩm và thời gian phiên đấu giá");
        createButton.setText("LƯU THAY ĐỔI");

        Item item = auction.getItem();
        selectedImageData = item.getImageData();
        updateImagePreview(selectedImageData,
                selectedImageData == null ? null : "Ảnh hiện tại của sản phẩm");
        itemNameField.setText(item.getName());
        descriptionArea.setText(item.getDescription());
        startingPriceField.setText(String.valueOf(item.getStartingPrice()));

        if (item instanceof Art) {
            Art art = (Art) item;
            categoryComboBox.setValue("Nghệ thuật");
            artistField.setText(art.getArtist());
            yearCreatedField.setText(String.valueOf(art.getYearCreated()));
        } else if (item instanceof Electronics) {
            Electronics electronics = (Electronics) item;
            categoryComboBox.setValue("Thiết bị điện tử");
            brandField.setText(electronics.getBrand());
            warrantyMonthsField.setText(String.valueOf(electronics.getWarrantyMonths()));
        } else if (item instanceof Vehicle) {
            Vehicle vehicle = (Vehicle) item;
            categoryComboBox.setValue("Phương tiện");
            vinField.setText(vehicle.getVin());
            mileageField.setText(String.valueOf(vehicle.getMileage()));
        } else {
            throw new IllegalArgumentException("Loại sản phẩm này chưa được hỗ trợ chỉnh sửa.");
        }
        updateCategoryFields();

        LocalDateTime startDateTime = LocalDateTime.ofInstant(
                Instant.ofEpochMilli(auction.getStartTime()),
                java.time.ZoneId.systemDefault());
        LocalDateTime endDateTime = LocalDateTime.ofInstant(
                Instant.ofEpochMilli(auction.getEndTime()),
                java.time.ZoneId.systemDefault());
        startDatePicker.setValue(startDateTime.toLocalDate());
        startTimeField.setText(startDateTime.format(timeFormatter));
        endDatePicker.setValue(endDateTime.toLocalDate());
        endTimeField.setText(endDateTime.format(timeFormatter));
    }

    @FXML
    private void handleChooseImage() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Chọn ảnh sản phẩm");
        fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                "Tệp ảnh (PNG, JPG, GIF, BMP)", "*.png", "*.jpg", "*.jpeg", "*.gif", "*.bmp"));

        Stage stage = (Stage) itemNameField.getScene().getWindow();
        java.io.File file = fileChooser.showOpenDialog(stage);
        if (file == null) {
            return;
        }

        try {
            byte[] imageData = SellerProductFormValidation.readImage(file.toPath());
            Image preview = new Image(
                    new ByteArrayInputStream(imageData), 560, 300, true, true);
            if (preview.isError() || preview.getWidth() <= 0 || preview.getHeight() <= 0) {
                throw new IllegalArgumentException("Tệp đã chọn không phải ảnh hợp lệ.");
            }

            selectedImageData = imageData;
            updateImagePreview(imageData, file.getName());
        } catch (IOException exception) {
            showImageError("Không thể đọc tệp ảnh: " + exception.getMessage());
        } catch (IllegalArgumentException exception) {
            showImageError(exception.getMessage());
        }
    }

    @FXML
    private void handleClearImage() {
        selectedImageData = null;
        updateImagePreview(null, null);
    }

    private void updateImagePreview(byte[] imageData, String fileName) {
        if (imageData == null) {
            imagePreviewView.setImage(null);
            imagePreviewView.setVisible(false);
            imagePreviewView.setManaged(false);
            imagePlaceholderLabel.setVisible(true);
            imagePlaceholderLabel.setManaged(true);
            imageFileNameLabel.setText("Chưa chọn ảnh (không bắt buộc)");
            return;
        }

        Image image = new Image(new ByteArrayInputStream(imageData), 560, 300, true, true);
        imagePreviewView.setImage(image);
        imagePreviewView.setVisible(true);
        imagePreviewView.setManaged(true);
        imagePlaceholderLabel.setVisible(false);
        imagePlaceholderLabel.setManaged(false);
        imageFileNameLabel.setText(fileName == null ? "Đã chọn ảnh sản phẩm" : fileName);
    }

    private void showImageError(String message) {
        Alert alert = new Alert(Alert.AlertType.WARNING);
        alert.setTitle("Ảnh không hợp lệ");
        alert.setHeaderText("Không thể chọn ảnh sản phẩm");
        alert.setContentText(message);
        alert.showAndWait();
    }

    // Hiển thị trường nhập liệu theo danh mục
    private void updateCategoryFields() {

        String category = categoryComboBox.getValue();

        artFields.setVisible(false);
        artFields.setManaged(false);

        electronicsFields.setVisible(false);
        electronicsFields.setManaged(false);

        vehicleFields.setVisible(false);
        vehicleFields.setManaged(false);

        if (category == null) {
            categoryHintLabel.setText(
                    "Hãy chọn danh mục để nhập thông tin chi tiết."
            );
            return;
        }

        switch (category) {

            case "Nghệ thuật":
                artFields.setVisible(true);
                artFields.setManaged(true);
                categoryHintLabel.setText(
                        "Nhập tên nghệ sĩ và năm sáng tác."
                );
                break;

            case "Thiết bị điện tử":
                electronicsFields.setVisible(true);
                electronicsFields.setManaged(true);
                categoryHintLabel.setText(
                        "Nhập thương hiệu và thời hạn bảo hành."
                );
                break;

            case "Phương tiện":
                vehicleFields.setVisible(true);
                vehicleFields.setManaged(true);
                categoryHintLabel.setText(
                        "Nhập số VIN và số kilomet đã đi."
                );
                break;
        }
    }

    // Xử lý khi nhấn nút tạo phiên
    @FXML
    private void handleCreateAuction() {

        try {

            // Kiểm tra tài khoản
            if (authenticatedUser == null
                    || !"Seller".equals(authenticatedUser.getRole())) {
                throw new IllegalArgumentException(
                        "Chỉ tài khoản Seller mới được tạo phiên đấu giá."
                );
            }

            if (auctionClientService == null ||
                    !auctionClientService.isConnected()) {
                throw new IllegalArgumentException(
                        "Kết nối Server không hợp lệ. Vui lòng đăng nhập lại."
                );
            }

            // Lấy thông tin chung
            String name = itemNameField.getText().trim();
            String description = descriptionArea.getText().trim();
            String category = categoryComboBox.getValue();

            if (name.isEmpty()) {
                throw new IllegalArgumentException(
                        "Vui lòng nhập tên sản phẩm."
                );
            }

            if (category == null) {
                throw new IllegalArgumentException(
                        "Vui lòng chọn danh mục sản phẩm."
                );
            }

            // Kiểm tra giá khởi điểm
            double startingPrice = SellerProductFormValidation.parsePositivePrice(
                    startingPriceField.getText());

            // Tạo đối tượng sản phẩm
            String itemId = auctionBeingEdited == null
                    ? UUID.randomUUID().toString()
                    : auctionBeingEdited.getItem().getItemId();
            Item item = createItem(category, name, description, startingPrice, itemId);
            item.setImageData(selectedImageData);

            // Lấy thời gian bắt đầu và kết thúc
            ZoneId zone = ZoneId.systemDefault();
            SellerProductFormValidation.AuctionPeriod auctionPeriod =
                    SellerProductFormValidation.validateAuctionPeriod(
                            startDatePicker.getValue(), startTimeField.getText(),
                            endDatePicker.getValue(), endTimeField.getText(),
                            Instant.now(), zone);
            long startTime = auctionPeriod.getStartTimeMillis();
            long endTime = auctionPeriod.getEndTimeMillis();

            // Tạo phiên đấu giá
            boolean editingAuction = auctionBeingEdited != null;
            String auctionId = editingAuction
                    ? auctionBeingEdited.getAuctionId()
                    : UUID.randomUUID().toString();

            Auction auction = new Auction(
                    auctionId,
                    item,
                    null,
                    startTime,
                    endTime
            );

            // Gửi yêu cầu lên Server
            createButton.setDisable(true);
            messageLabel.setText("Đang gửi dữ liệu lên Server...");

            new Thread(() -> {

                try {
                    Response response = editingAuction
                            ? auctionClientService.updateAuction(auction)
                            : auctionClientService.createAuction(auction);

                    Platform.runLater(() -> {

                        createButton.setDisable(false);

                        if (response != null && response.isSuccess()) {

                            Alert alert = new Alert(
                                    Alert.AlertType.INFORMATION
                            );
                            alert.setTitle("Thành công");
                            alert.setHeaderText(editingAuction
                                    ? "Cập nhật phiên đấu giá thành công"
                                    : "Tạo phiên đấu giá thành công");
                            alert.setContentText(
                                    editingAuction
                                            ? "Thông tin phiên đấu giá đã được cập nhật trên Server."
                                            : "Phiên đấu giá đã được lưu trên Server."
                            );
                            alert.showAndWait();

                            openAuctionList();

                        } else {

                            Alert alert = new Alert(
                                    Alert.AlertType.ERROR
                            );
                            alert.setTitle("Lỗi");
                            alert.setHeaderText(editingAuction
                                    ? "Không thể cập nhật phiên đấu giá"
                                    : "Không thể tạo phiên đấu giá");
                            alert.setContentText(
                                    response == null
                                            ? "Server không phản hồi."
                                            : response.getMessage()
                            );
                            alert.showAndWait();
                        }
                    });

                } catch (IOException | ClassNotFoundException e) {

                    Platform.runLater(() -> {

                        createButton.setDisable(false);

                        Alert alert = new Alert(
                                Alert.AlertType.ERROR
                        );
                        alert.setTitle("Lỗi kết nối");
                        alert.setHeaderText("Không thể gửi dữ liệu");
                        alert.setContentText(e.getMessage());
                        alert.showAndWait();
                    });
                }

            }).start();

        } catch (IllegalArgumentException |
                 DateTimeParseException e) {

            Alert alert = new Alert(Alert.AlertType.WARNING);
            alert.setTitle("Thông tin chưa hợp lệ");
            alert.setHeaderText("Không thể tạo phiên đấu giá");
            alert.setContentText(e.getMessage());
            alert.showAndWait();
        }
    }

    // Tạo đối tượng Item theo danh mục
    private Item createItem(
            String category,
            String name,
            String description,
            double startingPrice,
            String itemId
    ) {

        switch (category) {

            case "Nghệ thuật":

                String artist = artistField.getText().trim();

                if (artist.isEmpty()) {
                    throw new IllegalArgumentException(
                            "Vui lòng nhập tên nghệ sĩ."
                    );
                }

                int yearCreated = parseInteger(
                        yearCreatedField.getText(),
                        "Năm sáng tác"
                );

                return new Art(
                        itemId, name, description,
                        startingPrice, artist, yearCreated
                );

            case "Thiết bị điện tử":

                String brand = brandField.getText().trim();

                if (brand.isEmpty()) {
                    throw new IllegalArgumentException(
                            "Vui lòng nhập thương hiệu."
                    );
                }

                int warranty = parseInteger(
                        warrantyMonthsField.getText(),
                        "Thời hạn bảo hành"
                );

                if (warranty < 0) {
                    throw new IllegalArgumentException(
                            "Thời hạn bảo hành không được âm."
                    );
                }

                return new Electronics(
                        itemId, name, description,
                        startingPrice, brand, warranty
                );

            case "Phương tiện":

                String vin = vinField.getText().trim();

                if (vin.isEmpty()) {
                    throw new IllegalArgumentException(
                            "Vui lòng nhập số VIN."
                    );
                }

                int mileage = parseInteger(
                        mileageField.getText(),
                        "Số kilomet"
                );

                if (mileage < 0) {
                    throw new IllegalArgumentException(
                            "Số kilomet không được âm."
                    );
                }

                return new Vehicle(
                        itemId, name, description,
                        startingPrice, vin, mileage
                );

            default:
                throw new IllegalArgumentException(
                        "Danh mục sản phẩm không hợp lệ."
                );
        }
    }

    // Chuyển chuỗi thành số nguyên
    private int parseInteger(String value, String fieldName) {
        return SellerProductFormValidation.parseInteger(value, fieldName);
    }

    // Quay lại màn hình danh sách
    @FXML
    private void handleCancel() {
        openAuctionList();
    }

    // Mở lại màn hình danh sách đấu giá
    private void openAuctionList() {

        try {

            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource("/client/views/auction/auction-view.fxml")
            );

            Parent root = loader.load();

            AuctionListController controller =
                    loader.getController();

            controller.setSession(
                    auctionClientService,
                    authenticatedUser
            );

            Stage stage = (Stage) createButton
                    .getScene()
                    .getWindow();

            stage.setMaximized(false);
            stage.setScene(new Scene(root));
            stage.setTitle("Auction - Danh sách đấu giá");
            stage.sizeToScene();
            Platform.runLater(() -> stage.setMaximized(true));

        } catch (IOException e) {

            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("Lỗi");
            alert.setHeaderText("Không thể mở danh sách đấu giá");
            alert.setContentText(e.getMessage());
            alert.showAndWait();
        }
    }
}
