package contractfixtures.good.stock.api;

/** Refuses most text, so it needs a sample written by hand. */
public record Pincode(String digits) {
  public Pincode {
    if (!digits.matches("[1-9][0-9]{5}")) {
      throw new IllegalArgumentException("a pincode has six digits");
    }
  }
}
