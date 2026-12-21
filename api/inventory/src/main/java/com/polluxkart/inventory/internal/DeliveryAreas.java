package com.polluxkart.inventory.internal;

import com.polluxkart.audit.api.Actor;
import com.polluxkart.audit.api.AuditEntry;
import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.inventory.api.DeliveryEstimate;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.Pincode;
import com.polluxkart.inventory.internal.persistence.DeliveryAnswers;
import com.polluxkart.inventory.internal.persistence.DeliveryAnswers.Counts;
import com.polluxkart.inventory.internal.persistence.DeliveryAnswers.Cover;
import com.polluxkart.inventory.internal.persistence.DeliveryAreaRows;
import com.polluxkart.inventory.internal.persistence.DeliveryAreaRows.ListRow;
import com.polluxkart.inventory.internal.persistence.DeliveryAreaRows.Row;
import com.polluxkart.inventory.internal.persistence.DeliveryAreaRows.StoredPart;
import com.polluxkart.inventory.internal.persistence.Pincodes;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Where the shop delivers, how long it takes, and where shoppers may pay in cash. Admins keep a list of
 * delivery areas in an order; for a pincode, the first area that covers it answers, and "Everywhere else"
 * answers when none does. Nothing here makes up a number: every day that a shopper reads, an admin typed.
 */
@Service
public class DeliveryAreas implements InventoryApi {

  /** How many pincodes the page of an area names. */
  public static final int NAMED_ANSWERED = 100;

  /** How many pincodes of each move a preview names. */
  public static final int NAMED_MOVED = 5;

  /** How many pincodes without a point a preview names. */
  public static final int NAMED_WITHOUT_POINT = 20;

  private final DeliveryAnswers answers;
  private final DeliveryAreaRows rows;
  private final Pincodes pincodes;
  private final ApplicationEventPublisher events;
  private final Clock clock;
  private final TransactionTemplate transaction;
  private final TransactionTemplate reading;

  DeliveryAreas(
      DeliveryAnswers answers,
      DeliveryAreaRows rows,
      Pincodes pincodes,
      ApplicationEventPublisher events,
      Clock clock,
      PlatformTransactionManager transactions) {
    this.answers = answers;
    this.rows = rows;
    this.pincodes = pincodes;
    this.events = events;
    this.clock = clock;
    this.transaction = new TransactionTemplate(transactions);
    // Several questions that must see one moment of the database.
    this.reading = new TransactionTemplate(transactions);
    reading.setReadOnly(true);
    reading.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
  }

  @Override
  public DeliveryEstimate deliveryEstimate(Pincode pincode) {
    return answers.estimateFor(pincode);
  }

  /**
   * The list of areas, as admins see it.
   *
   * @param version of the order, which a move sends back
   * @param areas in the order of the list, "Everywhere else" last
   * @param pincodes how many pincodes the shop knows
   * @param withoutPoint how many of them have no point, so that no circle covers them
   */
  public record Overview(long version, List<Listed> areas, int pincodes, int withoutPoint) {}

  /**
   * One area of the list.
   *
   * @param area without its parts
   * @param states how many states it names, and so on for the other kinds
   * @param answersFor how many pincodes it answers for
   * @param coveredAbove how many more it covers, for which an area higher in the list answers
   */
  public record Listed(
      DeliveryArea area,
      int states,
      int districts,
      int pincodes,
      int circles,
      int answersFor,
      int coveredAbove) {}

  public Overview overview() {
    return reading.execute(
        status -> {
          ListRow list = rows.list();
          Map<UUID, Counts> counts = answers.counts();
          List<Listed> listed = new ArrayList<>();
          for (Row row : rows.all()) {
            Counts its = counts.getOrDefault(row.area().id(), new Counts(0, 0));
            listed.add(
                new Listed(
                    row.area(),
                    row.states(),
                    row.districts(),
                    row.pincodes(),
                    row.circles(),
                    its.answersFor(),
                    its.coveredAbove()));
          }
          return new Overview(list.version(), listed, pincodes.count(), pincodes.withoutPoint());
        });
  }

  /**
   * One area with its parts.
   *
   * @param covered for each state, district and circle of it, how many pincodes that part covers
   * @param answered the pincodes it answers for, the first {@link #NAMED_ANSWERED}
   * @param unknownPincodes the pincodes of its list that the directory does not have
   */
  public record Detail(
      DeliveryArea area, Map<Object, Integer> covered, SomePincodes answered, List<String> unknownPincodes) {}

