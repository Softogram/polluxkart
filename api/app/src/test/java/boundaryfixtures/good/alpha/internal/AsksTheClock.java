package boundaryfixtures.good.alpha.internal;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

class AsksTheClock {
  LocalDate today(Clock clock) {
    return LocalDate.now(clock.withZone(ZoneId.of("Asia/Kolkata")));
  }
}
