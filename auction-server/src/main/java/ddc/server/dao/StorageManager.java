package ddc.server.dao;

import ddc.server.model.Auction;
import ddc.server.model.AuctionStatus;
import ddc.server.model.item.Art;
import ddc.server.model.item.Electronics;
import ddc.server.model.item.Item;
import ddc.server.model.item.Vehicle;
import ddc.server.model.user.Admin;
import ddc.server.model.user.Bidder;
import ddc.server.model.user.Seller;
import ddc.server.model.user.User;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.StreamCorruptedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

public class StorageManager {
    public static final String DEFAULT_USERS_FILE = "data/users.dat";
    public static final String DEFAULT_AUCTIONS_FILE = "data/auctions.dat";
    private static final String BACKUP_SUFFIX = ".bak";

    private final String usersFilePath;
    private final String auctionsFilePath;
    private final boolean autoSeed;

    public StorageManager() {
        Path dataDirectory = findServerDataDirectory();
        this.usersFilePath = dataDirectory.resolve("users.dat").toString();
        this.auctionsFilePath = dataDirectory.resolve("auctions.dat").toString();
        this.autoSeed = true;
        seedDefaultDataIfMissing();
    }

    public StorageManager(String usersFilePath, String auctionsFilePath) {
        this(usersFilePath, auctionsFilePath, false);
    }

    public StorageManager(String usersFilePath, String auctionsFilePath, boolean autoSeed) {
        this.usersFilePath = usersFilePath;
        this.auctionsFilePath = auctionsFilePath;
        this.autoSeed = autoSeed;
        if (this.autoSeed) {
            seedDefaultDataIfMissing();
        }
    }

    public synchronized void saveUsers(List<User> users) throws IOException {
        writeListToFile(users, usersFilePath);
    }

    public synchronized List<User> loadUsers() throws IOException, ClassNotFoundException {
        Path usersPath = Paths.get(usersFilePath).toAbsolutePath().normalize();
        if (Files.notExists(usersPath)) {
            restoreFromBackup(usersPath);
        }
        if (autoSeed && Files.notExists(usersPath)) {
            seedDefaultDataIfMissing();
        }
        return readListFromFile(usersFilePath, User.class);
    }

    public synchronized void saveAuctions(List<Auction> auctions) throws IOException {
        writeListToFile(auctions, auctionsFilePath);
    }

    public synchronized List<Auction> loadAuctions() throws IOException, ClassNotFoundException {
        Path auctionsPath = Paths.get(auctionsFilePath).toAbsolutePath().normalize();
        if (Files.notExists(auctionsPath)) {
            restoreFromBackup(auctionsPath);
        }
        if (autoSeed && Files.notExists(auctionsPath)) {
            seedDefaultDataIfMissing();
        }
        return readListFromFile(auctionsFilePath, Auction.class);
    }

    /** Saves both persisted collections after a single manager operation. */
    public synchronized void saveAll(List<User> users, List<Auction> auctions) throws IOException {
        saveUsers(users);
        saveAuctions(auctions);
    }

    /** Khôi phục file users.dat từ users.dat.bak nếu tồn tại bản sao lưu hợp lệ. */
    public synchronized boolean restoreUsersFromBackup() throws IOException {
        return restoreFromBackup(Paths.get(usersFilePath).toAbsolutePath().normalize());
    }

    /** Khôi phục file auctions.dat từ auctions.dat.bak nếu tồn tại bản sao lưu hợp lệ. */
    public synchronized boolean restoreAuctionsFromBackup() throws IOException {
        return restoreFromBackup(Paths.get(auctionsFilePath).toAbsolutePath().normalize());
    }

    private synchronized void seedDefaultDataIfMissing() {
        Path usersPath = Paths.get(usersFilePath);
        Path auctionsPath = Paths.get(auctionsFilePath);

        if (Files.exists(usersPath) && Files.exists(auctionsPath)) {
            return;
        }

        try {
            Admin admin = new Admin("ADMIN-01", "admin", "admin123", "admin@ddc.vn", "SUPER_ADMIN");
            Seller seller = new Seller("SELLER-01", "seller1", "123456", "seller1@ddc.vn");
            Bidder bidder1 = new Bidder("BIDDER-01", "bidder1", "123456", "bidder1@ddc.vn", 50_000_000.0);
            Bidder bidder2 = new Bidder("BIDDER-02", "bidder2", "123456", "bidder2@ddc.vn", 80_000_000.0);

            if (Files.notExists(usersPath)) {
                saveUsers(List.of(admin, seller, bidder1, bidder2));
            }

            if (Files.notExists(auctionsPath)) {
                long now = System.currentTimeMillis();
                long oneDayMillis = 24L * 60 * 60 * 1000;

                Item laptop = new Electronics(
                        "ITEM-01", "MacBook Pro M3", "Laptop 16GB RAM, 512GB SSD",
                        25_000_000.0, "Apple", 12
                );
                Item painting = new Art(
                        "ITEM-02", "Tranh Sơn Dầu Phố Cổ", "Tác phẩm nghệ thuật vẽ tay",
                        10_000_000.0, "Bùi Xuân Phái", 1985
                );
                Item motorbike = new Vehicle(
                        "ITEM-03", "Vespa Sprint 150", "Xe tay ga phiên bản đặc biệt",
                        45_000_000.0, "Piaggio", 2024
                );

                Auction auction1 = new Auction("AUC-01", laptop, seller, now, now + oneDayMillis);
                auction1.setStatus(AuctionStatus.RUNNING);

                Auction auction2 = new Auction("AUC-02", painting, seller, now, now + 2 * oneDayMillis);
                auction2.setStatus(AuctionStatus.RUNNING);

                Auction auction3 = new Auction("AUC-03", motorbike, seller, now, now + 3 * oneDayMillis);
                auction3.setStatus(AuctionStatus.RUNNING);

                saveAuctions(List.of(auction1, auction2, auction3));
            }
        } catch (IOException e) {
            throw new IllegalStateException("Không thể khởi tạo dữ liệu mẫu mặc định", e);
        }
    }

