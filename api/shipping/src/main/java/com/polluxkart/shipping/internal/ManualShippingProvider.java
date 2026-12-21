package com.polluxkart.shipping.internal;

import org.springframework.stereotype.Component;

/**
 * The shop books the courier itself, and an admin writes down the tracking number (owner decision,
 * 2026-09-13). The link comes from the courier's tracking page.
 */
@Component
class ManualShippingProvider implements ShippingProvider {

  @Override
  public Tracking tracking(Courier courier, TrackingNumber number) {
    TrackingPage page = courier.page();
    return new Tracking(courier.name(), number.value(), page == null ? null : page.linkFor(number));
  }
}
