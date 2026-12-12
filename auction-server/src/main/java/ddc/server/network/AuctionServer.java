package ddc.server.network;

import ddc.server.manager.AuctionManager;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class AuctionServer {
    private static final int DEFAULT_PORT = 8888;

    private final ExecutorService clientExecutor = Executors.newCachedThreadPool();
    private final AuctionManager auctionManager;
    private final int port;
    private final List<ClientHandler> activeClients = new CopyOnWriteArrayList<>();
    private final AtomicBoolean shutdownHookRegistered = new AtomicBoolean(false);
    private volatile boolean running;
    private volatile ServerSocket serverSocket;
    private Thread shutdownHookThread;

    public AuctionServer() {
        this(AuctionManager.getInstance(), DEFAULT_PORT);
    }

    public AuctionServer(AuctionManager auctionManager) {
        this(auctionManager, DEFAULT_PORT);
    }

    public AuctionServer(AuctionManager auctionManager, int port) {
        this.auctionManager = Objects.requireNonNull(auctionManager, "auctionManager cannot be null");
        if (port < 0 || port > 65_535) {
            throw new IllegalArgumentException("Port must be between 0 and 65535");
        }
        this.port = port;
    }

    public void start() throws IOException {
        if (running) return;
        running = true;
        registerShutdownHook();

        try (ServerSocket socket = new ServerSocket(port)) {
            this.serverSocket = socket;
            System.out.println("Auction server is listening on port " + socket.getLocalPort());
            while (running) {
                try {
                    Socket clientSocket = socket.accept();
                    ClientHandler handler = new ClientHandler(clientSocket, auctionManager, this);
                    activeClients.add(handler);
                    clientExecutor.execute(handler);
                } catch (SocketException e) {
                    if (!running) {
                        break;
                    }
                    throw e;
                }
            }

        } catch (IOException exception) {
            if (running) throw exception;
        } finally {
            running = false;
            this.serverSocket = null;
            clientExecutor.shutdown();
            unregisterShutdownHookIfIdle();
        }
    }

    public int getPort() {
        ServerSocket currentSocket = serverSocket;
        return currentSocket == null ? port : currentSocket.getLocalPort();
    }

    /** Đăng ký Shutdown Hook để lưu toàn bộ dữ liệu RAM xuống đĩa trước khi tiến trình Server tắt. */
    private void registerShutdownHook() {
        if (shutdownHookRegistered.compareAndSet(false, true)) {
            shutdownHookThread = new Thread(this::performGracefulShutdown, "auction-server-shutdown-hook");
            Runtime.getRuntime().addShutdownHook(shutdownHookThread);
        }
    }

    private void unregisterShutdownHookIfIdle() {
        if (shutdownHookThread != null && shutdownHookRegistered.compareAndSet(true, false)) {
            try {
                Runtime.getRuntime().removeShutdownHook(shutdownHookThread);
            } catch (IllegalStateException ignored) {
                // JVM đang tắt nên hook đang thực thi
            }
        }
    }

    void performGracefulShutdown() {
        System.out.println("[ShutdownHook] Đang dừng Server và lưu toàn bộ dữ liệu xuống ổ cứng...");
        running = false;

        ServerSocket currentSocket = this.serverSocket;
        if (currentSocket != null && !currentSocket.isClosed()) {
            try {
                currentSocket.close();
            } catch (IOException ignored) {
            }
        }

        try {
            auctionManager.stopStatusChecker();
            auctionManager.persistState();
            System.out.println("[ShutdownHook] Đã lưu an toàn dữ liệu users & auctions xuống đĩa.");
        } catch (Exception e) {
            System.err.println("[ShutdownHook] Lỗi khi lưu dữ liệu lúc tắt Server: " + e.getMessage());
        } finally {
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