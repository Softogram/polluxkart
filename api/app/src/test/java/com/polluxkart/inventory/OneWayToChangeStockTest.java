package com.polluxkart.inventory;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.polluxkart.inventory.internal.Movement;
import com.polluxkart.inventory.internal.StockMovements;
import com.polluxkart.inventory.internal.persistence.StockBook;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

/**
 * Every movement passes {@link StockMovements}, which publishes StockLow when it made a version run low.
 * A later writer of movements, such as reservations, that called {@link StockBook} itself would let
 * versions run low without anybody hearing of it.
 */
class OneWayToChangeStockTest {

  private static final JavaClasses SHOP =
      new ClassFileImporter()
          .withImportOption(new ImportOption.DoNotIncludeTests())
          .importPackages("com.polluxkart");

  @Test
  void onlyStockMovementsWritesAMovement() {
    noClasses()
        .that()
        .doNotBelongToAnyOf(StockMovements.class)
        .should()
        .callMethod(StockBook.class, "write", Movement.Change.class)
        .because("each movement must pass the check for low stock")
        .check(SHOP);
  }

  /** Otherwise the rule above would hold for a method that nobody calls any more. */
  @Test
  void stockMovementsDoesWriteThem() {
    classes()
        .that()
        .belongToAnyOf(StockMovements.class)
        .should()
        .callMethod(StockBook.class, "write", Movement.Change.class)
        .check(SHOP);
  }
}
