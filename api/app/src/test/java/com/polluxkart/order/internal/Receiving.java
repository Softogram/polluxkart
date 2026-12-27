package com.polluxkart.order.internal;

import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Orders that reached their shopper, for the tests of a service that speaks only of what somebody received, such as
 * review (#160). Placed through the checkout, packed, shipped and delivered by the admin's addresses, as {@code
 * DeliveredTest} delivers them, each of one phone: the Galaxy A56 of this helper's own catalog.
 */
public final class Receiving {

  private final Delivering delivering;
  private final OrderWalk walk;
  private final Map<UUID, Cancelling.Shopper> shoppers = new HashMap<>();

  /** Empties the catalog and makes the phone, as every {@code Store} does. */
  public Receiving(ApplicationContext shop, People people, int port) {
    this.delivering = new Delivering(shop, people, port);
    this.walk =
        new OrderWalk(
            shop.getBean(JdbcTemplate.class),
            shop.getBean(PlatformTransactionManager.class),
            shop.getBean(OrderStates.class));
  }

  /** As a new shop has it, for the next test. */
  public void tidyUp() {
    delivering.tidyUp();
  }

  /** The admin who packs, ships and delivers. */
  public Person admin() {
    return delivering.admin;
  }

  /** A new shopper with an address where the shop delivers. */
  public Person shopper() {
    Cancelling.Shopper shopper = delivering.cancelling.shopper();
    shoppers.put(shopper.person().id(), shopper);
    return shopper.person();
  }

  /** An order of the phone in cash, shipped and then marked delivered by the admin's address. */
  public OrderId delivered(Person shopper) {
    return delivering.deliveredInCash(of(shopper)).id();
  }

  /** The same, shipped and not yet delivered. */
  public OrderId shipped(Person shopper) {
    return delivering.shippedInCash(of(shopper)).id();
  }

  /**
   * An order of a version that catalog does not know, walked through the table of moves to this status, such as
   * RETURNED. Its delivery is written quietly, so nobody is told of it.
   */
  public OrderId walkedTo(String status, Person shopper) {
    return walk.at(OrderStatus.valueOf(status), true, new UserId(shopper.id()), Cancelling.ADMIN).id();
  }

  private Cancelling.Shopper of(Person shopper) {
    return Objects.requireNonNull(shoppers.get(shopper.id()), "a shopper of this helper");
  }
}
