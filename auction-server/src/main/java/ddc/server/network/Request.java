package ddc.server.network;

import java.io.Serializable;

public class Request implements Serializable {
    private static final long serialVersionUID = 1L;

    public enum Action {
        LOGIN,
        REGISTER,
        GET_ALL_AUCTIONS,
        CREATE_AUCTION,
        PLACE_BID
    }

    private Action action;
    private Object payload;

    public Request(Action action, Object payload) {
        this.action = action;
        this.payload = payload;
    }

    public Action getAction() {
        return action;
    }

    public void setAction(Action action) {
        this.action = action;
    }

    public Object getPayload() {
        return payload;
    }

    public void setPayload(Object payload) {
        this.payload = payload;
    }
}
