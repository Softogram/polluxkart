package contractfixtures.bad.types.api;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;

public record ForbiddenTypes<T>(
    double rupees,
    float rating,
    BigDecimal tax,
    Optional<String> note,
    Map<String, Object> extras,
    Map<Integer, String> byNumber,
    Object anything,
    Stream<String> lines,
    byte[] file,
    HttpStatus status,
    List<StringBuilder> insideAList,
    T generic) {}
