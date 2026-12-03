package ddc.server.model.item;
import java.io.Serializable;

public abstract class Item  implements Serializable {
    private static final long serialVersionUID = 1L;
    protected String itemId;
    protected String name;
    protected String description;
    protected double startingPrice;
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
}
