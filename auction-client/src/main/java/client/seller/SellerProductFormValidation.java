package client.seller;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Iterator;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/** Input validation used by the seller's create and edit auction form. */
public final class SellerProductFormValidation {
    static final int MAX_IMAGE_SIZE_BYTES = 5 * 1024 * 1024;
    private static final DateTimeFormatter TIME_FORMATTER =
            DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
    private static final Set<String> SUPPORTED_IMAGE_FORMATS =
            Set.of("png", "jpeg", "jpg", "gif", "bmp");
    private static final int MAX_IMAGE_DIMENSION = 8192;
    private static final long MAX_IMAGE_PIXELS = 40_000_000L;
    private static final int IMAGE_VALIDATION_SAMPLE_SIZE = 512;

    private SellerProductFormValidation() { }

    public static double parsePositivePrice(String value) {
        final double price;
        try {
            price = Double.parseDouble(value == null ? "" : value.trim());
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Giá khởi điểm phải là một số hợp lệ.");
        }
        if (!Double.isFinite(price) || price <= 0) {
            throw new IllegalArgumentException("Giá khởi điểm phải lớn hơn 0.");
        }
        return price;
    }

    public static int parseInteger(String value, String fieldName) {
        try {
            return Integer.parseInt(value == null ? "" : value.trim());
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(fieldName + " phải là số nguyên hợp lệ.");
        }
    }

    public static AuctionPeriod validateAuctionPeriod(
            LocalDate startDate,
            String startTime,
            LocalDate endDate,
            String endTime,
            Instant now,
            ZoneId zone) {
        Objects.requireNonNull(now, "now cannot be null");
        Objects.requireNonNull(zone, "zone cannot be null");
        if (startDate == null || endDate == null) {
            throw new IllegalArgumentException("Vui lòng chọn ngày đấu giá.");
        }

        LocalDateTime startDateTime = LocalDateTime.of(startDate, parseTime(startTime));
        LocalDateTime endDateTime = LocalDateTime.of(endDate, parseTime(endTime));
        Instant start = startDateTime.atZone(zone).toInstant();
        Instant end = endDateTime.atZone(zone).toInstant();
        if (!start.isAfter(now.plusSeconds(60))) {
            throw new IllegalArgumentException(
                    "Thời gian bắt đầu cần cách thời điểm hiện tại ít nhất 1 phút.");
        }
        if (!end.isAfter(start)) {
            throw new IllegalArgumentException("Thời gian kết thúc phải sau thời gian bắt đầu.");
        }
        return new AuctionPeriod(start.toEpochMilli(), end.toEpochMilli());
    }

    private static LocalTime parseTime(String value) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("Vui lòng nhập giờ đấu giá theo định dạng HH:mm.");
        }
        return LocalTime.parse(value.trim(), TIME_FORMATTER);
    }

    public static byte[] readImage(Path path) throws IOException {
        Objects.requireNonNull(path, "path cannot be null");
        byte[] imageData = Files.readAllBytes(path);
        validateImageData(imageData);
        return imageData;
    }

    public static void validateImageData(byte[] imageData) {
        if (imageData == null || imageData.length == 0
                || imageData.length > MAX_IMAGE_SIZE_BYTES) {
            throw new IllegalArgumentException("Ảnh phải có dung lượng từ 1 byte đến 5 MB.");
        }

        try (ImageInputStream input = ImageIO.createImageInputStream(
                new ByteArrayInputStream(imageData))) {
            if (input == null) {
                throw new IllegalArgumentException("Không đọc được tệp ảnh đã chọn.");
            }

            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new IllegalArgumentException(
                        "Tệp đã chọn không phải ảnh PNG, JPG, GIF hoặc BMP hợp lệ.");
            }

            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!SUPPORTED_IMAGE_FORMATS.contains(format)) {
                    throw new IllegalArgumentException("Chỉ chấp nhận ảnh PNG, JPG, GIF hoặc BMP.");
                }

                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || width > MAX_IMAGE_DIMENSION
                        || height > MAX_IMAGE_DIMENSION
                        || (long) width * height > MAX_IMAGE_PIXELS) {
                    throw new IllegalArgumentException(
                            "Kích thước ảnh tối đa là 8192 × 8192 pixel.");
                }

                ImageReadParam readParam = reader.getDefaultReadParam();
                int xSubsampling = Math.max(1,
                        (width + IMAGE_VALIDATION_SAMPLE_SIZE - 1) / IMAGE_VALIDATION_SAMPLE_SIZE);
                int ySubsampling = Math.max(1,
                        (height + IMAGE_VALIDATION_SAMPLE_SIZE - 1) / IMAGE_VALIDATION_SAMPLE_SIZE);
                readParam.setSourceSubsampling(xSubsampling, ySubsampling, 0, 0);
                if (reader.read(0, readParam) == null) {
                    throw new IllegalArgumentException("Ảnh bị lỗi hoặc không đầy đủ.");
                }
            } finally {
                reader.dispose();
            }
        } catch (IOException exception) {
            throw new IllegalArgumentException("Không thể đọc ảnh đã chọn.", exception);
        }
    }

    public static final class AuctionPeriod {
        private final long startTimeMillis;
        private final long endTimeMillis;

        private AuctionPeriod(long startTimeMillis, long endTimeMillis) {
            this.startTimeMillis = startTimeMillis;
            this.endTimeMillis = endTimeMillis;
        }

        public long getStartTimeMillis() {
            return startTimeMillis;
        }

        public long getEndTimeMillis() {
            return endTimeMillis;
        }
    }
}
