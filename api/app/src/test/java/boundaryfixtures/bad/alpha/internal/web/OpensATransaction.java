package boundaryfixtures.bad.alpha.internal.web;

import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RestController;

@RestController
class OpensATransaction {
  @Transactional
  public void change() {}
}
