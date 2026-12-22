package com.polluxkart.audit.api;

/**
 * The only values that an entry can hold. What is not here cannot be written down by mistake, so a
 * password, a secret, the name of a person or an address never joins this list.
 */
public enum AuditedField {
  USER_ROLE,
  /** ACTIVE, or DISABLED when nobody can sign in with the account. */
  USER_STATUS,
  CATEGORY_NAME,
  /** The id of the category that it stands in. */
  CATEGORY_PARENT,
  HSN_CODE,
  /** In hundredths of a percent. */
  GST_RATE,
  SPEC_LABEL,
  SPEC_GROUP,
  SPEC_UNIT,
  SPEC_CHOICES,
  SPEC_FILTERABLE,
  SPEC_COMPARABLE,
  SPEC_VARIANT,
  BRAND_NAME,
  PRODUCT_NAME,
  PRODUCT_CATEGORY,
  PRODUCT_BRAND,
  MODEL_NUMBER,
  DESCRIPTION,
  WARRANTY_MONTHS,
  COUNTRY_OF_ORIGIN,
  MAKER,
  /** How many are in one box. */
  PIECES,
  PICTURES,
  SPEC_VALUES,
  SKU_CODE,
  MRP_PAISE,
  PRICE_PAISE,
  WEIGHT_GRAMS,
  SKU_ACTIVE,
  SKU_OPTIONS,
  /** Units of a version in the shop. */
  STOCK_ON_HAND,
  /** Why an admin adjusted it, such as DAMAGED. Never the note, which an admin typed. */
  STOCK_CAUSE,
  /** A version runs low when this many or fewer can still be sold. */
  LOW_STOCK_LIMIT,
  /** What shoppers of a delivery area read, such as IN_DAYS or NOT_DELIVERED. */
  DELIVERY_RULE,
  /** The days of a delivery area, such as "2 to 4". */
  DELIVERY_DAYS,
  /** "yes" where shoppers may pay the courier in cash, and nothing where they may not. */
  CASH_ON_DELIVERY,
  /** The name of a delivery area. */
  AREA_NAME,
  /** What a delivery area covers, such as "states GOA; 3 pincodes: 226001, 226002, 226003". */
  AREA_COVERS,
  /** The names of the delivery areas in their order, or FIRST or LAST for where a new one went. */
  AREA_ORDER,
  /** How many pincodes the shop knows. */
  PINCODES,
  /** How many pincodes an import gave another district or state. */
  PINCODES_CHANGED,
  /** The name of a courier, which shoppers read. */
  COURIER_NAME,
  /** A courier's tracking page, with {number} where the tracking number goes. */
  TRACKING_PAGE,
  /** OFFERED, or HIDDEN when a courier is not offered for new parcels. */
  COURIER_STATUS,
  /** What an order pays for delivery, GST included. 0 when delivery is free for every order. */
  DELIVERY_FEE_PAISE,
  /** An order whose goods come to this much or more is delivered free. Nothing when there is no such amount. */
  FREE_DELIVERY_FROM_PAISE,
  /** The most that one order may cost when it is paid in cash, every fee included. */
  CASH_MOST_TOTAL_PAISE,
  /** How many orders paid in cash one shopper may have on their way at once. */
  CASH_OPEN_ORDERS_MOST,
  /** What paying in cash adds to an order, GST included. 0 for none. */
  CASH_FEE_PAISE,
  /** Where the goods of an order are, such as CONFIRMED or SHIPPED. Never the note of a move, which a person typed. */
  ORDER_STATUS
}