    private <T> void writeListToFile(List<T> data, String filePath) throws IOException {
        Path target = Paths.get(filePath).toAbsolutePath().normalize();
        Path parentDirectory = target.getParent();
        if (parentDirectory != null) {
            Files.createDirectories(parentDirectory);
        }

        List<T> listToWrite = (data != null) ? new ArrayList<>(data) : new ArrayList<>();
        Path temporaryFile = Files.createTempFile(parentDirectory, target.getFileName().toString(), ".tmp");
        try {
            try (FileOutputStream fos = new FileOutputStream(temporaryFile.toFile());
                 BufferedOutputStream bos = new BufferedOutputStream(fos);
                 ObjectOutputStream output = new ObjectOutputStream(bos)) {
                output.writeObject(listToWrite);
                output.flush();
            }

            // Tạo bản sao lưu dự phòng (.bak) trước khi ghi đè file .dat chính
            backupExistingFile(target);

            try {
                Files.move(temporaryFile, target,
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporaryFile, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporaryFile);
        }
    }

    private void backupExistingFile(Path target) throws IOException {
        if (Files.exists(target) && Files.size(target) > 0) {
            Path backupFile = getBackupPath(target);
            Files.copy(target, backupFile, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private boolean restoreFromBackup(Path targetFile) throws IOException {
        Path backupFile = getBackupPath(targetFile);
        if (Files.notExists(backupFile) || Files.size(backupFile) == 0) {
            return false;
        }
        Path parentDirectory = targetFile.getParent();
        if (parentDirectory != null) {
            Files.createDirectories(parentDirectory);
        }
        Files.copy(backupFile, targetFile, StandardCopyOption.REPLACE_EXISTING);
        return true;
    }

    private Path getBackupPath(Path targetFile) {
        return targetFile.resolveSibling(targetFile.getFileName().toString() + BACKUP_SUFFIX);
    }

    private <T> List<T> readListFromFile(String filePath, Class<T> elementType)
            throws IOException, ClassNotFoundException {
        Path file = Paths.get(filePath).toAbsolutePath().normalize();
        if (!Files.exists(file) || Files.size(file) == 0) {
            if (restoreFromBackup(file)) {
                return readListFromStream(file, elementType);
            }
            return new ArrayList<>();
        }

        try {
            return readListFromStream(file, elementType);
        } catch (StreamCorruptedException e) {
            System.err.println("[StorageManager] Phát hiện file chính bị lỗi định dạng (" + file + "): "
                    + e.getMessage() + ". Đang khôi phục từ bản sao lưu .bak...");
            if (restoreFromBackup(file)) {
                return readListFromStream(file, elementType);
            }
            throw e;
        } catch (IOException e) {
            if (restoreFromBackup(file)) {
                System.err.println("[StorageManager] Đã khôi phục " + file + " từ bản sao lưu .bak sau lỗi đọc.");
                return readListFromStream(file, elementType);
            }
            throw e;
        }
    }

    private <T> List<T> readListFromStream(Path file, Class<T> elementType)
            throws IOException, ClassNotFoundException {
        try (FileInputStream fis = new FileInputStream(file.toFile());
             BufferedInputStream bis = new BufferedInputStream(fis);
             ObjectInputStream ois = new ObjectInputStream(bis)) {
            Object obj = ois.readObject();
            if (obj instanceof List<?>) {
                List<T> result = new ArrayList<>();
                for (Object value : (List<?>) obj) {
                    if (!elementType.isInstance(value)) {
                        throw new IOException("Unexpected data type in " + file + ": "
                                + (value == null ? "null" : value.getClass().getName()));
                    }
                    result.add(elementType.cast(value));
                }
                return result;
            }
            throw new IOException("Invalid data file " + file + ": expected a list");
        }
    }

    private static Path findServerDataDirectory() {
        Path workingDirectory = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize();
        for (Path directory = workingDirectory; directory != null; directory = directory.getParent()) {
            if (Files.isRegularFile(directory.resolve("auction-server/pom.xml"))) {
                return directory.resolve("auction-server/data");
            }
            Path directoryName = directory.getFileName();
            if (directoryName != null && "auction-server".equals(directoryName.toString())
                    && Files.isRegularFile(directory.resolve("pom.xml"))) {
                return directory.resolve("data");
            }
        }
        return workingDirectory.resolve("data");
    }
}