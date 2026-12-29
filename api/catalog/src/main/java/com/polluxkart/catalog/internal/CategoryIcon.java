package com.polluxkart.catalog.internal;

/**
 * What the icon of a category shows, in our own words. The website draws each with a drawing of its own, and the
 * database knows the same list ({@code categories_icon_known}). A category without an icon shows a parcel.
 */
public enum CategoryIcon {
  PHONE,
  TABLET,
  LAPTOP,
  /** Desktops and monitors. */
  COMPUTER,
  /** Headphones and earbuds. */
  HEADPHONES,
  SPEAKER,
  TELEVISION,
  CAMERA,
  GAMING,
  /** Smartwatches and bands. */
  SMARTWATCH,
  CHARGER,
  POWER_BANK,
  CABLE,
  STORAGE,
  NETWORKING,
  PRINTER,
  /** Keyboards and mice. */
  KEYBOARD,
  SMART_HOME,
  SECURITY_CAMERA,
  KITCHEN,
  REFRIGERATOR,
  WASHING_MACHINE,
  /** Air conditioners and coolers. */
  AIR_CONDITIONER,
  FAN
}
