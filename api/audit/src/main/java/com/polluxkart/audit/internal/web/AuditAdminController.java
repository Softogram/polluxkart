package com.polluxkart.audit.internal.web;

import com.polluxkart.audit.api.Actor;
import com.polluxkart.audit.api.AuditEntry;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.audit.internal.AuditSearch;
import com.polluxkart.shared.Tidy;
import com.polluxkart.shared.UserId;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The log for admins, to read only. Nothing here or anywhere else changes or deletes an entry, and the
 * database refuses the shop if it tries.
 */
@RestController
class AuditAdminController {

  private final AuditSearch search;

  AuditAdminController(AuditSearch search) {
    this.search = search;
  }

  /**
   * The newest first, 50 at a time unless asked otherwise. Every filter is optional, and all that are given
   * must hold.
   *
   * @param actor the id of the account of the admin or shopper who did it
   * @param subject the id of what it was done to, such as an account or a product
   * @param from the first day, in India
   * @param to the last day, in India, which counts in full
   * @param cursor the nextCursor of the page before. Without it, the newest come
   */
  @GetMapping("/api/v1/admin/audit")
  Page readAuditLog(
      @RequestParam(required = false) @Nullable AuditedAction action,
      @RequestParam(required = false) @Nullable UUID actor,
      @RequestParam(required = false) @Nullable @Size(max = 100) String subject,
      @RequestParam(required = false) @Nullable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate from,
      @RequestParam(required = false) @Nullable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate to,
      @RequestParam(required = false) @Nullable UUID cursor,
      @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size) {
    var filter =
        new AuditSearch.Filter(
            action, actor == null ? null : new UserId(actor), Tidy.text(subject), from, to);
    var found = search.find(filter, cursor, size);
    List<Entry> entries = found.entries().stream().map(Entry::of).toList();
    return new Page(entries, found.isLast() ? null : entries.getLast().id());
  }

  /** @param nextCursor null on the last page */
  record Page(List<Entry> items, @Nullable UUID nextCursor) {}

  /**
   * One entry, exactly as it was written.
   *
   * @param actor who did it. An admin and a shopper have an actorId
   * @param actorId the id of their account
   * @param subject the id of what it was done to, or null when there is none
   * @param changes what was different afterwards, where that is worth knowing
   * @param requestId leads to the log lines of the request, and is null for what no request caused
   */
  record Entry(
      UUID id,
      Instant happenedAt,
      Actor.Kind actor,
      @Nullable UUID actorId,
      AuditedAction action,
      @Nullable String subject,
      List<Difference> changes,
      @Nullable String requestId) {

    private static Entry of(AuditEntry entry) {
      UserId user = entry.actor().user();
      return new Entry(
          entry.id(),
          entry.happenedAt(),
          entry.actor().kind(),
          user == null ? null : user.value(),
          entry.action(),
          entry.subject(),
          entry.changes().stream().map(Difference::of).toList(),
          entry.requestId());
    }
  }

  /**
   * @param before null when there was nothing
   * @param after null when nothing is left
   */
  record Difference(AuditedField field, @Nullable String before, @Nullable String after) {

    private static Difference of(AuditEntry.Change change) {
      return new Difference(change.field(), change.before(), change.after());
    }
  }
}
