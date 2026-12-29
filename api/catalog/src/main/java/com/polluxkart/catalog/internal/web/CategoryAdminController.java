package com.polluxkart.catalog.internal.web;

import com.polluxkart.catalog.internal.Category;
import com.polluxkart.catalog.internal.CategoryAdmin;
import com.polluxkart.catalog.internal.CategoryIcon;
import com.polluxkart.catalog.internal.Illustrate;
import com.polluxkart.catalog.internal.SpecField;
import com.polluxkart.media.api.Picture;
import com.polluxkart.shared.Tidy;
import com.polluxkart.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Where admins arrange what the shop sells. A change names the version that it begins with, and is
 * refused when somebody else has saved another one since.
 */
@RestController
@RequestMapping("/api/v1/admin/catalog/categories")
class CategoryAdminController {

  private final CategoryAdmin categories;
  private final Illustrate illustrate;

  CategoryAdminController(CategoryAdmin categories, Illustrate illustrate) {
    this.categories = categories;
    this.illustrate = illustrate;
  }

  @GetMapping
  ListView readCategoriesAsAdmin() {
    return new ListView(categories.all().stream().map(View::of).toList());
  }

  @GetMapping("/{id}")
  WithFields readCategoryAsAdmin(@PathVariable UUID id) {
    Category category = categories.read(id);
    return new WithFields(
        View.of(category),
        categories.fieldsOf(id).stream().map(FieldView::of).toList(),
        LookView.of(category.look(), illustrate.picturesOf(List.of(category))));
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  Added addCategory(@AuthenticationPrincipal UserId admin, @Valid @RequestBody Form form) {
    return new Added(categories.add(admin, form.content()));
  }

  @PutMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeCategory(
      @AuthenticationPrincipal UserId admin,
      @PathVariable UUID id,
      @RequestParam long version,
      @Valid @RequestBody Form form) {
    categories.change(admin, id, version, form.content());
  }

  /** Its icon and its picture, both at once, with the version that the page shows. */
  @PutMapping("/{id}/look")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeCategoryLook(
      @AuthenticationPrincipal UserId admin,
      @PathVariable UUID id,
      @RequestParam long version,
      @Valid @RequestBody LookForm form) {
    illustrate.category(admin, id, version, new Category.Look(form.icon(), form.picture()));
  }

  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void deleteCategory(@AuthenticationPrincipal UserId admin, @PathVariable UUID id) {
    categories.delete(admin, id);
  }

  @PostMapping("/{id}/fields")
  @ResponseStatus(HttpStatus.CREATED)
  Added addSpecField(
      @AuthenticationPrincipal UserId admin,
      @PathVariable UUID id,
      @Valid @RequestBody FieldForm form) {
    return new Added(categories.addField(admin, id, form.kind(), form.content()));
  }

  @PutMapping("/{id}/fields/{field}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeSpecField(
      @AuthenticationPrincipal UserId admin,
      @PathVariable UUID id,
      @PathVariable UUID field,
      @RequestParam long version,
      @Valid @RequestBody FieldForm form) {
    categories.changeField(admin, id, field, version, form.kind(), form.content());
  }

  @PostMapping("/{id}/fields/{field}/move-up")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void moveSpecFieldUp(@PathVariable UUID id, @PathVariable UUID field) {
    categories.moveFieldUp(id, field);
  }

  @DeleteMapping("/{id}/fields/{field}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void deleteSpecField(
      @AuthenticationPrincipal UserId admin, @PathVariable UUID id, @PathVariable UUID field) {
    categories.deleteField(admin, id, field);
  }

  record ListView(List<View> items) {}

  record Added(UUID id) {}

  /** @param gstRateBps in hundredths of a percent, so 1800 is 18% */
  record View(
      UUID id,
      long version,
      String slug,
      String name,
      @Nullable UUID parent,
      @Nullable String hsnCode,
      @Nullable Integer gstRateBps) {

    private static View of(Category category) {
      var content = category.content();
      return new View(
          category.id(),
          category.version(),
          category.slug(),
          content.name(),
          content.parent(),
          content.hsnCode(),
          content.gstRateBps());
    }
  }

  record WithFields(View category, List<FieldView> fields, LookView look) {}

  /**
   * How it looks in the tiles of the front page and in the menu. Only a category at the top has a look.
   *
   * @param icon shown only without a picture, and a parcel without either
   */
  record LookView(@Nullable CategoryIcon icon, @Nullable LookPicture picture) {

    private static LookView of(Category.Look look, Map<UUID, Picture> pictures) {
      Picture picture = look.picture() == null ? null : pictures.get(look.picture());
      return new LookView(
          look.icon(), picture == null ? null : new LookPicture(picture.id(), picture.files()));
    }
  }

  /** @param files the same picture in several sizes, the smallest first */
  record LookPicture(UUID id, List<Picture.File> files) {}

  /**
   * In place of the icon and the picture before. Null takes either away.
   *
   * @param picture uploaded before, to the media service
   */
  record LookForm(@Nullable CategoryIcon icon, @Nullable UUID picture) {}

  record FieldView(
      UUID id,
      long version,
      String key,
      SpecField.Kind kind,
      String label,
      String group,
      @Nullable String unit,
      List<String> choices,
      boolean filterable,
      boolean comparable,
      boolean variant) {

    private static FieldView of(SpecField field) {
      var content = field.content();
      return new FieldView(
          field.id(),
          field.version(),
          field.key(),
          field.kind(),
          content.label(),
          content.group(),
          content.unit(),
          content.choices(),
          content.filterable(),
          content.comparable(),
          content.variant());
    }
  }

  record Form(
      @NotNull @Size(max = 60) String name,
      @Nullable UUID parent,
      @Nullable @Pattern(regexp = "([0-9]{2}){2,4}") String hsnCode,
      @Nullable @Min(0) @Max(4000) Integer gstRateBps) {

    Form {
      name = Tidy.text(name);
      hsnCode = Tidy.digits(hsnCode);
    }

    private Category.Content content() {
      return new Category.Content(name, parent, hsnCode, gstRateBps);
    }
  }

  /** @param kind when a field is changed, the one that it has already */
  record FieldForm(
      @NotNull SpecField.Kind kind,
      @NotNull @Size(max = 60) String label,
      @NotNull @Size(max = 60) String group,
      @Nullable @Size(max = 20) String unit,
      @NotNull @Size(max = 50) List<@NotNull @Size(max = 60) String> choices,
      boolean filterable,
      boolean comparable,
      boolean variant) {

    FieldForm {
      label = Tidy.text(label);
      group = Tidy.text(group);
      unit = Tidy.text(unit);
      // An empty line in the form is no choice.
      choices =
          choices == null
              ? null
              : choices.stream().map(Tidy::text).filter(Objects::nonNull).toList();
    }

    private SpecField.Content content() {
      return new SpecField.Content(
          label, group, unit, choices, filterable, comparable, variant);
    }
  }
}
