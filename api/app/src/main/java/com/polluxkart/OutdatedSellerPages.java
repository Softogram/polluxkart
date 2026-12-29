package com.polluxkart;

import com.polluxkart.catalog.api.SellerOutdated;
import com.polluxkart.invoice.api.SellerChanged;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Brings invoice's news of other seller details to catalog, which tells the website (#171). Invoice may not hear
 * catalog (Rule 7), and the program may hear everybody, so it passes the news on and adds no rule of its own. A second
 * delivery only makes the website ask once more.
 */
@Component
class OutdatedSellerPages {

  private final ApplicationEventPublisher events;

  OutdatedSellerPages(ApplicationEventPublisher events) {
    this.events = events;
  }

  /** In a transaction of its own, so catalog's news is kept until catalog acted on it. */
  @ApplicationModuleListener(id = "app.seller_changed")
  void on(SellerChanged event) {
    events.publishEvent(new SellerOutdated(event.changedAt()));
  }
}
