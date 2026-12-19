package contractfixtures.good.stock.api;

import com.polluxkart.shared.SkuId;

/** An event. No method mentions it, and it still has to cross. */
public record StockRanOut(SkuId sku) {}
