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
import java.util.concurrent.TimeUnit;

public class AuctionServer {
    private static final int PORT = 8888;

    private final ExecutorService clientExecutor = Executors.newCachedThreadPool();
    private final AuctionManager auctionManager;
    private final List<ClientHandler> activeClients = new CopyOnWriteArrayList<>();
    private volatile boolean running;
    private volatile ServerSocket serverSocket;

    public AuctionServer() {
        this(AuctionManager.getInstance());
    }

    public AuctionServer(AuctionManager auctionManager) {
        this.auctionManager = Objects.requireNonNull(auctionManager, "auctionManager cannot be null");
    }

    public void start() throws IOException {
        if (running) return;
        running = true;
        try (ServerSocket listeningSocket = new ServerSocket(PORT)) {
            serverSocket = listeningSocket;
            System.out.println("Auction server is listening on port " + PORT);
            while (running) {
                Socket clientSocket = listeningSocket.accept();
                ClientHandler handler = new ClientHandler(clientSocket, auctionManager, this);
                activeClients.add(handler);
                try {
                    clientExecutor.execute(handler);
                } catch (java.util.concurrent.RejectedExecutionException exception) {
                    activeClients.remove(handler);
                    clientSocket.close();
                    if (running) throw exception;
                }
            }
        } catch (IOException exception) {
            if (running) throw exception;
        } finally {
            running = false;
            serverSocket = null;
            shutdownExecutor();
        }
    }

    public synchronized void shutdown() {
        running = false;
        ServerSocket listeningSocket = serverSocket;
        if (listeningSocket != null) {
            try {
                listeningSocket.close();
            } catch (IOException ignored) {
            }
        }
        for (ClientHandler client : activeClients) client.closeConnection();
        shutdownExecutor();
    }

    private void shutdownExecutor() {
        clientExecutor.shutdown();
        try {
            if (!clientExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                clientExecutor.shutdownNow();
                clientExecutor.awaitTermination(5, TimeUnit.SECONDS);
            }
        } catch (InterruptedException exception) {
            clientExecutor.shutdownNow();
            Thread.currentThread().interrupt();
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
