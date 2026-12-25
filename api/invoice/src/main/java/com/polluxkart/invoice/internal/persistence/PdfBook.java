package com.polluxkart.invoice.internal.persistence;

import com.polluxkart.shared.OrderId;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Which file holds the PDF of each invoice, or of each credit note. */
public interface PdfBook {

  /**
   * An issued paper.
   *
   * @param sha256 of its PDF. Null while it has none
   */
  record Found(UUID id, String number, @Nullable String sha256) {}

  /** The one of this order. */
  Optional<Found> of(OrderId order);

  /** The one with this number, such as PK/26-27/000123. */
  Optional<Found> numbered(String number);

  /**
   * Writes down which file holds the PDF. The first one stays.
   *
   * @return the SHA-256 of the one that holds
   */
  String save(UUID id, String sha256, Instant storedAt);
}
