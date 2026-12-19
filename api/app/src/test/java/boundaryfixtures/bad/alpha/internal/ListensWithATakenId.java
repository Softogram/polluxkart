package boundaryfixtures.bad.alpha.internal;

import org.springframework.modulith.events.ApplicationModuleListener;

class ListensWithATakenId {
  @ApplicationModuleListener(id = "alpha.email")
  void first(String event) {}

  @ApplicationModuleListener(id = "alpha.email")
  void second(String event) {}
}
