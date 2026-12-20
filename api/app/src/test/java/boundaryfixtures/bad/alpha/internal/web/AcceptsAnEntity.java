package boundaryfixtures.bad.alpha.internal.web;

import boundaryfixtures.bad.alpha.internal.persistence.AlphaEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AcceptsAnEntity {
  @PostMapping("/overwrite")
  void save(AlphaEntity entity) {}
}
