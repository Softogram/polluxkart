package com.polluxkart.shipping.internal;

/** Whether admins may choose a courier for a new parcel. */
public enum CourierStatus {
  OFFERED,
  /** Not offered for new parcels. Those that it carried keep their tracking links. */
  HIDDEN
}
