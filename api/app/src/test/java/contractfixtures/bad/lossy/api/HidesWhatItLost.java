package contractfixtures.bad.lossy.api;

import com.fasterxml.jackson.annotation.JsonIgnore;

/** Leaves a field behind and then claims that nothing changed. */
public record HidesWhatItLost(String kept, @JsonIgnore String lost) {
  @Override
  public boolean equals(Object other) {
    return other instanceof HidesWhatItLost that && kept.equals(that.kept);
  }

  @Override
  public int hashCode() {
    return kept.hashCode();
  }
}
