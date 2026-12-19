package boundaryfixtures.good.alpha.internal;

import boundaryfixtures.good.alpha.api.AlphaView;
import boundaryfixtures.good.alpha.internal.persistence.AlphaEntity;
import boundaryfixtures.good.shared.Amount;
import org.springframework.transaction.annotation.Transactional;

public class AlphaService {
  @Transactional
  public AlphaView view(AlphaEntity entity) {
    return new AlphaView(entity.id, new Amount(1));
  }
}
