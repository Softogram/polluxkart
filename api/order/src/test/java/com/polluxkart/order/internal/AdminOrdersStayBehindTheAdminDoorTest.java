package com.polluxkart.order.internal;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.order.internal.persistence.OrdersForAdmins;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Every order of every shopper, with their addresses, is read for admins only (#147). The controller of {@code
 * /api/v1/admin/orders} is the one door: the API lets only an admin with the code through any address below {@code
 * /api/v1/admin/}. So no other class may use {@link AdminOrders}, and nothing but it may use {@link OrdersForAdmins}:
 * a controller for shoppers, or a listener, that did would be a second door to every shopper's address.
 */
class AdminOrdersStayBehindTheAdminDoorTest {

  private static final String THE_DOOR = "com.polluxkart.order.internal.web.AdminOrderController";

  private static final JavaClasses SHOP =
      new ClassFileImporter()
          .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
          .importPackages("com.polluxkart");

  /** No class but the door, and the service and the reader themselves, uses the service. */
  private static final ArchRule ONLY_THE_DOOR_USES_THE_SERVICE =
      noClasses()
          .that()
          .haveNameNotMatching(itselfOrInside(THE_DOOR))
          .and()
          .haveNameNotMatching(itselfOrInside(AdminOrders.class.getName()))
          .and()
          .haveNameNotMatching(itselfOrInside(OrdersForAdmins.class.getName()))
          .should()
          .dependOnClassesThat()
          .haveFullyQualifiedName(AdminOrders.class.getName())
          .because("only the controller of /api/v1/admin/orders may read every order");

  /** No class but the service, and the reader itself, uses the reader. */
  private static final ArchRule ONLY_THE_SERVICE_USES_THE_READER =
      noClasses()
          .that()
          .haveNameNotMatching(itselfOrInside(AdminOrders.class.getName()))
          .and()
          .haveNameNotMatching(itselfOrInside(OrdersForAdmins.class.getName()))
          .should()
          .dependOnClassesThat()
          .haveFullyQualifiedName(OrdersForAdmins.class.getName())
          .because("its queries name no shopper, so only the service for admins may ask them");

  @Test
  void findsTheDoorTheServiceAndTheReader() {
    assertThat(SHOP.stream().map(JavaClass::getName))
        .as("a rule over classes that it never found would pass by testing nothing")
        .contains(THE_DOOR, AdminOrders.class.getName(), OrdersForAdmins.class.getName());
  }

  @Test
  void onlyTheControllerForAdminsUsesTheService() {
    ONLY_THE_DOOR_USES_THE_SERVICE.check(SHOP);
  }

  @Test
  void onlyTheServiceUsesTheReader() {
    ONLY_THE_SERVICE_USES_THE_READER.check(SHOP);
  }

  @Test
  void eachRuleRefusesASecondDoor() {
    assertThat(
            ONLY_THE_DOOR_USES_THE_SERVICE
                .evaluate(new ClassFileImporter().importClasses(ShoppersDoor.class))
                .hasViolation())
        .as("a class beside the door that reads every order")
        .isTrue();
    assertThat(
            ONLY_THE_SERVICE_USES_THE_READER
                .evaluate(new ClassFileImporter().importClasses(Shortcut.class))
                .hasViolation())
        .as("a class that reads every order without the service")
        .isTrue();
    assertThat(
            ONLY_THE_DOOR_USES_THE_SERVICE
                .evaluate(new ClassFileImporter().importClasses(Elsewhere.class))
                .hasViolation())
        .as("a class that uses neither")
        .isFalse();
  }

  /** The class, and the classes inside it, such as its records. */
  private static String itselfOrInside(String name) {
    return Pattern.quote(name) + "(\\$.*)?";
  }

  /** A made-up controller for shoppers that reads every order. */
  @SuppressWarnings("unused")
  static class ShoppersDoor {
    private AdminOrders orders;
  }

  /** A made-up class that reads every order without the service. */
  @SuppressWarnings("unused")
  static class Shortcut {
    private OrdersForAdmins orders;
  }

  /** A made-up class that reads the orders of one shopper only. */
  @SuppressWarnings("unused")
  static class Elsewhere {
    private ShopperOrders orders;
  }
}
