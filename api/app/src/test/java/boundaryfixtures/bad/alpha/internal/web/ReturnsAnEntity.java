package boundaryfixtures.bad.alpha.internal.web;

import boundaryfixtures.bad.alpha.internal.persistence.AlphaEntity;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ReturnsAnEntity {
  @GetMapping("/leak")
  List<AlphaEntity> all() {
    return List.of();
  }
}
