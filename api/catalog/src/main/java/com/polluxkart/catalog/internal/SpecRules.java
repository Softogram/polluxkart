package com.polluxkart.catalog.internal;

import com.polluxkart.catalog.internal.SpecField.Kind;
import com.polluxkart.shared.ServiceException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/** Which values fit the specifications of a category. */
final class SpecRules {

  private final Map<UUID, SpecField> fields;

  SpecRules(List<SpecField> ofTheCategory) {
    this.fields =
        ofTheCategory.stream().collect(Collectors.toMap(SpecField::id, Function.identity()));
  }

  /** Not every field needs a value, but each has at most one, and it fits. */
  void check(List<SpecValue> values) {
    Set<UUID> seen = new HashSet<>();
    for (SpecValue value : values) {
      SpecField field = fields.get(value.field());
      if (field == null || !seen.add(value.field()) || !fits(value, field)) {
        throw new ServiceException(
            CatalogErrorCode.SPEC_VALUE_WRONG, "no such value for " + value.field());
      }
    }
  }

  /** Such as "Display size: 6.1; 5G: true", for the audit log. Null when nothing is known. */
  @Nullable String inWords(List<SpecValue> values) {
    return values.isEmpty()
        ? null
        : values.stream()
            .map(value -> fields.get(value.field()).content().label() + ": " + value.inWords())
            .collect(Collectors.joining("; "));
  }

  /** One choice for each field that makes versions, and nothing else. */
  void checkOptions(Map<UUID, String> options) {
    Set<UUID> needed =
        fields.values().stream()
            .filter(field -> field.content().variant())
            .map(SpecField::id)
            .collect(Collectors.toSet());
    boolean fit =
        options.keySet().equals(needed)
            && options.entrySet().stream()
                .allMatch(
                    option ->
                        fields
                            .get(option.getKey())
                            .content()
                            .choices()
                            .contains(option.getValue()));
    if (!fit) {
      throw new ServiceException(
          CatalogErrorCode.SKU_OPTIONS_WRONG, "needs one choice each for " + needed);
    }
  }

  /** What makes versions is known for each version, and not for the product as a whole. */
  private static boolean fits(SpecValue value, SpecField field) {
    boolean isText = value.text() != null;
    boolean isNumber = value.number() != null;
    boolean isYesNo = value.yesNo() != null;
    var content = field.content();
    return !content.variant()
        && isText == (field.kind() == Kind.TEXT || field.kind() == Kind.CHOICE)
        && isNumber == (field.kind() == Kind.NUMBER)
        && isYesNo == (field.kind() == Kind.YES_NO)
        && (field.kind() != Kind.CHOICE || content.choices().contains(value.text()));
  }
}
