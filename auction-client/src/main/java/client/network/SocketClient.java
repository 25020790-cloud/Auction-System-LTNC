package client.network;

import ddc.server.network.Request;
import ddc.server.network.Response;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

public class SocketClient {

    private static final String DEFAULT_HOST = "localhost";
    private static final int DEFAULT_PORT = 8888;
    private static final int CONNECTION_TIMEOUT = 5000;
    private static final int RESPONSE_TIMEOUT = 10000;

    private final String host;
    private final int port;

    private Socket socket;
    private ObjectOutputStream output;
    private ObjectInputStream input;
    private final Object requestLock = new Object();
    private final AtomicReference<CompletableFuture<Response>> pendingReply =
            new AtomicReference<>();
    private final CopyOnWriteArrayList<Consumer<Response>> pushListeners =
            new CopyOnWriteArrayList<>();
    private volatile boolean readerRunning;
    private volatile Thread readerThread;

    public SocketClient() {
        this(DEFAULT_HOST, DEFAULT_PORT);
    }

    public SocketClient(String host, int port) {
        this.host = host;
        this.port = port;
    }

    //Kết nối đến Auction Server//
    public synchronized void connect() throws IOException {

        if (isConnected()) {
            return;
        }

        close();

        Socket newSocket = new Socket();

        try {
            newSocket.connect(
                    new InetSocketAddress(host, port),
                    CONNECTION_TIMEOUT
            );

            // Phải đọc header ObjectOutputStream của Server trước.
            ObjectInputStream newInput =
                    new ObjectInputStream(newSocket.getInputStream());

            // Sau đó mới gửi header ObjectOutputStream cho Server.
            ObjectOutputStream newOutput =
                    new ObjectOutputStream(newSocket.getOutputStream());

            newOutput.flush();

            socket = newSocket;
            input = newInput;
            output = newOutput;
            startResponseReader(newInput);

            System.out.println("Connected to auction server.");

        } catch (IOException exception) {
            try {
                newSocket.close();
            } catch (IOException ignored) {
            }

            throw exception;
        }
    }

    //Gửi Request và nhận đúng REPLY tương ứng.//
    public Response sendRequest(Request request)
            throws IOException, ClassNotFoundException {

        if (request == null) {
            throw new IllegalArgumentException("Request cannot be null");
        }

        if (!isConnected()) {
            throw new IOException("Client is not connected to server");
        }

        synchronized (requestLock) {
            CompletableFuture<Response> replyFuture = new CompletableFuture<>();
            if (!pendingReply.compareAndSet(null, replyFuture)) {
                throw new IOException("Another request is already being processed");
            }

            try {
                output.writeObject(request);
                output.flush();
                return awaitReply(replyFuture);
            } catch (IOException | ClassNotFoundException exception) {
                close();
                throw exception;
            } finally {
                pendingReply.compareAndSet(replyFuture, null);
            }
        }
    }

    /** Registers a callback for asynchronous PUSH_BID_UPDATE/PUSH_AUCTION_CLOSED events. */
    public void addPushListener(Consumer<Response> listener) {
        pushListeners.add(Objects.requireNonNull(listener, "listener cannot be null"));
    }

    public void removePushListener(Consumer<Response> listener) {
        if (listener != null) {
            pushListeners.remove(listener);
        }
    }

    private Response awaitReply(CompletableFuture<Response> replyFuture)
            throws IOException, ClassNotFoundException {
        try {
            return replyFuture.get(RESPONSE_TIMEOUT, TimeUnit.MILLISECONDS);
        } catch (TimeoutException exception) {
            close();
            throw new IOException("Timed out waiting for server response", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while waiting for server response", exception);
        } catch (java.util.concurrent.ExecutionException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof ClassNotFoundException) {
                throw (ClassNotFoundException) cause;
            }
            if (cause instanceof IOException) {
                throw (IOException) cause;
            }
            throw new IOException("Could not read server response", cause);
        }
    }

    private void startResponseReader(ObjectInputStream responseInput) {
        readerRunning = true;
        Thread reader = new Thread(() -> readResponses(responseInput), "auction-socket-reader");
        reader.setDaemon(true);
        readerThread = reader;
        reader.start();
    }

    private void readResponses(ObjectInputStream responseInput) {
        Thread currentReader = Thread.currentThread();
        try {
            while (readerRunning && readerThread == currentReader) {
                Object received = responseInput.readObject();
                if (!(received instanceof Response)) {
                    failPendingReply(new IOException("Invalid response received from server"));
                    continue;
                }

                Response response = (Response) received;
                if (response.getType() == Response.Type.REPLY) {
                    CompletableFuture<Response> reply = pendingReply.get();
                    if (reply != null) {
                        reply.complete(response);
                    }
                } else {
                    dispatchPush(response);
                }
            }
        } catch (IOException | ClassNotFoundException exception) {
            if (readerRunning && readerThread == currentReader) {
                failPendingReply(exception);
                close();
            }
        }
    }

    private void dispatchPush(Response response) {
        for (Consumer<Response> listener : pushListeners) {
            try {
                listener.accept(response);
            } catch (RuntimeException ignored) {
                // A UI listener must not terminate the socket reader thread.
            }
        }
    }

    private void failPendingReply(Throwable failure) {
        CompletableFuture<Response> reply = pendingReply.get();
        if (reply != null) {
            reply.completeExceptionally(failure);
        }
    }

    //Kiểm tra trạng thái kết nối//
    public synchronized boolean isConnected() {
        return socket != null
                && socket.isConnected()
                && !socket.isClosed()
                && !socket.isInputShutdown()
                && !socket.isOutputShutdown();
    }

    //Đóng kết nối và giải phóng tài nguyên//
    public synchronized void close() {
        readerRunning = false;
        readerThread = null;
        failPendingReply(new IOException("Socket connection closed"));

        try {
            if (input != null) {
                input.close();
            }
        } catch (IOException ignored) {
        }

        try {
            if (output != null) {
                output.close();
            }
        } catch (IOException ignored) {
        }

        try {
            if (socket != null && !socket.isClosed()) {
                socket.close();
            }
        } catch (IOException ignored) {
        }

        input = null;
        output = null;
        socket = null;
    }
}
