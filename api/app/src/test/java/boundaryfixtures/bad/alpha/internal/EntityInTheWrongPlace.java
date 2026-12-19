package boundaryfixtures.bad.alpha.internal;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;

@Entity
class EntityInTheWrongPlace {
  @Id String id;
}
