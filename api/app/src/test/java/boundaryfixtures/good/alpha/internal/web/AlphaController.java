package boundaryfixtures.good.alpha.internal.web;

import boundaryfixtures.good.alpha.api.AlphaView;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AlphaController {
  @GetMapping("/alpha")
  List<AlphaView> all() {
    return List.of();
  }
}