  public Detail detail(UUID id) {
    return reading.execute(
        status -> {
          DeliveryArea area = rows.read(id).orElseThrow(() -> notFound(id));
          Map<UUID, Integer> byPart = answers.coveredByEachPart(id);
          Map<Object, Integer> covered = new HashMap<>();
          for (StoredPart part : rows.parts(id)) {
            covered.put(part.part(), byPart.getOrDefault(part.id(), 0));
          }
          return new Detail(
              area,
              covered,
              answers.answeredBy(id, NAMED_ANSWERED),
              answers.notInDirectory(area.content().parts().pincodes()));
        });
  }

  /** The states and their districts as the directory has them, each with how many pincodes it has. */
  public List<DistrictCount> places() {
    return pincodes.districts();
  }

  /** Adds an area at the place that the admin chose, and returns its id. */
  public UUID add(UserId admin, AreaContent content, AreaPlace place) {
    content.mustFit();
    return transaction.execute(status -> saved(admin, addArea(content, place)).area());
  }

  /**
   * Its name, its parts, and what shoppers there read from now on. A save that changes nothing leaves no
   * trace.
   *
   * @param version of the area that the admin saw. Somebody else may have changed it since
   */
  public void change(UserId admin, UUID id, long version, AreaContent content) {
    content.mustFit();
    transaction.executeWithoutResult(status -> saved(admin, changeArea(id, version, content)));
  }

  /** Its pincodes then answer to the next area in the list that covers them, or to "Everywhere else". */
  public void remove(UserId admin, UUID id, long version) {
    transaction.executeWithoutResult(status -> saved(admin, removeArea(id, version)));
  }

  /**
   * A new order of every area but "Everywhere else", which stays last.
   *
   * @param version of the order that the admin saw. Somebody may have added, deleted or moved an area since
   */
  public void reorder(UserId admin, long version, List<UUID> order) {
    transaction.executeWithoutResult(
        status -> {
          ListRow list = rows.holdList();
          if (order.contains(list.everywhereElse())) {
            throw new ServiceException(InventoryErrorCode.EVERYWHERE_ELSE_STAYS, "it was moved");
          }
          if (list.version() != version) {
            throw new OptimisticLockingFailureException(
                "the page shows the order of version " + version + ", and the newest is " + list.version());
          }
          List<UUID> before = rows.order();
          if (order.size() != before.size() || !new HashSet<>(order).equals(new HashSet<>(before))) {
            throw new ServiceException(
                InventoryErrorCode.ORDER_DOES_NOT_FIT, order.size() + " ids for " + before.size() + " areas");
          }
          if (order.equals(before)) {
            return;
          }
          Map<UUID, String> names = names();
          rows.place(order);
          rows.listChanged();
          events.publishEvent(
              AuditEntry.now(
                  clock,
                  Actor.admin(admin),
                  AuditedAction.DELIVERY_AREAS_REORDERED,
                  null,
                  new Change(AuditedField.AREA_ORDER, namesOf(before, names), namesOf(order, names))));
        });
  }

  /**
   * What a change would do, before it is saved: the change is made in a transaction, the answers are asked
   * before and after with the same queries that shoppers' answers use, and the transaction is undone.
   *
   * @param moves which pincodes go from which area to which, most first
   * @param answersFor how many pincodes the area would answer for. 0 after a delete
   * @param unknownPincodes the pincodes of its list that the directory does not have
   * @param withoutPoint pincodes without a point in the districts that its circles reach
   */
  public record Preview(
      List<Move> moves, int answersFor, List<String> unknownPincodes, SomePincodes withoutPoint) {}

  /**
   * @param from the name of the area that answers now
   * @param to the name of the area that would answer
   * @param first the first of them, in the order of their digits
   */
  public record Move(String from, String to, int pincodes, List<String> first) {}

  public Preview previewAdd(AreaContent content, AreaPlace place) {
    content.mustFit();
    return preview(() -> addArea(content, place), content);
  }

  /** @param content null to preview the delete */
  public Preview previewChange(UUID id, long version, @Nullable AreaContent content) {
    if (content == null) {
      return preview(() -> removeArea(id, version), null);
    }
    content.mustFit();
    return preview(() -> changeArea(id, version, content), content);
  }

