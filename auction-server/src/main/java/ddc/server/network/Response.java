package ddc.server.network;

import java.io.Serializable;

public class Response implements Serializable {
    private static final long serialVersionUID = 1L;

    public enum Type {
        REPLY,
        PUSH_BID_UPDATE,
        PUSH_AUCTION_STATUS,
        PUSH_AUCTION_UPDATED,
        PUSH_AUCTION_DELETED,
        PUSH_AUCTION_CLOSED
    }

    private boolean success;
    private String message;
    private Object data;
    private Type type;

    public Response(boolean success, String message, Object data) {
        this(success, message, data, Type.REPLY);
    }

    public Response(boolean success, String message, Object data, Type type) {
        this.success = success;
        this.message = message;
        this.data = data;
        this.type = type == null ? Type.REPLY : type;
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public Object getData() {
        return data;
    }

    public void setData(Object data) {
        this.data = data;
    }

    public Type getType() { return type == null ? Type.REPLY : type; }

    public void setType(Type type) { this.type = type == null ? Type.REPLY : type; }
}
