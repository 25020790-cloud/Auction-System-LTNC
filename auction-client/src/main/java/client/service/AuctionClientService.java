package client.service;

import client.network.SocketClient;
import ddc.server.network.Request;
import ddc.server.network.Response;
import ddc.server.model.Auction;
import ddc.server.model.user.User;

import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;

public class AuctionClientService {

    private final SocketClient socketClientService;

    public AuctionClientService() {
        this(new SocketClient());
    }

    /** Constructor used by tests and alternative client configurations. */
    public AuctionClientService(SocketClient socketClientService) {
        if (socketClientService == null) {
            throw new IllegalArgumentException("Socket client is required");
        }
        this.socketClientService = socketClientService;
    }

    // Kết nối đến Server
    public void connect() throws IOException {
        socketClientService.connect();
    }

    // Kiểm tra kết nối
    public boolean isConnected() {
        return socketClientService.isConnected();
    }

    /** Registers a listener for server-side push events. */
    public void addPushListener(Consumer<Response> listener) {
        socketClientService.addPushListener(listener);
    }

    public void removePushListener(Consumer<Response> listener) {
        socketClientService.removePushListener(listener);
    }

    // Đăng nhập
    public Response login(String username, String password)
            throws IOException, ClassNotFoundException {

        Request request = new Request(Request.Action.LOGIN, new Request.Credentials(username, password));

        return socketClientService.sendRequest(request);
    }

    // Đăng ký
    public Response register(User user)
            throws IOException, ClassNotFoundException {

        Request request = new Request(Request.Action.REGISTER, user);

        return socketClientService.sendRequest(request);
    }

    // Lấy danh sách phiên đấu giá
    @SuppressWarnings("unchecked")
    public List<Auction> getAllAuctions()
            throws IOException, ClassNotFoundException {

        Request request = new Request(Request.Action.GET_ALL_AUCTIONS, null);
        Response response = socketClientService.sendRequest(request);

        if (!response.isSuccess()) {
            throw new IOException(response.getMessage());
        }

        return (List<Auction>) response.getData();
    }

    // Tạo phiên đấu giá
    public Response createAuction(Auction auction)
            throws IOException, ClassNotFoundException {

        Request request = new Request(Request.Action.CREATE_AUCTION, auction);

        return socketClientService.sendRequest(request);
    }

    // Cập nhật phiên đấu giá đang OPEN và chưa có lượt đặt giá.
    public Response updateAuction(Auction auction)
            throws IOException, ClassNotFoundException {

        Request request = new Request(Request.Action.UPDATE_AUCTION, auction);

        return socketClientService.sendRequest(request);
    }

    // Xóa phiên đấu giá đang OPEN và chưa có lượt đặt giá.
    public Response deleteAuction(String auctionId)
            throws IOException, ClassNotFoundException {

        Request request = new Request(Request.Action.DELETE_AUCTION, auctionId);

        return socketClientService.sendRequest(request);
    }

    // Đặt giá đấu
    public Response placeBid(String auctionId, double amount)
            throws IOException, ClassNotFoundException {

        Request request = new Request(Request.Action.PLACE_BID, new Request.BidSubmission(auctionId, amount));

        return socketClientService.sendRequest(request);
    }

    // Đăng ký mức giá tự động
    public Response registerAutoBid(String auctionId, double maxBid, double increment)
            throws IOException, ClassNotFoundException {

        Request request = new Request(Request.Action.REGISTER_AUTO_BID,
                new Request.AutoBidSubmission(auctionId, maxBid, increment));

        return socketClientService.sendRequest(request);
    }

    // Đóng kết nối
    public void disconnect() {
        socketClientService.close();
    }
}