  /**
   * Why a pincode gets the answer it gets.
   *
   * @param place null when the directory does not have the pincode
   * @param answering the area that answers. Null for an unknown pincode
   * @param because the most exact part of that area that covers it. Null for an unknown pincode
   * @param metres from the middle of the circle, when a circle is the reason
   * @param radiusMetres of that circle
   * @param estimate what a shopper reads
   * @param alsoCoveredBy the names of the areas lower in the list that cover it too, in their order
   */
  public record Check(
      Pincode pincode,
      @Nullable PincodeAt place,
      @Nullable DeliveryArea answering,
      @Nullable Because because,
      @Nullable Integer metres,
      @Nullable Integer radiusMetres,
      DeliveryEstimate estimate,
      List<String> alsoCoveredBy) {}

  /** Why an area answers for a pincode, the most exact first. */
  public enum Because {
    /** Its list of pincodes names it. */
    PINCODE,
    /** It covers the district of the pincode. */
    DISTRICT,
    /** It covers the state of the pincode. */
    STATE,
    /** The point of the pincode lies in one of its circles. */
    CIRCLE,
    /** No other area covers it. */
    EVERYWHERE_ELSE
  }

  public Check check(Pincode pincode) {
    return reading.execute(
        status -> {
          var place = answers.place(pincode);
          DeliveryEstimate estimate = answers.estimateFor(pincode);
          if (place.isEmpty()) {
            return new Check(pincode, null, null, null, null, null, estimate, List.of());
          }
          List<Cover> covers = answers.coversOf(pincode);
          Map<UUID, DeliveryArea> areas = new LinkedHashMap<>();
          rows.all().forEach(row -> areas.put(row.area().id(), row.area()));
          if (covers.isEmpty()) {
            DeliveryArea everywhereElse = areas.get(rows.list().everywhereElse());
            return new Check(
                pincode, place.get(), everywhereElse, Because.EVERYWHERE_ELSE, null, null, estimate, List.of());
          }
          Cover first = covers.getFirst();
          List<String> below =
              covers.stream()
                  .map(Cover::area)
                  .distinct()
                  .skip(1)
                  .map(area -> areas.get(area).content().name())
                  .toList();
          return new Check(
              pincode,
              place.get(),
              areas.get(first.area()),
              Because.valueOf(first.kind()),
              first.metres(),
              first.radiusMetres(),
              estimate,
              below);
        });
  }

  /** What a change did: the area, and the entry for the audit log. Without an action, nothing changed. */
  private record Done(UUID area, @Nullable AuditedAction action, List<Change> changes) {}

  private Done saved(UserId admin, Done done) {
    if (done.action() != null) {
      events.publishEvent(
          AuditEntry.now(
              clock,
              Actor.admin(admin),
              done.action(),
              done.area().toString(),
              done.changes().toArray(Change[]::new)));
    }
    return done;
  }

  private Done addArea(AreaContent content, AreaPlace place) {
    if (content.parts().isEmpty()) {
      throw new ServiceException(InventoryErrorCode.AREA_COVERS_NOTHING, content.name());
    }
    rows.holdList();
    int position = place == AreaPlace.FIRST ? rows.placeFirst() : rows.placeLast();
    UUID id = rows.add(content, position).orElseThrow(() -> nameTaken(content));
    rows.replaceParts(id, content.parts());
    rows.listChanged();
    List<Change> changes = changesOf(null, content);
    changes.add(new Change(AuditedField.AREA_ORDER, null, place.name()));
    return new Done(id, AuditedAction.DELIVERY_AREA_ADDED, changes);
  }

  private Done changeArea(UUID id, long version, AreaContent content) {
    DeliveryArea before = rows.hold(id).orElseThrow(() -> notFound(id));
    if (before.everywhereElse()) {
      if (!content.name().equals(AreaContent.EVERYWHERE_ELSE) || !content.parts().isEmpty()) {
        throw new ServiceException(InventoryErrorCode.EVERYWHERE_ELSE_STAYS, "it was given a name or parts");
      }
    } else if (content.parts().isEmpty()) {
      throw new ServiceException(InventoryErrorCode.AREA_COVERS_NOTHING, content.name());
    }
    if (before.version() != version) {
      throw new OptimisticLockingFailureException(
          "the form shows version " + version + ", and the newest is " + before.version());
    }
    if (before.content().equals(content)) {
      return new Done(id, null, List.of());
    }
    if (!rows.change(id, content)) {
      throw nameTaken(content);
    }
    if (!before.content().parts().equals(content.parts())) {
      rows.replaceParts(id, content.parts());
    }
    return new Done(id, AuditedAction.DELIVERY_AREA_CHANGED, changesOf(before.content(), content));
  }

