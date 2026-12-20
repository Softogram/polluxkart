package boundaryfixtures.bad.alpha.internal;

import org.springframework.context.event.EventListener;

class ListensInsideTheChange {
  @EventListener
  void on(String event) {}
}
