package contractfixtures.bad.lossy.api;

/** Looks harmless, and sends the mask instead of the value. */
public record MasksItsValue(String email) {
  @Override
  public String email() {
    return "***";
  }
}
