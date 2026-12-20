package com.polluxkart.audit.api;

/**
 * The only values that an entry can hold. What is not here cannot be written down by mistake, so a
 * password, a secret, a name or an address never joins this list.
 */
public enum AuditedField {
  USER_ROLE
}
