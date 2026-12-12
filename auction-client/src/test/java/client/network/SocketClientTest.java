package client.network;

import ddc.server.network.Request;
import ddc.server.network.Response;
import org.junit.jupiter.api.Test;

import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SocketClientTest {

    @Test
    void routesPushEventsSeparatelyFromRequestReply() throws Exception {
        CountDownLatch pushReceived = new CountDownLatch(1);
        ExecutorService serverExecutor = Executors.newSingleThreadExecutor();

        try (ServerSocket serverSocket = new ServerSocket(0)) {
            Future<?> serverTask = serverExecutor.submit(() -> serveOneRequest(serverSocket));
            SocketClient client = new SocketClient("localhost", serverSocket.getLocalPort());
            client.addPushListener(response -> {
                assertEquals(Response.Type.PUSH_BID_UPDATE, response.getType());
                pushReceived.countDown();
            });

            try {
                client.connect();
                Response reply = client.sendRequest(
                        new Request(Request.Action.GET_ALL_AUCTIONS, null));

                assertEquals(Response.Type.REPLY, reply.getType());
                assertEquals("reply", reply.getData());
                assertTrue(pushReceived.await(2, TimeUnit.SECONDS));
                serverTask.get(2, TimeUnit.SECONDS);
            } finally {
                client.close();
            }
        } finally {
            serverExecutor.shutdownNow();
        }
    }

    private void serveOneRequest(ServerSocket serverSocket) {
        try (Socket socket = serverSocket.accept();
             ObjectOutputStream output = new ObjectOutputStream(socket.getOutputStream())) {
            output.flush();
            try (ObjectInputStream input = new ObjectInputStream(socket.getInputStream())) {
                input.readObject();
                output.writeObject(new Response(true, "push", "event",
                        Response.Type.PUSH_BID_UPDATE));
                output.writeObject(new Response(true, "reply", "reply", Response.Type.REPLY));
                output.flush();
            }
        } catch (Exception exception) {
            throw new RuntimeException(exception);
        }
    }
}
