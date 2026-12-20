package errorcodefixtures;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;

enum CartError implements ErrorCode {
  SOLD_OUT("sold_out", "Sold out"),
  MISSHAPEN("SoldOut", "Sold out"),
  EMPTY("cart_empty", " ");

  private final String code;
  private final String title;

  CartError(String code, String title) {
    this.code = code;
    this.title = title;
  }

  @Override
  public String code() {
    return code;
  }

  @Override
  public ErrorCategory category() {
    return ErrorCategory.FAILED_PRECONDITION;
  }

  @Override
  public String title() {
    return title;
  }
}
