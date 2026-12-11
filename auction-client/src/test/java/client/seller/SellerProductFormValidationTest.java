package client.seller;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class SellerProductFormValidationTest {
    private static final Instant FIXED_NOW = Instant.parse("2026-12-12T09:00:00Z");
    private static final ZoneId UTC = ZoneId.of("UTC");

    @Test
    void acceptsPositiveFiniteStartingPrice() {
        assertEquals(123.5, SellerProductFormValidation.parsePositivePrice(" 123.5 "));
    }

    @Test
    void rejectsInvalidStartingPrices() {
        assertThrows(IllegalArgumentException.class,
                () -> SellerProductFormValidation.parsePositivePrice("abc"));
        assertThrows(IllegalArgumentException.class,
                () -> SellerProductFormValidation.parsePositivePrice("NaN"));
        assertThrows(IllegalArgumentException.class,
                () -> SellerProductFormValidation.parsePositivePrice("Infinity"));
        assertThrows(IllegalArgumentException.class,
                () -> SellerProductFormValidation.parsePositivePrice("0"));
        assertThrows(IllegalArgumentException.class,
                () -> SellerProductFormValidation.parsePositivePrice("-1"));
    }

    @Test
    void parsesIntegerProductDetailsAndReportsInvalidInput() {
        assertEquals(12, SellerProductFormValidation.parseInteger(" 12 ", "Bảo hành"));
        assertThrows(IllegalArgumentException.class,
                () -> SellerProductFormValidation.parseInteger("1.5", "Bảo hành"));
        assertThrows(IllegalArgumentException.class,
                () -> SellerProductFormValidation.parseInteger(null, "Bảo hành"));
    }

    @Test
    void acceptsAuctionPeriodWithStartMoreThanOneMinuteAhead() {
        SellerProductFormValidation.AuctionPeriod period =
                SellerProductFormValidation.validateAuctionPeriod(
                        LocalDate.of(2026, 12, 12), "09:02",
                        LocalDate.of(2026, 12, 12), "10:00",
                        FIXED_NOW, UTC);

        assertEquals(Instant.parse("2026-12-12T09:02:00Z").toEpochMilli(),
                period.getStartTimeMillis());
        assertEquals(Instant.parse("2026-12-12T10:00:00Z").toEpochMilli(),
                period.getEndTimeMillis());
    }

    @Test
    void rejectsStartWithinOneMinuteAndEndBeforeOrAtStart() {
        assertThrows(IllegalArgumentException.class, () ->
                SellerProductFormValidation.validateAuctionPeriod(
                        LocalDate.of(2026, 12, 12), "09:01",
                        LocalDate.of(2026, 12, 12), "10:00", FIXED_NOW, UTC));
        assertThrows(IllegalArgumentException.class, () ->
                SellerProductFormValidation.validateAuctionPeriod(
                        LocalDate.of(2026, 12, 12), "09:02",
                        LocalDate.of(2026, 12, 12), "09:02", FIXED_NOW, UTC));
        assertThrows(IllegalArgumentException.class, () ->
                SellerProductFormValidation.validateAuctionPeriod(
                        LocalDate.of(2026, 12, 12), "09:02",
                        LocalDate.of(2026, 12, 12), "09:01", FIXED_NOW, UTC));
    }

    @Test
    void rejectsMissingDateAndMalformedTime() {
        assertThrows(IllegalArgumentException.class, () ->
                SellerProductFormValidation.validateAuctionPeriod(
                        null, "09:02", LocalDate.of(2026, 12, 12), "10:00", FIXED_NOW, UTC));
        assertThrows(DateTimeParseException.class, () ->
                SellerProductFormValidation.validateAuctionPeriod(
                        LocalDate.of(2026, 12, 12), "9:2",
                        LocalDate.of(2026, 12, 12), "10:00", FIXED_NOW, UTC));
    }

    @Test
    void acceptsSupportedPngAndReadsItFromAFile(@TempDir Path temporaryDirectory)
            throws Exception {
        byte[] png = createPng(16, 12);
        Path imageFile = temporaryDirectory.resolve("product.png");
        Files.write(imageFile, png);

        assertDoesNotThrow(() -> SellerProductFormValidation.validateImageData(png));
        assertArrayEquals(png, SellerProductFormValidation.readImage(imageFile));
    }

    @Test
    void rejectsEmptyOversizedUnreadableAndOversizedDimensionImages() throws Exception {
        assertThrows(IllegalArgumentException.class,
                () -> SellerProductFormValidation.validateImageData(new byte[0]));
        assertThrows(IllegalArgumentException.class,
                () -> SellerProductFormValidation.validateImageData(new byte[64]));
        assertThrows(IllegalArgumentException.class,
                () -> SellerProductFormValidation.validateImageData(
                        new byte[SellerProductFormValidation.MAX_IMAGE_SIZE_BYTES + 1]));
        assertThrows(IllegalArgumentException.class,
                () -> SellerProductFormValidation.validateImageData(createPng(8193, 1)));
    }

    private byte[] createPng(int width, int height) throws Exception {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }
}
