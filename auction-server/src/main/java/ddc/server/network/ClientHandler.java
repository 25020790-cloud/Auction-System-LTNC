package ddc.server.network;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;

public class ClientHandler implements Runnable {
    private final Socket clientSocket;

    public ClientHandler(Socket clientSocket) {
        this.clientSocket = clientSocket;
    }

    @Override
    public void run() {
        try (Socket socket = clientSocket;
             ObjectOutputStream output = new ObjectOutputStream(socket.getOutputStream());
             ObjectInputStream input = new ObjectInputStream(socket.getInputStream())) {
            Object incoming = input.readObject();
            if (!(incoming instanceof Request)) {
                output.writeObject(new Response(false, "Invalid request", null));
                output.flush();
                return;
            }

            output.writeObject(new Response(false, "Request handling is not configured yet", null));
            output.flush();
        } catch (IOException | ClassNotFoundException exception) {
            System.err.println("Client connection failed: " + exception.getMessage());
        }
    }
}
