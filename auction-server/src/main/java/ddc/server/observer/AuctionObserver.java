package ddc.server.observer;

import ddc.server.model.Auction;
import ddc.server.model.Bid;

public interface AuctionObserver {

    void update(Auction auction, Bid newBid);

    default void onAuctionDeleted(Auction auction) {
        // Observers that show auction lists can remove the deleted auction.
    }
}
