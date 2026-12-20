package com.polluxkart.catalog.internal;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;
import java.util.Locale;

/** Only admins meet these. */
public enum CatalogErrorCode implements ErrorCode {
  CATEGORY_NOT_FOUND(ErrorCategory.NOT_FOUND, "There is no such category, or no longer"),
  CATEGORY_EXISTS(ErrorCategory.ALREADY_EXISTS, "There is a category with this web address"),
  CATEGORY_TOO_DEEP(
      ErrorCategory.FAILED_PRECONDITION, "A category inside another one cannot hold categories"),
  CATEGORY_IN_USE(ErrorCategory.FAILED_PRECONDITION, "Something still belongs to this category"),
  BRAND_NOT_FOUND(ErrorCategory.NOT_FOUND, "There is no such brand, or no longer"),
  BRAND_EXISTS(ErrorCategory.ALREADY_EXISTS, "There is a brand with this name or web address"),
  SPEC_FIELD_NOT_FOUND(ErrorCategory.NOT_FOUND, "There is no such specification, or no longer"),
  SPEC_FIELD_EXISTS(ErrorCategory.ALREADY_EXISTS, "The category has this specification already"),
  NAME_WITHOUT_LETTERS(
      ErrorCategory.INVALID_ARGUMENT, "The name needs a letter from A to Z or a digit"),
  SPEC_FIELD_CONTRADICTION(
      ErrorCategory.INVALID_ARGUMENT, "These answers do not fit the kind of the specification");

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
