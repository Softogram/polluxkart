package com.polluxkart.audit.api;

/**
 * The only values that an entry can hold. What is not here cannot be written down by mistake, so a
 * password, a secret, the name of a person or an address never joins this list. The shop's own legal name and
 * registered address are in it, because the law has every invoice show them to everybody.
 */
public enum AuditedField {
  USER_ROLE,
  /** ACTIVE, or DISABLED when nobody can sign in with the account. */
  USER_STATUS,
  CATEGORY_NAME,
  /** The id of the category that it stands in. */
  CATEGORY_PARENT,
  /** The name of what its icon shows, such as PHONE. */
  CATEGORY_ICON,
  /** The id of its picture in the media service. */
  CATEGORY_PICTURE,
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
  /** The sentence in the bar above the header, which every page shows. Never what a shopper typed. */
  NEWS_BAR_SENTENCE,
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
  ORDER_STATUS,
  /** Where the money of an order is, such as COD_PENDING or COD_COLLECTED (#150). */
  ORDER_PAYMENT_STATUS,
  /** The tracking number of an order's parcel, as the courier gave it (#453). */
  TRACKING_NUMBER,
  /**
   * The day of India on which the courier delivered an order or its replacement, as an admin gave it, such as
   * 2027-01-02 (#455). The entry's own moment is when the admin recorded it.
   */
  ORDER_DELIVERED_ON,
  /** The code of a coupon, in capitals, which never changes. */
  COUPON_CODE,
  /** PERCENT for a share of the goods, FIXED for an amount. */
  COUPON_KIND,
  /** The share of the goods that a PERCENT coupon takes off, in whole percent. */
  COUPON_PERCENT,
  /** What a FIXED coupon takes off, GST included. */
  COUPON_AMOUNT_PAISE,
  /** The goods of an order must come to this much or more. Nothing when there is no minimum. */
  COUPON_MINIMUM_ORDER_PAISE,
  /** The most that a PERCENT coupon takes off one order. Nothing when there is no such limit. */
  COUPON_MAXIMUM_DISCOUNT_PAISE,
  /** The first day in India on which it can be used, such as 2026-12-25. */
  COUPON_STARTS_ON,
  /** The last day in India on which it can be used. Nothing for no end. */
  COUPON_ENDS_ON,
  /** How many orders may use it at all. Nothing for no limit. */
  COUPON_TOTAL_LIMIT,
  /** How many orders of one shopper may use it. */
  COUPON_PER_SHOPPER_LIMIT,
  /** ACTIVE, or PAUSED when checkout refuses it. */
  COUPON_STATUS,
  /** Under which the shop is registered for GST, as every invoice prints it. */
  LEGAL_NAME,
  /** The shop's own GST registration number. */
  GSTIN,
  /** The shop's own, in one line and without the state, which is {@link #SHOP_STATE}. */
  REGISTERED_ADDRESS,
  /** Where the shop is registered, such as UTTAR_PRADESH, which decides the GST of every sale. */
  SHOP_STATE,
  /** What every invoice number begins with. */
  INVOICE_PREFIX,
  /** Names the picture of the signature, and never shows it. */
  SIGNATURE_SHA256,
  /** Where shoppers write to customer care and to the grievance officer, as every page shows it. */
  SUPPORT_EMAIL,
  /** The mobile number of customer care and of the grievance officer, its 10 digits, as every page shows it. */
  SUPPORT_PHONE,
  /** Who handles complaints, as every page names them. */
  GRIEVANCE_OFFICER_NAME,
  /** The job title of the grievance officer, such as Proprietor. */
  GRIEVANCE_OFFICER_DESIGNATION,
  /** The month or the months of an export for the accountant, such as 2026-12 or "2026-10 to 2026-12". */
  EXPORTED_PERIOD,
  /** PENDING, PUBLISHED or REJECTED: never the words of the review. */
  REVIEW_STATUS,
  /** Why a review is not published, one of four fixed words such as PERSONAL_DETAILS: never anything typed. */
  REVIEW_REJECTION_REASON
}
