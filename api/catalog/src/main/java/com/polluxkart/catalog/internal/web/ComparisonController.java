package com.polluxkart.catalog.internal.web;

import com.polluxkart.catalog.internal.Comparison;
import com.polluxkart.catalog.internal.Comparison.Shown;
import com.polluxkart.catalog.internal.Illustrate;
import com.polluxkart.catalog.internal.SpecField;
import com.polluxkart.media.api.Picture;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Products side by side, for shoppers. */
@RestController
class ComparisonController {

  private final Comparison comparison;
  private final Illustrate illustrate;

  ComparisonController(Comparison comparison, Illustrate illustrate) {
    this.comparison = comparison;
    this.illustrate = illustrate;
  }

  /** One that is not on sale is left out. All others must stand in the same category. */
  @GetMapping("/api/v1/compare")
  View compareProducts(@Valid Request request) {
    Shown shown = comparison.of(request.product());
    return View.of(shown, illustrate.filesOf(shown.products()));
  }

  /** @param product the last part of the web address of each */
  record Request(
      @NotEmpty @Size(max = 4) List<@NotNull @Pattern(regexp = "[a-z0-9-]{1,250}") String> product) {

    Request {
      product = product == null ? List.of() : product.stream().distinct().toList();
    }
  }

  /** @param products as they stand in a list, in the order of the request */
  record View(List<ProductListController.Card> products, List<Row> specifications) {

    private static View of(Shown shown, Map<UUID, List<Picture.File>> files) {
      return new View(
          shown.products().stream()
              .map(card -> ProductListController.Card.of(card, files.get(card.picture())))
              .toList(),
          shown.rows().stream().map(Row::of).toList());
    }
  }

  /**
   * @param group the heading that it stands under, such as "Display"
   * @param values of each product, in the order of the products. Empty when nobody has said it, and several for
   *     what its versions differ in. They are "true" and "false" for a question of yes or no
   */
  record Row(
      String group,
      String label,
      SpecField.Kind kind,
      @Nullable String unit,
      List<List<String>> values) {

    private static Row of(Comparison.Row row) {
      var content = row.field().content();
      return new Row(
          content.group(), content.label(), row.field().kind(), content.unit(), row.values());
    }
  }
}
