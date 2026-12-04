package ddc.server.factory;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ddc.server.model.item.Art;
import ddc.server.model.item.Electronics;
import ddc.server.model.item.Item;
import ddc.server.model.item.Vehicle;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ItemFactoryTest {

  @Test
  void testCreateElectronicsWithParams() {
    Map<String, Object> params = new HashMap<>();
    params.put("brand", "Sony");
    params.put("warrantyMonths", 24);

    Item item = ItemFactory.createItem(
        "ELECTRONICS", "E01", "Laptop", "Gaming laptop", 1500.0, params);

    assertNotNull(item);
    assertInstanceOf(Electronics.class, item);
  }

  @Test
  void testCreateElectronicsWithNullParamsAndWhitespaceType() {
    Item item = ItemFactory.createItem(
        "  electronics  ", "E02", "Phone", "Smartphone", 800.0, null);

    assertNotNull(item);
    assertInstanceOf(Electronics.class, item);
  }

  @Test
  void testCreateArtWithParams() {
    Map<String, Object> params = new HashMap<>();
    params.put("artist", "Van Gogh");
    params.put("yearCreated", 1889);

    Item item = ItemFactory.createItem(
        "ART", "A01", "Starry Night", "Oil painting", 5000.0, params);

    assertNotNull(item);
    assertInstanceOf(Art.class, item);
  }

  @Test
  void testCreateArtWithInvalidNumberParam() {
    Map<String, Object> params = new HashMap<>();
    params.put("artist", "Picasso");
    params.put("yearCreated", "not-a-number");

    Item item = ItemFactory.createItem(
        "art", "A02", "Guernica", "Famous painting", 3000.0, params);

    assertNotNull(item);
    assertInstanceOf(Art.class, item);
  }

  @Test
  void testCreateVehicleWithParams() {
    Map<String, Object> params = new HashMap<>();
    params.put("vin", "1HGCM82633A004352");
    params.put("mileage", 12000);

    Item item = ItemFactory.createItem(
        "VEHICLE", "V01", "Civic", "Sedan car", 20000.0, params);

    assertNotNull(item);
    assertInstanceOf(Vehicle.class, item);
  }

  @Test
  void testCreateVehicleWithNullParams() {
    Item item = ItemFactory.createItem(
        "vehicle", "V02", "Camry", "Family car", 25000.0, null);

    assertNotNull(item);
    assertInstanceOf(Vehicle.class, item);
  }

  @Test
  void testCreateItemWithNullTypeThrowsException() {
    IllegalArgumentException exception = assertThrows(
        IllegalArgumentException.class,
        () -> ItemFactory.createItem(null, "X01", "Unknown", "Desc", 100.0, null));

    assertTrue(exception.getMessage().contains("cannot be null"));
  }

  @Test
  void testCreateItemWithUnsupportedTypeThrowsException() {
    IllegalArgumentException exception = assertThrows(
        IllegalArgumentException.class,
        () -> ItemFactory.createItem("FURNITURE", "X02", "Chair", "Wood", 100.0, null));

    assertTrue(exception.getMessage().contains("Unsupported item type"));
  }

  @Test
  void testInstantiateFactory() {
    assertNotNull(new ItemFactory());
  }
}
