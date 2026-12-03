package ddc.server.observer;

import ddc.server.model.Auction;
import ddc.server.model.Bid;

import java.io.Serializable;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class AuctionSubject implements Serializable {
    private static final long serialVersionUID = 1L;
    protected transient List<AuctionObserver> observers = new CopyOnWriteArrayList<>();

    public void attach(AuctionObserver observer) {
        if (observer != null && !observers.contains(observer)) {
            observers.add(observer);
        }
    }

    public void detach(AuctionObserver observer) {
        observers.remove(observer);
    }

    public void notifyObservers(Auction auction, Bid newBid) {
        // Dùng bản sao để observer có thể tự detach khi đang nhận thông báo.
        for (AuctionObserver observer : observers) {
            observer.update(auction, newBid);
        }
    }
}
