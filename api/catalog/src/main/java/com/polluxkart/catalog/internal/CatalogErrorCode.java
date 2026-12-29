package com.polluxkart.catalog.internal;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;
import java.util.Locale;

/** Only admins meet these, except for what does not exist and for products that do not go together. */
public enum CatalogErrorCode implements ErrorCode {
  CATEGORY_NOT_FOUND(ErrorCategory.NOT_FOUND, "There is no such category, or no longer"),
  CATEGORY_EXISTS(ErrorCategory.ALREADY_EXISTS, "There is a category with this web address"),
  CATEGORY_TOO_DEEP(
      ErrorCategory.FAILED_PRECONDITION, "A category inside another one cannot hold categories"),
  CATEGORY_IN_USE(ErrorCategory.FAILED_PRECONDITION, "Something still belongs to this category"),
  CATEGORY_LOOK_ONLY_AT_THE_TOP(
      ErrorCategory.FAILED_PRECONDITION,
      "Only a category at the top has a picture and an icon"),
  CATEGORY_PICTURE_UNKNOWN(ErrorCategory.INVALID_ARGUMENT, "There is no such picture"),
  BRAND_NOT_FOUND(ErrorCategory.NOT_FOUND, "There is no such brand, or no longer"),
  BRAND_IN_USE(ErrorCategory.FAILED_PRECONDITION, "A product has this brand"),
  BRAND_EXISTS(ErrorCategory.ALREADY_EXISTS, "There is a brand with this name or web address"),
  SPEC_FIELD_NOT_FOUND(ErrorCategory.NOT_FOUND, "There is no such specification, or no longer"),
  SPEC_FIELD_IN_USE(
      ErrorCategory.FAILED_PRECONDITION, "A product has a value for this specification"),
  SPEC_FIELD_EXISTS(ErrorCategory.ALREADY_EXISTS, "The category has this specification already"),
  NAME_WITHOUT_LETTERS(
      ErrorCategory.INVALID_ARGUMENT, "The name needs a letter from A to Z or a digit"),
  SPEC_FIELD_CONTRADICTION(
      ErrorCategory.INVALID_ARGUMENT, "These answers do not fit the kind of the specification"),
  SPEC_VALUE_WRONG(
      ErrorCategory.INVALID_ARGUMENT, "A value does not fit the specification that it is for"),
  PRODUCT_NOT_FOUND(ErrorCategory.NOT_FOUND, "There is no such product, or no longer"),
  PRODUCT_EXISTS(
      ErrorCategory.ALREADY_EXISTS, "There is a product with this name or web address"),
  PRODUCT_CATEGORY_FIXED(
      ErrorCategory.FAILED_PRECONDITION, "The product has specifications of its category"),
  PRODUCT_PICTURES_WRONG(
      ErrorCategory.INVALID_ARGUMENT, "A picture is unknown, twice in the list or of no version"),
  PRODUCT_INCOMPLETE(
      ErrorCategory.FAILED_PRECONDITION, "Something is missing that shoppers must see"),
  PRODUCT_NOT_PUBLISHED(ErrorCategory.FAILED_PRECONDITION, "Shoppers have never seen this product"),
  PRODUCTS_NOT_COMPARABLE(
      ErrorCategory.FAILED_PRECONDITION, "These products do not stand in the same category"),
  PRODUCT_WAS_SHOWN(
      ErrorCategory.FAILED_PRECONDITION, "Shoppers have seen this product, so it stays"),
  SKU_NOT_FOUND(ErrorCategory.NOT_FOUND, "There is no such version, or no longer"),
  SKU_EXISTS(ErrorCategory.ALREADY_EXISTS, "The product has a version with these choices"),
  SKU_CODE_EXISTS(ErrorCategory.ALREADY_EXISTS, "Another version has this code"),
  SKU_OPTIONS_WRONG(
      ErrorCategory.INVALID_ARGUMENT, "A version needs one choice for each specification of its kind"),
  PRICE_ABOVE_MRP(ErrorCategory.INVALID_ARGUMENT, "The price is higher than the MRP");

  private final ErrorCategory category;
  private final String title;

  CatalogErrorCode(ErrorCategory category, String title) {
    this.category = category;
    this.title = title;
  }

  @Override
  public String code() {
    return name().toLowerCase(Locale.ROOT);
  }

  @Override
  public ErrorCategory category() {
    return category;
  }

  @Override
  public String title() {
    return title;
  }
}
