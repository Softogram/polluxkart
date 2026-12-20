package boundaryfixtures.bad.alpha.internal;

import org.springframework.transaction.event.TransactionalEventListener;

class ListensByAnotherRoad {
  @TransactionalEventListener(id = "alpha.other_road")
  void on(String event) {}
}
