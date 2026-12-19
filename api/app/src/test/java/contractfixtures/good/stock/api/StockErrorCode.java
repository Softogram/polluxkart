package contractfixtures.good.stock.api;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;

public enum StockErrorCode implements ErrorCode {
  FIRST("stock_not_found"),
  SECOND("warehouse_not_found");

  private final String code;

  StockErrorCode(String code) {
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
