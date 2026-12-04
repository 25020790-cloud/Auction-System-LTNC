package ddc.server.network;

import ddc.server.manager.AuctionManager;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Objects;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class AuctionServer {
    private static final int PORT = 8888;

    private final ExecutorService clientExecutor = Executors.newCachedThreadPool();
    private final AuctionManager auctionManager;
    private final List<ClientHandler> activeClients = new CopyOnWriteArrayList<>();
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
                ClientHandler handler = new ClientHandler(clientSocket, auctionManager, this);
                activeClients.add(handler);
                clientExecutor.execute(handler);
            }
        } finally {
            running = false;
            clientExecutor.shutdown();
        }
    }

    public void broadcast(Response pushEvent) {
        if (pushEvent == null || pushEvent.getType() == Response.Type.REPLY) return;
        for (ClientHandler client : activeClients) client.sendResponse(pushEvent);
    }

    void removeClient(ClientHandler client) { activeClients.remove(client); }

    public static void main(String[] args) throws IOException {
        new AuctionServer().start();
    }
}
