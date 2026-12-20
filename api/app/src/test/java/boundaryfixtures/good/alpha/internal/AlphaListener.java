package boundaryfixtures.good.alpha.internal;

import boundaryfixtures.good.alpha.api.AlphaHappened;
import org.springframework.modulith.events.ApplicationModuleListener;

class AlphaListener {
  @ApplicationModuleListener(id = "alpha.email")
  void sendEmail(AlphaHappened event) {}

  @ApplicationModuleListener(id = "alpha.audit")
  void writeAudit(AlphaHappened event) {}
}
