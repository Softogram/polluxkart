package contractfixtures.good.stock.api;

import com.polluxkart.shared.Money;
import com.polluxkart.shared.SkuId;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** One field of every type a contract may use, and a list of itself. */
public record StockLevel(
    SkuId sku,
    String name,
    boolean tracked,
    int available,
    long everSold,
    Boolean fragile,
    Integer lowAt,
    Long supplierNumber,
    Outcome lastOutcome,
    Instant countedAt,
    LocalDate nextDelivery,
    UUID batch,
    Money price,
    List<String> shelves,
    Map<String, Money> priceByRegion,
    List<StockLevel> parts) {}
