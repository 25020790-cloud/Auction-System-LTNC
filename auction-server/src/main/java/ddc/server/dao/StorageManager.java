package ddc.server.dao;

import ddc.server.model.Auction;
import ddc.server.model.user.User;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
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

    private final String usersFilePath;
    private final String auctionsFilePath;

    public StorageManager() {
        Path dataDirectory = findServerDataDirectory();
        this.usersFilePath = dataDirectory.resolve("users.dat").toString();
        this.auctionsFilePath = dataDirectory.resolve("auctions.dat").toString();
    }

    public StorageManager(String usersFilePath, String auctionsFilePath) {
        this.usersFilePath = usersFilePath;
        this.auctionsFilePath = auctionsFilePath;
    }

    public synchronized void saveUsers(List<User> users) throws IOException {
        writeListToFile(users, usersFilePath);
    }

    public synchronized List<User> loadUsers() throws IOException, ClassNotFoundException {
        return readListFromFile(usersFilePath, User.class);
    }

    public synchronized void saveAuctions(List<Auction> auctions) throws IOException {
        writeListToFile(auctions, auctionsFilePath);
    }

    public synchronized List<Auction> loadAuctions() throws IOException, ClassNotFoundException {
        return readListFromFile(auctionsFilePath, Auction.class);
    }

    /** Saves both persisted collections after a single manager operation. */
    public synchronized void saveAll(List<User> users, List<Auction> auctions) throws IOException {
        saveUsers(users);
        saveAuctions(auctions);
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
            try (ObjectOutputStream output = new ObjectOutputStream(
                    new BufferedOutputStream(new FileOutputStream(temporaryFile.toFile())))) {
                output.writeObject(listToWrite);
                output.flush();
            }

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

    private <T> List<T> readListFromFile(String filePath, Class<T> elementType)
            throws IOException, ClassNotFoundException {
        Path file = Paths.get(filePath);
        if (!Files.exists(file) || Files.size(file) == 0) {
            return new ArrayList<>();
        }

        try (ObjectInputStream ois = new ObjectInputStream(
                new BufferedInputStream(new FileInputStream(file.toFile())))) {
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
