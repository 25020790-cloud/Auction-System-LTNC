package ddc.server.model.item;
import java.io.Serializable;

public abstract class Item  implements Serializable {
    private static final long serialVersionUID = 1L;
    public static final int MAX_IMAGE_SIZE_BYTES = 5 * 1024 * 1024;
    protected String itemId;
    protected String name;
    protected String description;
    protected double startingPrice;
    private byte[] imageData;
    public Item(String itemId, String name, String description, double startingPrice){
        this.itemId = itemId;
        this.name = name;
        this.description = description;
        this.startingPrice = startingPrice;
    }
    public abstract String getInfo();
    public abstract String getType();

    public String getName() {
        return name;
    }

    public String getItemId() {
        return itemId;
    }

    public String getDescription() {
        return description;
    }

    public double getStartingPrice() {
        return startingPrice;
    }

    public byte[] getImageData() {
        return imageData == null ? null : imageData.clone();
    }

    public void setImageData(byte[] imageData) {
        if (imageData != null && imageData.length > MAX_IMAGE_SIZE_BYTES) {
            throw new IllegalArgumentException("Ảnh không được vượt quá 5 MB.");
        }
        this.imageData = imageData == null ? null : imageData.clone();
    }
}
