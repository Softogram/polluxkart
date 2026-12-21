package com.polluxkart.inventory.internal;

import com.polluxkart.inventory.api.StockLow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/**
 * Writes one line into the log for each version that ran low, after the movement is saved. An alarm, or
 * the dashboard, can count those lines later. Admins see the versions on the page of low stock.
 */
@Component
class NoteStockLow {

  private static final Logger LOG = LoggerFactory.getLogger(NoteStockLow.class);

  @ApplicationModuleListener(
      id = "inventory.note_stock_low",
      propagation = Propagation.NOT_SUPPORTED)
  void on(StockLow event) {
    LOG.atInfo()
        .addKeyValue("event", "stock_low")
        .addKeyValue("skuId", event.sku().value())
        .addKeyValue("available", event.available())
        .addKeyValue("limit", event.limit())
        .addKeyValue("movementId", event.movement())
        .log("a version runs low");
  }
}
