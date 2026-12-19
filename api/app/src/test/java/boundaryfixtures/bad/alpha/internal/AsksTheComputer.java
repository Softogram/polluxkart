package boundaryfixtures.bad.alpha.internal;

import java.time.LocalDate;
import java.time.ZoneId;

class AsksTheComputer {
  LocalDate today() {
    return LocalDate.now(ZoneId.of("Asia/Kolkata"));
  }
}
