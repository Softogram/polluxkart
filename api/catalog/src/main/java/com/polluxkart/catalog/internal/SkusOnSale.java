package com.polluxkart.catalog.internal;

import com.polluxkart.catalog.internal.persistence.Skus;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * Every version that shoppers can buy, for admins, in the order of their ids. The page of low stock reads
 * them all and asks inventory for their numbers, because inventory does not know which versions are on
 * sale, and a version that never had stock has no numbers there at all.
 */
@Service
public class SkusOnSale {

  private final Skus skus;

  SkusOnSale(Skus skus) {
    this.skus = skus;
  }

  /**
   * One query, however many there are. A version that is added while somebody reads the pages has a
   * larger id, so it comes on a later page, and nothing is missed or comes twice.
   *
   * @param after the id of the last version of the page before, or null for the first page
   */
  public Page after(@Nullable UUID after, int size) {
    // One more than asked for says whether there is another page.
    List<SkuOnSale> found = skus.onSale(after, size + 1);
    return found.size() > size
        ? new Page(new ArrayList<>(found.subList(0, size)), false)
        : new Page(found, true);
  }

  public record Page(List<SkuOnSale> items, boolean isLast) {}
}
