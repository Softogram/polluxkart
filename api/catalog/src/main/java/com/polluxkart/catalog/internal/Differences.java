package com.polluxkart.catalog.internal;

import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedField;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/**
 * Finds what an admin changed, for the audit log.
 *
 * @param <T> what is compared
 */
final class Differences<T> {

  private final Map<AuditedField, Function<T, @Nullable Object>> fields;

  Differences(Map<AuditedField, Function<T, @Nullable Object>> fields) {
    this.fields = new EnumMap<>(fields);
  }

  /** A value that stays the same is left out. Null stands for what is new, or gone afterwards. */
  List<Change> between(@Nullable T before, @Nullable T after) {
    return fields.entrySet().stream()
        .map(
            field ->
                new Change(
                    field.getKey(),
                    text(before, field.getValue()),
                    text(after, field.getValue())))
        .filter(change -> !Objects.equals(change.before(), change.after()))
        .toList();
  }

  private static <T> @Nullable String text(
      @Nullable T content, Function<T, @Nullable Object> field) {
    return content == null ? null : Objects.toString(field.apply(content), null);
  }
}
