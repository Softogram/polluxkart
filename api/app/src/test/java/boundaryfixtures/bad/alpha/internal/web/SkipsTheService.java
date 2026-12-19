package boundaryfixtures.bad.alpha.internal.web;

import boundaryfixtures.bad.alpha.internal.persistence.AlphaRepository;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SkipsTheService {
  AlphaRepository repository;
}
