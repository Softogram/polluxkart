package com.polluxkart.catalog.internal;

import com.polluxkart.audit.api.Actor;
import com.polluxkart.audit.api.AuditEntry;
import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.catalog.internal.persistence.Categories;
import com.polluxkart.catalog.internal.persistence.SpecFields;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.OptimisticLockingFailureException;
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
  private final ApplicationEventPublisher events;
  private final Clock clock;

  CategoryAdmin(
      Categories categories, SpecFields fields, ApplicationEventPublisher events, Clock clock) {
    this.categories = categories;
    this.fields = fields;
    this.events = events;
    this.clock = clock;
  }

  public List<Category> all() {
    return categories.all();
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
    record(admin, AuditedAction.CATEGORY_ADDED, id, CATEGORY.between(null, content));
    return id;
  }

  @Transactional
  public void change(UserId admin, UUID id, long version, Category.Content content) {
    Category before = hold(id);
    mustBeTheNewest(version, before.version());
    if (content.parent() != null) {
      if (content.parent().equals(id) || categories.holdsOthers(id)) {
        throw new ServiceException(
            CatalogErrorCode.CATEGORY_TOO_DEEP, "category " + id + " holds others");
      }
      mustBeAtTheTop(content.parent());
    }
    var changes = CATEGORY.between(before.content(), content);
    if (!changes.isEmpty()) {
      categories.change(id, content);
      record(admin, AuditedAction.CATEGORY_CHANGED, id, changes);
    }
  }

  @Transactional
  public void delete(UserId admin, UUID id) {
    Category before = hold(id);
    if (categories.holdsOthers(id)) {
      throw new ServiceException(
          CatalogErrorCode.CATEGORY_IN_USE, "category " + id + " holds others");
    }
    categories.delete(id);
    record(admin, AuditedAction.CATEGORY_DELETED, id, CATEGORY.between(before.content(), null));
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
    record(admin, AuditedAction.SPEC_FIELD_ADDED, id, FIELD.between(null, content));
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
    mustBeTheNewest(version, before.version());
    if (kind != before.kind()) {
      throw new ServiceException(
          CatalogErrorCode.SPEC_FIELD_CONTRADICTION, "the kind of a specification stays");
    }
    mustFit(kind, content);
    var changes = FIELD.between(before.content(), content);
    if (!changes.isEmpty()) {
      fields.change(id, content);
      record(admin, AuditedAction.SPEC_FIELD_CHANGED, id, changes);
    }
  }

  /** Only the order changes, so the audit log does not need to know. */
  @Transactional
  public void moveFieldUp(UUID category, UUID id) {
    hold(category);
    field(category, id);
    fields.moveUp(category, id);
  }

  @Transactional
  public void deleteField(UserId admin, UUID category, UUID id) {
    hold(category);
    SpecField before = field(category, id);
    fields.delete(id);
    record(admin, AuditedAction.SPEC_FIELD_DELETED, id, FIELD.between(before.content(), null));
  }

  /** Whoever changes a category or its fields does it one after the other. */
  private Category hold(UUID id) {
    return categories.findAndHold(id).orElseThrow(() -> noCategory(id));
  }

  /** Somebody else may have saved after this admin opened the form, and must not be undone. */
  private static void mustBeTheNewest(long version, long newest) {
    if (version != newest) {
      throw new OptimisticLockingFailureException(
          "the form shows version " + version + ", and the newest is " + newest);
    }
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

  private static ServiceException noCategory(UUID id) {
    return new ServiceException(CatalogErrorCode.CATEGORY_NOT_FOUND, "there is no category " + id);
  }

  private void record(UserId admin, AuditedAction action, UUID subject, List<Change> changes) {
    events.publishEvent(
        AuditEntry.now(
            clock,
            Actor.admin(admin),
            action,
            subject.toString(),
            changes.toArray(Change[]::new)));
  }
}
