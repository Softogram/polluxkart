package com.polluxkart.audit.api;

/**
 * The only values that an entry can hold. What is not here cannot be written down by mistake, so a
 * password, a secret, the name of a person or an address never joins this list.
 */
public enum AuditedField {
  USER_ROLE,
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
  BRAND_NAME
}
