package boundaryfixtures.bad.alpha.internal;

import org.springframework.modulith.events.ApplicationModuleListener;

class ListensWithoutAnId {
  @ApplicationModuleListener
  void on(String event) {}
}
