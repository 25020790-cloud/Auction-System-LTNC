package ddc.server.dao;

import ddc.server.model.Auction;
import ddc.server.model.user.User;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.ArrayList;
import java.util.List;

public class StorageManager {
    public static final String DEFAULT_USERS_FILE = "data/users.dat";
    public static final String DEFAULT_AUCTIONS_FILE = "data/auctions.dat";

    private final String usersFilePath;
    private final String auctionsFilePath;

    public StorageManager() {
        this(DEFAULT_USERS_FILE, DEFAULT_AUCTIONS_FILE);
    }

    public StorageManager(String usersFilePath, String auctionsFilePath) {
        this.usersFilePath = usersFilePath;
        this.auctionsFilePath = auctionsFilePath;
    }

    public synchronized void saveUsers(List<User> users) throws IOException {
        writeListToFile(users, usersFilePath);
    }

    public synchronized List<User> loadUsers() throws IOException, ClassNotFoundException {
        return readListFromFile(usersFilePath);
    }

    public synchronized void saveAuctions(List<Auction> auctions) throws IOException {
        writeListToFile(auctions, auctionsFilePath);
    }

    public synchronized List<Auction> loadAuctions() throws IOException, ClassNotFoundException {
        return readListFromFile(auctionsFilePath);
    }

    private <T> void writeListToFile(List<T> data, String filePath) throws IOException {
        File file = new File(filePath);
        File parentDir = file.getParentFile();
        if (parentDir != null && !parentDir.exists()) {
            parentDir.mkdirs();
        }

        List<T> listToWrite = (data != null) ? new ArrayList<>(data) : new ArrayList<>();
        try (ObjectOutputStream oos = new ObjectOutputStream(
                new BufferedOutputStream(new FileOutputStream(file)))) {
            oos.writeObject(listToWrite);
            oos.flush();
        }
    }

    @SuppressWarnings("unchecked")
    private <T> List<T> readListFromFile(String filePath) throws IOException, ClassNotFoundException {
        File file = new File(filePath);
        if (!file.exists() || file.length() == 0) {
            return new ArrayList<>();
        }

        try (ObjectInputStream ois = new ObjectInputStream(
                new BufferedInputStream(new FileInputStream(file)))) {
            Object obj = ois.readObject();
            if (obj instanceof List<?>) {
                return (List<T>) obj;
            }
            return new ArrayList<>();
        }
    }
}