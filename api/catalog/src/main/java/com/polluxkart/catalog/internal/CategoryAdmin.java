package com.polluxkart.catalog.internal;

import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.catalog.internal.persistence.Categories;
import com.polluxkart.catalog.internal.persistence.Products;
import com.polluxkart.catalog.internal.persistence.SpecFields;
import com.polluxkart.catalog.internal.persistence.Specs;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Categories, and what is known about the products in each. Only admins change them. */
@Service
public class CategoryAdmin {

  private static final Differences<Category.Content> CATEGORY =
      new Differences<>(
          Map.of(
              AuditedField.CATEGORY_NAME, Category.Content::name,
              AuditedField.CATEGORY_PARENT, Category.Content::parent,
              AuditedField.HSN_CODE, Category.Content::hsnCode,
              AuditedField.GST_RATE, Category.Content::gstRateBps));
  private static final Differences<Category.Look> LOOK =
      new Differences<>(
          Map.of(
              AuditedField.CATEGORY_ICON, Category.Look::icon,
              AuditedField.CATEGORY_PICTURE, Category.Look::picture));
  private static final Differences<SpecField.Content> FIELD =
      new Differences<>(
          Map.of(
              AuditedField.SPEC_LABEL, SpecField.Content::label,
              AuditedField.SPEC_GROUP, SpecField.Content::group,
              AuditedField.SPEC_UNIT, SpecField.Content::unit,
              AuditedField.SPEC_CHOICES, SpecField.Content::choices,
              AuditedField.SPEC_FILTERABLE, SpecField.Content::filterable,
              AuditedField.SPEC_COMPARABLE, SpecField.Content::comparable,
              AuditedField.SPEC_VARIANT, SpecField.Content::variant));

  private final Categories categories;
  private final SpecFields fields;
  private final Products products;
  private final Specs specs;
  private final AdminLog log;
  private final WebsiteNews news;

  CategoryAdmin(
      Categories categories,
      SpecFields fields,
      Products products,
      Specs specs,
      AdminLog log,
      WebsiteNews news) {
    this.categories = categories;
    this.fields = fields;
    this.products = products;
    this.specs = specs;
    this.log = log;
    this.news = news;
  }

  public List<Category> all() {
    return categories.all();
  }

  /** What shoppers see: only categories with something on sale, with that number. */
  public List<Category.Shown> shown() {
    return categories.shown();
  }

  public Category read(UUID id) {
    return categories.find(id).orElseThrow(() -> noCategory(id));
  }

  public List<SpecField> fieldsOf(UUID category) {
    return fields.of(category);
  }

  @Transactional
  public UUID add(UserId admin, Category.Content content) {
    mustBeAtTheTop(content.parent());
    UUID id =
        categories
            .add(Slugs.of(content.name()), content)
            .orElseThrow(
                () -> new ServiceException(CatalogErrorCode.CATEGORY_EXISTS, "this slug is taken"));
    log.write(admin, AuditedAction.CATEGORY_ADDED, id, CATEGORY.between(null, content));
    return id;
  }

  @Transactional
  public void change(UserId admin, UUID id, long version, Category.Content content) {
    Category before = hold(id);
    Versions.mustBeTheNewest(version, before.version());
    if (content.parent() != null) {
      if (content.parent().equals(id) || categories.holdsOthers(id)) {
        throw new ServiceException(
            CatalogErrorCode.CATEGORY_TOO_DEEP, "category " + id + " holds others");
      }
      mustBeAtTheTop(content.parent());
      if (!before.look().isEmpty()) {
        throw lookOnlyAtTheTop(id);
      }
    }
    var changes = CATEGORY.between(before.content(), content);
    if (!changes.isEmpty()) {
      categories.change(id, content);
      log.write(admin, AuditedAction.CATEGORY_CHANGED, id, changes);
      news.aboutCategory(id, before.content().parent());
    }
  }

  /**
   * Its icon and its picture, both at once. The media service must know the picture, which {@link Illustrate}
   * asks before, because no transaction may be open then.
   */
  @Transactional
  public void changeLook(UserId admin, UUID id, long version, Category.Look look) {
    Category before = hold(id);
    Versions.mustBeTheNewest(version, before.version());
    if (before.content().parent() != null && !look.isEmpty()) {
      throw lookOnlyAtTheTop(id);
    }
    var changes = LOOK.between(before.look(), look);
    if (!changes.isEmpty()) {
      categories.changeLook(id, look);
      log.write(admin, AuditedAction.CATEGORY_CHANGED, id, changes);
      news.aboutLook(id);
    }
  }

