package com.polluxkart.audit.api;

/**
 * Everything that is written down. A feature adds its own here. The name is kept for years, so it never
 * changes. It begins with what the action was done to, which the subject of the entry names.
 */
public enum AuditedAction {
  /** By somebody who is signed in and knows the old one. */
  USER_PASSWORD_CHANGED,
  /** With a link by email. */
  USER_PASSWORD_RESET,
  /** From now on somebody can open the account with Google. */
  USER_LINKED_TO_GOOGLE,
  /** One device or all others were signed out from another one. */
  USER_DEVICES_SIGNED_OUT,
  /** Their phone shows the codes from now on. */
  USER_AUTHENTICATOR_SET_UP,
  /** They lost their phone, and set up another one when they sign in. */
  USER_AUTHENTICATOR_REMOVED,
  /** Too many wrong codes, by somebody who knows the password. */
  USER_CODES_BLOCKED,
  /** Their role changed, and from now on they may use the admin area. */
  USER_MADE_ADMIN,
  /** Too many wrong passwords. Without a subject, the address has no account. */
  USER_SIGN_IN_BLOCKED,
  /** An admin closed a shopper's account. Nobody can sign in with it until it is enabled again. */
  USER_DISABLED,
  /** An admin opened a closed account again. */
  USER_ENABLED,
  /** Their role changed back, and from now on they may not use the admin area. */
  USER_ADMIN_REMOVED,
  /** The shopper asked for offers and news by email, on their account page. */
  USER_MARKETING_EMAILS_ALLOWED,
  /** The shopper stopped offers and news by email. The earlier yes stays recorded with its end. */
  USER_MARKETING_EMAILS_STOPPED,
  /** The shopper or admin downloaded a copy of their data on their account page (#166). */
  USER_DATA_EXPORTED,
  /** The shopper deleted their account for good (#167). The entry names its number, which leads to nobody any more. */
  USER_DELETED,
  CATEGORY_ADDED,
  CATEGORY_CHANGED,
  /** With all its specifications, which have no entries of their own. */
  CATEGORY_DELETED,
  SPEC_FIELD_ADDED,
  /** Another order is not written down. */
  SPEC_FIELD_CHANGED,
  SPEC_FIELD_DELETED,
  BRAND_ADDED,
  BRAND_RENAMED,
  BRAND_DELETED,
  PICTURE_UPLOADED,
  PRODUCT_ADDED,
  PRODUCT_CHANGED,
  PRODUCT_PUBLISHED,
  PRODUCT_ARCHIVED,
  PRODUCT_DELETED,
  SKU_ADDED,
  SKU_CHANGED,
  SKU_DELETED,
  /** The sentence in the bar above the header of every page (#438). It has no subject. */
  NEWS_BAR_CHANGED,
  /** New units of a version arrived. The subject is the version. */
  STOCK_RECEIVED,
  /** An admin corrected the number of a version, with a cause. */
  STOCK_ADJUSTED,
  /** What "low" means for the whole shop. It has no subject. */
  LOW_STOCK_LIMIT_CHANGED,
  /**
   * Whether and in how many days the shop delivered to a state. The subject is the state, such as GOA. Only
   * entries from before #327 have it: delivery areas replaced the zones of the states.
   */
  DELIVERY_ZONE_CHANGED,
  /** An admin added a delivery area. The subject is its id. */
  DELIVERY_AREA_ADDED,
  /** Its name, what it covers, or what shoppers there read. The subject is its id. */
  DELIVERY_AREA_CHANGED,
  /** Its pincodes answer to the next area that covers them. The subject is its id. */
  DELIVERY_AREA_REMOVED,
  /** The order of the delivery areas, which decides which one answers for a pincode. It has no subject. */
  DELIVERY_AREAS_REORDERED,
  /** Somebody imported the India Post directory, and it changed something. It has no subject. */
  PINCODES_IMPORTED,
  /** An admin added a courier. The subject is its id. */
  COURIER_ADDED,
  /** Its name or its tracking page. The subject is its id. */
  COURIER_CHANGED,
  /** It is no longer offered for new parcels. Those that it carried keep their links. */
  COURIER_HIDDEN,
  /** It is offered for new parcels again. */
  COURIER_OFFERED,
  /** What an order pays for delivery, and from which value it is delivered free. It has no subject. */
  DELIVERY_FEE_CHANGED,
  /**
   * When an order may be paid in cash: the highest total, the most of open cash orders of one shopper, and the fee for
   * cash (#134). It has no subject.
   */
  CASH_ON_DELIVERY_RULE_CHANGED,
  /**
   * An order moved from one status to the next (#146), by an admin, its shopper or the shop itself. The subject is
   * the order's number, such as PK2612-00042.
   */
  ORDER_STATUS_CHANGED,
  /**
   * An admin recorded that the courier paid the shop the cash of an order paid in cash on delivery (#150). The subject
   * is the order's number.
   */
  ORDER_CASH_COLLECTED,
  /**
   * An admin recorded that the shop paid back the cash of a returned order paid in cash on delivery (#402), and its
   * payment became REFUNDED. The subject is the order's number. It never names where the money went.
   */
  ORDER_CASH_PAID_BACK,
  /**
   * An admin corrected the tracking number of an order's parcel on its way (#453): the sale's or its replacement's.
   * The subject is the order's number, and the change names both numbers.
   */
  ORDER_TRACKING_CORRECTED,
  /** An admin made a coupon (#162). The subject is its id. */
  COUPON_ADDED,
  /** What it takes off, from which order, when, or how often. The subject is its id. */
  COUPON_CHANGED,
  /** Checkout refuses it from now on. Orders that used it keep it. */
  COUPON_PAUSED,
  /** Checkout takes it again. */
  COUPON_RESUMED,
  /** What every invoice prints about the shop, or the state that decides which GST it charges (#154). No subject. */
  TAX_SETTINGS_CHANGED,
  /** The picture of the signature on every invoice (#154). It has no subject. */
  TAX_SIGNATURE_CHANGED,
  /** How shoppers reach customer care and the grievance officer, which every page shows (#171). No subject. */
  SELLER_CONTACT_CHANGED,
  /** An admin downloaded the numbers of a month or a quarter for the accountant (#158). It has no subject. */
  GSTR1_EXPORTED,
  /**
   * An admin let everybody read a shopper's review on its product's page (#161), also one that was not published
   * before. The subject is the review's id.
   */
  REVIEW_PUBLISHED,
  /** An admin did not publish a review that waited, or gave another reason for it. The subject is its id. */
  REVIEW_REJECTED,
  /** An admin took a published review down, with a reason. The subject is its id. */
  REVIEW_TAKEN_DOWN
}
