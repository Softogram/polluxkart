package contractfixtures.bad.samples.api;

import java.util.List;

public record HalfFilled(
    String filled, String missing, boolean flag, int count, List<String> lines) {}