  @Transactional
  public void delete(UserId admin, UUID id) {
    Category before = hold(id);
    if (categories.holdsOthers(id)) {
      throw new ServiceException(
          CatalogErrorCode.CATEGORY_IN_USE, "category " + id + " holds others");
    }
    if (products.countIn(id) > 0) {
      throw new ServiceException(
          CatalogErrorCode.CATEGORY_IN_USE, "category " + id + " has products");
    }
    categories.delete(id);
    var gone = new ArrayList<>(CATEGORY.between(before.content(), null));
    gone.addAll(LOOK.between(before.look(), null));
    log.write(admin, AuditedAction.CATEGORY_DELETED, id, gone);
  }

  @Transactional
  public UUID addField(
      UserId admin, UUID category, SpecField.Kind kind, SpecField.Content content) {
    hold(category);
    mustFit(kind, content);
    UUID id =
        fields
            .add(category, Slugs.of(content.label()), kind, content)
            .orElseThrow(
                () ->
                    new ServiceException(
                        CatalogErrorCode.SPEC_FIELD_EXISTS, "category " + category + " has it"));
    log.write(admin, AuditedAction.SPEC_FIELD_ADDED, id, FIELD.between(null, content));
    return id;
  }

  @Transactional
  public void changeField(
      UserId admin,
      UUID category,
      UUID id,
      long version,
      SpecField.Kind kind,
      SpecField.Content content) {
    hold(category);
    SpecField before = field(category, id);
    Versions.mustBeTheNewest(version, before.version());
    if (kind != before.kind()) {
      throw new ServiceException(
          CatalogErrorCode.SPEC_FIELD_CONTRADICTION, "the kind of a specification stays");
    }
    mustFit(kind, content);
    mustKeepWhatProductsHave(before, content);
    var changes = FIELD.between(before.content(), content);
    if (!changes.isEmpty()) {
      fields.change(id, content);
      log.write(admin, AuditedAction.SPEC_FIELD_CHANGED, id, changes);
      news.aboutCategory(category, null);
    }
  }

  /** Only the order changes, so the audit log does not need to know. */
  @Transactional
  public void moveFieldUp(UUID category, UUID id) {
    hold(category);
    field(category, id);
    fields.moveUp(category, id);
    news.aboutCategory(category, null);
  }

  @Transactional
  public void deleteField(UserId admin, UUID category, UUID id) {
    hold(category);
    SpecField before = field(category, id);
    if (specs.areKnownFor(id)) {
      throw inUse(id);
    }
    fields.delete(id);
    log.write(admin, AuditedAction.SPEC_FIELD_DELETED, id, FIELD.between(before.content(), null));
  }

  /** An answer that a product gives stays possible, and so does the place where it stands. */
  private void mustKeepWhatProductsHave(SpecField before, SpecField.Content after) {
    boolean movesValues =
        before.content().variant() != after.variant() && specs.areKnownFor(before.id());
    if (movesValues || !after.choices().containsAll(specs.choicesInUse(before))) {
      throw inUse(before.id());
    }
  }

  private static ServiceException inUse(UUID field) {
    return new ServiceException(
        CatalogErrorCode.SPEC_FIELD_IN_USE, "a product has a value for " + field);
  }

  /** Whoever changes a category or its fields does it one after the other. */
  private Category hold(UUID id) {
    return categories.findAndHold(id).orElseThrow(() -> noCategory(id));
  }

  private SpecField field(UUID category, UUID id) {
    return fields
        .find(category, id)
        .orElseThrow(
            () ->
                new ServiceException(
                    CatalogErrorCode.SPEC_FIELD_NOT_FOUND,
                    "category " + category + " has no specification " + id));
  }

  private void mustBeAtTheTop(@Nullable UUID parent) {
    if (parent != null && hold(parent).content().parent() != null) {
      throw new ServiceException(
          CatalogErrorCode.CATEGORY_TOO_DEEP, "category " + parent + " stands in another one");
    }
  }

  private static void mustFit(SpecField.Kind kind, SpecField.Content content) {
    boolean choice = kind == SpecField.Kind.CHOICE;
    boolean fits =
        choice != content.choices().isEmpty()
            && new HashSet<>(content.choices()).size() == content.choices().size()
            && (content.unit() == null || kind == SpecField.Kind.NUMBER)
            && (!content.filterable() || kind != SpecField.Kind.TEXT)
            && (!content.variant() || choice);
    if (!fits) {
      throw new ServiceException(
          CatalogErrorCode.SPEC_FIELD_CONTRADICTION, "not possible for the kind " + kind);
    }
  }

  private static ServiceException lookOnlyAtTheTop(UUID id) {
    return new ServiceException(
        CatalogErrorCode.CATEGORY_LOOK_ONLY_AT_THE_TOP, "category " + id + " is or would be inside another");
  }

  private static ServiceException noCategory(UUID id) {
    return new ServiceException(CatalogErrorCode.CATEGORY_NOT_FOUND, "there is no category " + id);
  }
}
