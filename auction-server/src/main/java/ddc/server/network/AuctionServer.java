package ddc.server.network;

import ddc.server.manager.AuctionManager;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class AuctionServer {
    private static final int PORT = 8888;

    private final ExecutorService clientExecutor = Executors.newCachedThreadPool();
    private final AuctionManager auctionManager;
    private volatile boolean running;

    public AuctionServer() {
        this(AuctionManager.getInstance());
    }

    public AuctionServer(AuctionManager auctionManager) {
        this.auctionManager = Objects.requireNonNull(auctionManager, "auctionManager cannot be null");
    }

    public void start() throws IOException {
        running = true;
        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            System.out.println("Auction server is listening on port " + PORT);
            while (running) {
                Socket clientSocket = serverSocket.accept();
                clientExecutor.execute(new ClientHandler(clientSocket, auctionManager));
            }
        } finally {
            running = false;
            clientExecutor.shutdown();
        }
    }

    public static void main(String[] args) throws IOException {
        new AuctionServer().start();
    }
}
