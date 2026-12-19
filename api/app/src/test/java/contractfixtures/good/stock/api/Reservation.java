package contractfixtures.good.stock.api;

/** Either a reservation or a shortfall, never both, so no single sample can fill every field. */
public record Reservation(Outcome outcome, String reservationId, int shortfall) {
  public Reservation {
    if ((outcome == Outcome.RESERVED) != (reservationId != null && shortfall == 0)) {
      throw new IllegalArgumentException("a reservation has an id or a shortfall");
    }
  }
}
