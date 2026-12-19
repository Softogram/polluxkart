package contractfixtures.good.stock.api;

import com.polluxkart.shared.SkuId;
import java.util.List;

/** A contract that follows every rule, so the check has something to accept. */
public interface StockApi {
  List<StockLevel> levels(List<SkuId> skus);

  Reservation reserve(SkuId sku, int quantity);

  void deliverTo(Pincode pincode);
}
