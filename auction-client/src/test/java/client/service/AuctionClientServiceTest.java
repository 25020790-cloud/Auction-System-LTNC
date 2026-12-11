package client.service;

import client.network.SocketClient;
import ddc.server.network.Request;
import ddc.server.network.Response;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuctionClientServiceTest {

    @Test
    void delegatesRequestsAndPushListenersToSocketClient() throws Exception {
        StubSocketClient socketClient = new StubSocketClient();
        AuctionClientService service = new AuctionClientService(socketClient);
        Consumer<Response> listener = response -> { };

        service.connect();
        assertTrue(service.isConnected());
        service.addPushListener(listener);
        service.removePushListener(listener);

        assertTrue(service.login("user", "password").isSuccess());
        assertEquals(Request.Action.LOGIN, socketClient.lastRequest.getAction());

        service.register(null);
        assertEquals(Request.Action.REGISTER, socketClient.lastRequest.getAction());

        assertTrue(service.getAllAuctions().isEmpty());
        assertEquals(Request.Action.GET_ALL_AUCTIONS, socketClient.lastRequest.getAction());

        service.createAuction(null);
        assertEquals(Request.Action.CREATE_AUCTION, socketClient.lastRequest.getAction());

        service.placeBid("auction-1", 200.0);
        assertEquals(Request.Action.PLACE_BID, socketClient.lastRequest.getAction());

        service.registerAutoBid("auction-1", 500.0, 10.0);
        assertEquals(Request.Action.REGISTER_AUTO_BID, socketClient.lastRequest.getAction());

        service.disconnect();
        assertFalse(service.isConnected());
    }

    @Test
    void convertsFailedAuctionListResponseToIOException() {
        StubSocketClient socketClient = new StubSocketClient();
        socketClient.nextResponse = new Response(false, "request failed", null);
        AuctionClientService service = new AuctionClientService(socketClient);

        assertThrows(IOException.class, service::getAllAuctions);
    }

    private static final class StubSocketClient extends SocketClient {
        private boolean connected;
        private Request lastRequest;
        private Response nextResponse = new Response(true, "ok", List.of());

        private StubSocketClient() {
            super("stub", 0);
        }

        @Override
        public void connect() {
            connected = true;
        }

        @Override
        public boolean isConnected() {
            return connected;
        }

        @Override
        public Response sendRequest(Request request) {
            lastRequest = request;
            return nextResponse;
        }

        @Override
        public void addPushListener(Consumer<Response> listener) {
            // No network is needed for this delegation test.
        }

        @Override
        public void removePushListener(Consumer<Response> listener) {
            // No network is needed for this delegation test.
        }

        @Override
        public void close() {
            connected = false;
        }
    }
}
