package contractfixtures.bad.errors.api;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;

public enum RepeatedErrorCode implements ErrorCode {
  FIRST("stock_not_found"),
  SECOND("stock_not_found");

  private final String code;

  RepeatedErrorCode(String code) {
    this.code = code;
  }

  @Override
  public String code() {
    return code;
  }

  @Override
  public ErrorCategory category() {
    return ErrorCategory.NOT_FOUND;
  }

  @Override
  public String title() {
    return "Stock was not found";
  }
}
