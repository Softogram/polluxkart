package com.polluxkart.inventory.internal.web;

import com.polluxkart.inventory.internal.Cause;
import com.polluxkart.inventory.internal.Movement;
import com.polluxkart.inventory.internal.Reason;
import com.polluxkart.inventory.internal.Stock;
import com.polluxkart.inventory.internal.StockAdmin;
import com.polluxkart.shared.Tidy;
import com.polluxkart.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Where admins keep the stock of each version of a product. There is no address that sets a number: a
 * receipt adds units, an adjustment corrects them, and both stay in the history.
 *
 * <p>A receipt and an adjustment need an {@code Idempotency-Key}, a new UUID for each change that the form
 * keeps when it sends the change again. The same key with the same change gives the same answer, and adds
 * nothing.
 */
@RestController
@RequestMapping("/api/v1/admin/inventory/stock")
class StockAdminController {

  private final StockAdmin stock;

  StockAdminController(StockAdmin stock) {
    this.stock = stock;
  }

  /** Each version that was asked for, also one that has never had any. */
  @GetMapping
  StockList readStockAsAdmin(@Valid StockRequest request) {
    return new StockList(stock.stockOf(request.sku()).stream().map(View::of).toList());
  }

  @PostMapping("/{sku}/receipts")
  @ResponseStatus(HttpStatus.CREATED)
  Written receiveStock(
      @AuthenticationPrincipal UserId admin,
      @PathVariable UUID sku,
      @RequestHeader("Idempotency-Key") UUID idempotencyKey,
      @Valid @RequestBody Receipt form) {
    return Written.of(stock.receive(admin, sku, idempotencyKey, form.quantity(), form.note()));
  }

  @PostMapping("/{sku}/adjustments")
  @ResponseStatus(HttpStatus.CREATED)
  Written adjustStock(
      @AuthenticationPrincipal UserId admin,
      @PathVariable UUID sku,
      @RequestHeader("Idempotency-Key") UUID idempotencyKey,
      @Valid @RequestBody Adjustment form) {
    return Written.of(
        stock.adjust(admin, sku, idempotencyKey, form.change(), form.cause(), form.note()));
  }

  /** The newest first, 50 at a time unless asked otherwise. */
  @GetMapping("/{sku}/movements")
  History readStockMovements(@PathVariable UUID sku, @Valid HistoryRequest request) {
    return History.of(stock.history(sku, request.cursor(), request.size()));
  }

  /** @param sku the id of each version, at most 100 */
  record StockRequest(@NotEmpty @Size(max = 100) List<@NotNull UUID> sku) {

    StockRequest {
      sku = sku == null ? List.of() : sku;
    }
  }

  record StockList(List<View> items) {}

  /**
   * @param onHand units in the shop
   * @param reserved units of those that are held for orders that have not left yet
   * @param available what shoppers can still buy
   */
  record View(UUID sku, int onHand, int reserved, int available) {

    private static View of(Stock stock) {
      return new View(stock.skuId(), stock.onHand(), stock.reserved(), stock.available());
    }
  }

  /**
   * @param quantity units that arrived
   * @param note such as the supplier or the number of the bill. Never a cost price
   */
  record Receipt(@NotNull @Min(1) @Max(10_000) Integer quantity, @Nullable @Size(max = 500) String note) {

    Receipt {
      note = Tidy.text(note);
    }
  }

  /**
   * @param change units added, or taken away when it is below zero. Never zero
   * @param note needed when the cause is OTHER
   */
  record Adjustment(
      @NotNull @Min(-10_000) @Max(10_000) Integer change,
      @NotNull Cause cause,
      @Nullable @Size(max = 500) String note) {

    Adjustment {
      note = Tidy.text(note);
      change = change != null && change == 0 ? null : change;
    }
  }

  /** @param movement as it stands in the history now */
  record Written(Line movement) {

    private static Written of(Movement movement) {
      return new Written(Line.of(movement));
    }
  }

  /** @param cursor the nextCursor of the page before. Without it, the newest come */
  record HistoryRequest(@Nullable UUID cursor, @Nullable @Min(1) @Max(100) Integer size) {

    HistoryRequest {
      size = size == null ? 50 : size;
    }
  }

  /** @param nextCursor null on the last page */
  record History(List<Line> items, @Nullable UUID nextCursor) {

    private static History of(StockAdmin.Page page) {
      List<Line> lines = page.movements().stream().map(Line::of).toList();
      return new History(lines, page.isLast() ? null : lines.getLast().id());
    }
  }

  /**
   * One movement.
   *
   * @param cause only for an adjustment
   * @param changeOnHand units that came or went
   * @param changeReserved units that were held for orders, or became free again
   * @param onHandAfter on hand right after it
   * @param reservedAfter held for orders right after it
   * @param admin the id of the admin who made it, or null when the shop did it for an order
   * @param order the order that it was for
   * @param note what the admin wrote
   */
  record Line(
      UUID id,
      Instant at,
      Reason reason,
      @Nullable Cause cause,
      int changeOnHand,
      int changeReserved,
      int onHandAfter,
      int reservedAfter,
      @Nullable UUID admin,
      @Nullable UUID order,
      @Nullable String note) {

    private static Line of(Movement movement) {
      return new Line(
          movement.id(),
          movement.createdAt(),
          movement.reason(),
          movement.cause(),
          movement.deltaOnHand(),
          movement.deltaReserved(),
          movement.onHandAfter(),
          movement.reservedAfter(),
          movement.actorId(),
          movement.orderId(),
          movement.note());
    }
  }
}
