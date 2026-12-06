package ddc.server.dao;

import ddc.server.model.Auction;
import ddc.server.model.AuctionStatus;
import ddc.server.model.Bid;
import ddc.server.model.item.Electronics;
import ddc.server.model.item.Item;
import ddc.server.model.user.Admin;
import ddc.server.model.user.Bidder;
import ddc.server.model.user.Seller;
import ddc.server.model.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;

import ddc.server.model.Auction;
import ddc.server.model.AuctionStatus;
import ddc.server.model.Bid;
import ddc.server.model.item.Art;
import ddc.server.model.item.Electronics;
import ddc.server.model.item.Item;
import ddc.server.model.item.Vehicle;
import ddc.server.model.user.Admin;
import ddc.server.model.user.Bidder;
import ddc.server.model.user.Seller;
import ddc.server.model.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.ObjectOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class StorageManagerTest {

    @TempDir
    Path tempDir;

    private Path usersPath;
    private Path auctionsPath;
    private StorageManager storageManager;

    @BeforeEach
    void setUp() {
        usersPath = tempDir.resolve("users_test.dat");
        auctionsPath = tempDir.resolve("auctions_test.dat");
        storageManager = new StorageManager(usersPath.toString(), auctionsPath.toString());
    }

    @Test
    void testSaveAndLoadUsers() throws Exception {
        Bidder bidder = new Bidder("U01", "bidder1", "123456", "bidder1@example.com", 5000.0);
        Seller seller = new Seller("U02", "seller1", "123456", "seller1@example.com");
        Admin admin = new Admin("U03", "admin1", "admin123", "admin1@example.com", "SUPER_ADMIN");

        List<User> originalUsers = List.of(bidder, seller, admin);
        storageManager.saveUsers(originalUsers);

        List<User> loadedUsers = storageManager.loadUsers();

        assertNotNull(loadedUsers);
        assertEquals(3, loadedUsers.size());
        assertEquals("bidder1", loadedUsers.get(0).getUserName());
        assertNull(loadedUsers.get(0).getPassword(),
                "Raw passwords must not be restored from the data file");
        assertInstanceOf(Bidder.class, loadedUsers.get(0));
        assertInstanceOf(Seller.class, loadedUsers.get(1));
        assertInstanceOf(Admin.class, loadedUsers.get(2));
    }

    @Test
    void testSaveAndLoadAuctions_AndVerifyTransientFieldsReinitialized() throws Exception {
        Item laptop = new Electronics("I01", "MacBook Pro", "M3 Pro", 1500.0, "Apple", 12);
        Seller seller = new Seller("U02", "seller1", "123456", "seller1@example.com");
        Bidder bidder = new Bidder("U01", "bidder1", "123456", "bidder1@example.com", 10000.0);

        Auction auction = new Auction("AUC01", laptop, seller);
        assertTrue(auction.setStatus(AuctionStatus.RUNNING));
        assertTrue(auction.placeBid(new Bid("BID01", bidder, 1800.0, System.currentTimeMillis())));

        List<Auction> originalAuctions = new ArrayList<>();
        originalAuctions.add(auction);

        storageManager.saveAuctions(originalAuctions);
        List<Auction> loadedAuctions = storageManager.loadAuctions();

        assertNotNull(loadedAuctions);
        assertEquals(1, loadedAuctions.size());

        Auction restored = loadedAuctions.get(0);
        assertEquals("AUC01", restored.getAuctionId());
        assertEquals(1800.0, restored.getCurrentPrice(), 0.001);
        assertEquals(1, restored.getBidHistory().size());

        // Kiểm tra readObject đã khởi tạo lại lock & observers sau khi deserialize (không bị NullPointerException)
        assertDoesNotThrow(() -> restored.placeBid(new Bid("BID02", bidder, 2000.0, System.currentTimeMillis())));
        assertEquals(2000.0, restored.getCurrentPrice(), 0.001);
    }

    @Test
    void testLoadWhenFileDoesNotExistReturnsEmptyList() throws Exception {
        assertTrue(Files.notExists(usersPath));
        assertTrue(Files.notExists(auctionsPath));

        List<User> users = storageManager.loadUsers();
        List<Auction> auctions = storageManager.loadAuctions();

        assertTrue(users.isEmpty());
        assertTrue(auctions.isEmpty());
    }

    @Test
    void testAutoSeedDefaultData_WhenDirectoryHasNoDatFiles() throws Exception {
        Path seedUsersPath = tempDir.resolve("seed/users.dat");
        Path seedAuctionsPath = tempDir.resolve("seed/auctions.dat");

        StorageManager seededManager = new StorageManager(
                seedUsersPath.toString(),
                seedAuctionsPath.toString(),
                true
        );

        List<User> seededUsers = seededManager.loadUsers();
        List<Auction> seededAuctions = seededManager.loadAuctions();

        assertEquals(4, seededUsers.size());
        assertEquals(1, seededUsers.stream().filter(u -> u instanceof Admin).count());
        assertEquals(1, seededUsers.stream().filter(u -> u instanceof Seller).count());
        assertEquals(2, seededUsers.stream().filter(u -> u instanceof Bidder).count());
        assertEquals(3, seededAuctions.size());
    }

    @Test
    void testLoadCorruptedOrInvalidFile_ThrowsIOException() throws Exception {
        // Trường hợp 1: File chứa dữ liệu rác không phải định dạng ObjectInputStream
        Files.write(usersPath, "corrupted-binary-content".getBytes(StandardCharsets.UTF_8));
        assertThrows(IOException.class, () -> storageManager.loadUsers());

        // Trường hợp 2: File đúng định dạng serialize nhưng không chứa List<Auction>
        try (ObjectOutputStream oos = new ObjectOutputStream(Files.newOutputStream(auctionsPath))) {
            oos.writeObject("not-a-list-object");
        }
        assertThrows(IOException.class, () -> storageManager.loadAuctions());
    }

    @Test
    void testAtomicSaveAllAndPolymorphicItemsPreservation() throws Exception {
        Admin admin = new Admin("U03", "admin1", "admin123", "admin1@example.com", "SUPER_ADMIN");
        Seller seller = new Seller("U02", "seller1", "123456", "seller1@example.com");
        Bidder bidder = new Bidder("U01", "bidder1", "123456", "bidder1@example.com", 50_000.0);

        Electronics electronics = new Electronics("I01", "MacBook Pro", "M3 Pro", 1500.0, "Apple", 24);
        Art art = new Art("I02", "Tranh Sơn Dầu", "Tác phẩm nghệ thuật", 800.0, "Bùi Xuân Phái", 1985);
        Vehicle vehicle = new Vehicle("I03", "Vespa Sprint", "Xe tay ga", 20_000.0, "Piaggio", 2024);

        Auction auc1 = new Auction("AUC01", electronics, seller);
        auc1.setStatus(AuctionStatus.RUNNING);

        Auction auc2 = new Auction("AUC02", art, seller);
        auc2.setStatus(AuctionStatus.RUNNING);

        Auction auc3 = new Auction("AUC03", vehicle, seller);
        auc3.setStatus(AuctionStatus.RUNNING);

        storageManager.saveAll(List.of(admin, seller, bidder), List.of(auc1, auc2, auc3));

        // Đảm bảo không còn file tạm .tmp nào sót lại trong thư mục sau khi ghi an toàn
        try (Stream<Path> files = Files.list(tempDir)) {
            boolean hasTempFiles = files.anyMatch(path -> path.getFileName().toString().endsWith(".tmp"));
            assertFalse(hasTempFiles, "Temporary .tmp files must be cleaned up after atomic move");
        }

        List<Auction> loadedAuctions = storageManager.loadAuctions();
        assertEquals(3, loadedAuctions.size());

        // Kiểm tra bảo toàn thuộc tính đa hình của Electronics
        Item loadedItem1 = loadedAuctions.get(0).getItem();
        Electronics restoredElectronics = assertInstanceOf(Electronics.class, loadedItem1);
        assertEquals("ELECTRONICS", restoredElectronics.getType());
        assertEquals("Brand: Apple, Warranty: 24 months", restoredElectronics.getInfo());

        // Kiểm tra bảo toàn thuộc tính đa hình của Art
        Item loadedItem2 = loadedAuctions.get(1).getItem();
        Art restoredArt = assertInstanceOf(Art.class, loadedItem2);
        assertEquals("ART", restoredArt.getType());
        assertEquals("Artist: Bùi Xuân Phái, Year: 1985", restoredArt.getInfo());

        // Kiểm tra bảo toàn thuộc tính đa hình của Vehicle
        Item loadedItem3 = loadedAuctions.get(2).getItem();
        Vehicle restoredVehicle = assertInstanceOf(Vehicle.class, loadedItem3);
        assertEquals("VEHICLE", restoredVehicle.getType());
        assertTrue(restoredVehicle.getInfo().contains("Piaggio"));
        assertTrue(restoredVehicle.getInfo().contains("2024"));
    }
}