  private Done removeArea(UUID id, long version) {
    rows.holdList();
    DeliveryArea before = rows.hold(id).orElseThrow(() -> notFound(id));
    if (before.everywhereElse()) {
      throw new ServiceException(InventoryErrorCode.EVERYWHERE_ELSE_STAYS, "it was deleted");
    }
    if (before.version() != version) {
      throw new OptimisticLockingFailureException(
          "the page shows version " + version + ", and the newest is " + before.version());
    }
    rows.delete(id);
    rows.listChanged();
    return new Done(id, AuditedAction.DELIVERY_AREA_REMOVED, changesOf(before.content(), null));
  }

  private Preview preview(Supplier<Done> change, @Nullable AreaContent content) {
    return transaction.execute(
        status -> {
          // Whatever happens below, nothing of it stays.
          status.setRollbackOnly();
          Map<String, UUID> before = answers.all();
          Map<UUID, String> namesBefore = names();
          Done done = change.get();
          Map<String, UUID> after = answers.all();
          Map<UUID, String> namesAfter = names();

          Map<List<UUID>, List<String>> moved = new HashMap<>();
          after.forEach(
              (pincode, to) -> {
                UUID from = before.get(pincode);
                if (from != null && !from.equals(to)) {
                  moved.computeIfAbsent(List.of(from, to), any -> new ArrayList<>()).add(pincode);
                }
              });
          List<Move> moves =
              moved.entrySet().stream()
                  .map(
                      entry -> {
                        List<String> its = entry.getValue().stream().sorted().toList();
                        return new Move(
                            namesBefore.get(entry.getKey().get(0)),
                            namesAfter.get(entry.getKey().get(1)),
                            its.size(),
                            its.subList(0, Math.min(NAMED_MOVED, its.size())));
                      })
                  .sorted(
                      Comparator.comparingInt(Move::pincodes)
                          .reversed()
                          .thenComparing(Move::from)
                          .thenComparing(Move::to))
                  .toList();
          int answersFor =
              (int) after.values().stream().filter(area -> area.equals(done.area())).count();
          if (content == null) {
            return new Preview(moves, 0, List.of(), SomePincodes.none());
          }
          return new Preview(
              moves,
              answersFor,
              answers.notInDirectory(content.parts().pincodes()),
              answers.withoutPointNearCircles(done.area(), NAMED_WITHOUT_POINT));
        });
  }

  private Map<UUID, String> names() {
    Map<UUID, String> names = new HashMap<>();
    rows.all().forEach(row -> names.put(row.area().id(), row.area().content().name()));
    return names;
  }

  private static String namesOf(List<UUID> order, Map<UUID, String> names) {
    return order.stream().map(names::get).collect(Collectors.joining(", "));
  }

  /** Only what is different. Before is null for a new area, and after for a deleted one. */
  private static List<Change> changesOf(@Nullable AreaContent before, @Nullable AreaContent after) {
    List<Change> changes = new ArrayList<>();
    add(changes, AuditedField.AREA_NAME, before, after, AreaContent::name);
    add(changes, AuditedField.AREA_COVERS, before, after, content -> content.parts().described());
    add(changes, AuditedField.DELIVERY_RULE, before, after, content -> content.rule().name());
    add(changes, AuditedField.DELIVERY_DAYS, before, after, AreaContent::days);
    add(
        changes,
        AuditedField.CASH_ON_DELIVERY,
        before,
        after,
        content -> content.cashOnDelivery() ? "yes" : null);
    return changes;
  }

  private static void add(
      List<Change> changes,
      AuditedField field,
      @Nullable AreaContent before,
      @Nullable AreaContent after,
      Function<AreaContent, @Nullable String> value) {
    String was = before == null ? null : emptyIsNull(value.apply(before));
    String is = after == null ? null : emptyIsNull(value.apply(after));
    if (!Objects.equals(was, is)) {
      changes.add(new Change(field, was, is));
    }
  }

  /** "Everywhere else" covers nothing of its own, which the audit log does not write down. */
  private static @Nullable String emptyIsNull(@Nullable String value) {
    return value == null || value.isEmpty() ? null : value;
  }

  private static ServiceException notFound(UUID id) {
    return new ServiceException(InventoryErrorCode.AREA_NOT_FOUND, "delivery area " + id);
  }

  private static ServiceException nameTaken(AreaContent content) {
    return new ServiceException(InventoryErrorCode.AREA_NAME_TAKEN, "the name of another area");
  }
}
