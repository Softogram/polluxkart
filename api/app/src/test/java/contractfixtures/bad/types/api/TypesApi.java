package contractfixtures.bad.types.api;

import java.util.Optional;
import java.util.function.Consumer;

public interface TypesApi {
  Optional<String> find(Consumer<String> callback);
}
