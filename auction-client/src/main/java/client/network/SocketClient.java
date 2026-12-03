
package client.network;

import ddc.server.network.Request;
import ddc.server.network.Response;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

public class SocketClientService {

    private static final String DEFAULT_HOST = "localhost";
    private static final int DEFAULT_PORT = 8888;
    private static final int CONNECTION_TIMEOUT = 5000;

    private final String host;
    private final int port;

    private Socket socket;
    private ObjectOutputStream output;
    private ObjectInputStream input;

    public SocketClientService() {
        this(DEFAULT_HOST, DEFAULT_PORT);
    }

    public SocketClientService(String host, int port) {
        this.host = host;
        this.port = port;
    }

    /**
     * Kết nối đến Auction Server.
     */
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

            System.out.println("Connected to auction server.");

        } catch (IOException exception) {
            try {
                newSocket.close();
            } catch (IOException ignored) {
            }

            throw exception;
        }
    }

    /**
     * Gửi Request và nhận Response tương ứng.
     */
    public synchronized Response sendRequest(Request request)
            throws IOException, ClassNotFoundException {

        if (request == null) {
            throw new IllegalArgumentException("Request cannot be null");
        }

        if (!isConnected()) {
            throw new IOException("Client is not connected to server");
        }

        try {
            output.writeObject(request);
            output.flush();

            Object received = input.readObject();

            if (!(received instanceof Response)) {
                throw new IOException(
                        "Invalid response received from server"
                );
            }

            return (Response) received;

        } catch (IOException | ClassNotFoundException exception) {
            close();
            throw exception;
        }
    }

    /**
     * Kiểm tra trạng thái kết nối.
     */
    public synchronized boolean isConnected() {
        return socket != null
                && socket.isConnected()
                && !socket.isClosed()
                && !socket.isInputShutdown()
                && !socket.isOutputShutdown();
    }

    /**
     * Đóng kết nối và giải phóng tài nguyên.
     */
    public synchronized void close() {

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
