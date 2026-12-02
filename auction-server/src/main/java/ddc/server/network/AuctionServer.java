package ddc.server.network;

import ddc.server.manager.AuctionManager;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class AuctionServer {
    private static final int PORT = 8888;

    private final ExecutorService clientExecutor = Executors.newCachedThreadPool();
    private volatile boolean running;

    public void start() throws IOException {
        AuctionManager auctionManager = AuctionManager.getInstance();
        loadInitialData(auctionManager);

        running = true;
        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            System.out.println("Auction server is listening on port " + PORT);
            while (running) {
                Socket clientSocket = serverSocket.accept();
                clientExecutor.execute(new ClientHandler(clientSocket));
            }
        } finally {
            running = false;
            clientExecutor.shutdown();
        }
    }

    private void loadInitialData(AuctionManager auctionManager) {
        // StorageManager is not present in this project yet. Keep the server startup
        // independent of persistence until that component and its loading API exist.
    }

    public static void main(String[] args) throws IOException {
        new AuctionServer().start();
    }
}
