package com.polluxkart.inventory;

import com.polluxkart.inventory.internal.AreaContent;
import com.polluxkart.inventory.internal.AreaParts;
import com.polluxkart.inventory.internal.AreaParts.Circle;
import com.polluxkart.inventory.internal.AreaParts.District;
import com.polluxkart.inventory.internal.DeliveryRule;
import com.polluxkart.inventory.internal.Point;
import com.polluxkart.shared.IndianState;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;

/** Delivery areas for tests, and the list as a new shop has it, also for the tests of checkout. */
public final class Areas {

  private Areas() {}

  /** Every area but "Everywhere else" goes, and "Everywhere else" is not decided again. */
  public static void asANewShopHasThem(JdbcTemplate database) {
    database.update("DELETE FROM inventory.delivery_areas WHERE NOT everywhere_else");
    database.update(
        """
        UPDATE inventory.delivery_areas
           SET rule = 'NOT_DECIDED', fewest_days = NULL, most_days = NULL, cash_on_delivery = false
         WHERE everywhere_else
        """);
  }

  public static AreaParts states(IndianState... states) {
    return new AreaParts(List.of(states), List.of(), List.of(), List.of());
  }

  static AreaParts district(IndianState state, String name) {
    return new AreaParts(List.of(), List.of(new District(state, name)), List.of(), List.of());
  }

  public static AreaParts pincodes(String... pincodes) {
    return new AreaParts(List.of(), List.of(), List.of(pincodes), List.of());
  }

  static AreaParts circle(String latitude, String longitude, int radiusMetres) {
    return new AreaParts(
        List.of(),
        List.of(),
        List.of(),
        List.of(new Circle(new Point(new BigDecimal(latitude), new BigDecimal(longitude)), radiusMetres)));
  }

  public static AreaContent inDays(String name, AreaParts parts, int fewest, int most, boolean cash) {
    return new AreaContent(name, parts, DeliveryRule.IN_DAYS, fewest, most, cash);
  }

  public static AreaContent notDelivered(String name, AreaParts parts) {
    return new AreaContent(name, parts, DeliveryRule.NOT_DELIVERED, null, null, false);
  }

  /** As the website sends it. A field that is null is left out. */
  static Map<String, Object> form(String name, Map<String, Object> parts, String rule, Integer fewest, Integer most, boolean cash) {
    Map<String, Object> form = new HashMap<>();
    form.put("name", name);
    form.put("parts", parts);
    form.put("rule", rule);
    if (fewest != null) {
      form.put("fewestDays", fewest);
    }
    if (most != null) {
      form.put("mostDays", most);
    }
    form.put("cashOnDelivery", cash);
    return form;
  }

  /** The parts of a form: give the kinds that the area has. */
  static Map<String, Object> parts(Object... kindsAndLists) {
    Map<String, Object> parts = new HashMap<>();
    parts.put("states", List.of());
    parts.put("districts", List.of());
    parts.put("pincodes", List.of());
    parts.put("circles", List.of());
    for (int at = 0; at < kindsAndLists.length; at += 2) {
      parts.put((String) kindsAndLists[at], kindsAndLists[at + 1]);
    }
    return parts;
  }

  /** Degrees given as text go as numbers, as the website sends them. */
  static Map<String, Object> circleOf(Object latitude, Object longitude, Object radiusMetres) {
    Map<String, Object> circle = new HashMap<>();
    circle.put("latitude", latitude instanceof String text ? new BigDecimal(text) : latitude);
    circle.put("longitude", longitude instanceof String text ? new BigDecimal(text) : longitude);
    circle.put("radiusMetres", radiusMetres);
    return circle;
  }

  /** As the directory file has it, with a point for each row, or "NA". */
  public static String file(String... rows) {
    List<String> lines = new ArrayList<>(List.of("pincode,district,statename,latitude,longitude"));
    lines.addAll(List.of(rows));
    return String.join("\n", lines) + "\n";
  }
}
