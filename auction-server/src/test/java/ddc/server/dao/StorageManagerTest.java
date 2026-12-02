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
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StorageManagerTest {

    @TempDir
    Path tempDir;

    private StorageManager storageManager;

    @BeforeEach
    void setUp() {
        String tempUsersPath = tempDir.resolve("users_test.dat").toString();
        String tempAuctionsPath = tempDir.resolve("auctions_test.dat").toString();
        storageManager = new StorageManager(tempUsersPath, tempAuctionsPath);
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
        List<User> users = storageManager.loadUsers();
        List<Auction> auctions = storageManager.loadAuctions();

        assertTrue(users.isEmpty());
        assertTrue(auctions.isEmpty());
    }
}