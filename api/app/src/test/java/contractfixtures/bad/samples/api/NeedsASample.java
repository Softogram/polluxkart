package contractfixtures.bad.samples.api;

public record NeedsASample(String digits) {
  public NeedsASample {
    if (!digits.matches("[0-9]+")) {
      throw new IllegalArgumentException("only digits");
    }
  }
}
