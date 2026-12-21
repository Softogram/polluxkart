package com.polluxkart.inventory.internal.web;

import com.polluxkart.inventory.api.DeliveryEstimate;
import com.polluxkart.inventory.api.DeliveryOutcome;
import com.polluxkart.inventory.api.Pincode;
import com.polluxkart.inventory.internal.AreaContent;
import com.polluxkart.inventory.internal.AreaParts;
import com.polluxkart.inventory.internal.AreaPlace;
import com.polluxkart.inventory.internal.DeliveryArea;
import com.polluxkart.inventory.internal.DeliveryAreas;
import com.polluxkart.inventory.internal.DeliveryAreas.Because;
import com.polluxkart.inventory.internal.DeliveryRule;
import com.polluxkart.inventory.internal.DistrictCount;
import com.polluxkart.inventory.internal.PincodeAt;
import com.polluxkart.inventory.internal.Point;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Tidy;
import com.polluxkart.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * The delivery areas of the shop, in the order that admins choose. For a pincode, the first area that
 * covers it answers, and "Everywhere else" answers when none does. A change names the version that it
 * begins with, and is refused when somebody else has saved another one since.
 */
@RestController
@RequestMapping("/api/v1/admin/inventory/delivery-areas")
class DeliveryAreaController {

  private final DeliveryAreas areas;

  DeliveryAreaController(DeliveryAreas areas) {
    this.areas = areas;
  }

  /** In the order of the list, "Everywhere else" last. */
  @GetMapping
  Overview readDeliveryAreas() {
    var overview = areas.overview();
    return new Overview(
        overview.version(),
        overview.pincodes(),
        overview.withoutPoint(),
        overview.areas().stream()
            .map(
                listed -> {
                  DeliveryArea area = listed.area();
                  AreaContent content = area.content();
                  return new Listed(
                      area.id(),
                      content.name(),
                      area.everywhereElse(),
                      content.rule(),
                      content.fewestDays(),
                      content.mostDays(),
                      content.cashOnDelivery(),
                      area.version(),
                      new Covers(listed.states(), listed.districts(), listed.pincodes(), listed.circles()),
                      listed.answersFor(),
                      listed.coveredAbove());
                })
            .toList());
  }

  @GetMapping("/{id}")
  Detail readDeliveryArea(@PathVariable UUID id) {
    var detail = areas.detail(id);
    DeliveryArea area = detail.area();
    AreaContent content = area.content();
    AreaParts parts = content.parts();
    Map<Object, Integer> covered = detail.covered();
    return new Detail(
        area.id(),
        content.name(),
        area.everywhereElse(),
        content.rule(),
        content.fewestDays(),
        content.mostDays(),
        content.cashOnDelivery(),
        area.version(),
        new PartsView(
            parts.states().stream().map(state -> new StateView(state, covered.getOrDefault(state, 0))).toList(),
            parts.districts().stream()
                .map(
                    district ->
                        new DistrictView(district.state(), district.name(), covered.getOrDefault(district, 0)))
                .toList(),
            parts.pincodes(),
            parts.circles().stream()
                .map(
                    circle ->
                        new CircleView(
                            circle.middle().latitude(),
                            circle.middle().longitude(),
                            circle.radiusMetres(),
                            covered.getOrDefault(circle, 0)))
                .toList()),
        detail.answered().count(),
        detail.answered().first().stream().map(PincodeView::of).toList(),
        detail.unknownPincodes());
  }

  /** The states and their districts as the directory has them, for the form of an area. */
  @GetMapping("/places")
  Places readDeliveryPlaces() {
    Map<IndianState, List<DistrictPlace>> districts = new LinkedHashMap<>();
    for (DistrictCount district : areas.places()) {
      districts
          .computeIfAbsent(district.state(), any -> new ArrayList<>())
          .add(new DistrictPlace(district.name(), district.pincodes()));
    }
    List<StatePlaces> states = new ArrayList<>();
    for (IndianState state : IndianState.values()) {
      List<DistrictPlace> its = districts.getOrDefault(state, List.of());
      states.add(new StatePlaces(state, its.stream().mapToInt(DistrictPlace::pincodes).sum(), its));
    }
    return new Places(states);
  }

  /** Which area answers for a pincode, and why. */
  @GetMapping("/check")
  Check checkDeliveryPincode(@Valid CheckRequest request) {
    var check = areas.check(new Pincode(request.pincode()));
    PincodeAt place = check.place();
    Point point = place == null ? null : place.point();
    DeliveryEstimate estimate = check.estimate();
    return new Check(
        request.pincode(),
        place == null ? null : place.district(),
        place == null ? null : place.state(),
        point == null ? null : point.latitude(),
        point == null ? null : point.longitude(),
        check.answering() == null ? null : check.answering().id(),
        check.answering() == null ? null : check.answering().content().name(),
        check.because(),
        check.metres(),
        check.radiusMetres(),
        estimate.outcome(),
        estimate.fewestDays(),
        estimate.mostDays(),
        estimate.cashOnDelivery(),
        check.alsoCoveredBy());
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  Added addDeliveryArea(@AuthenticationPrincipal UserId admin, @Valid @RequestBody Form form) {
    return new Added(areas.add(admin, form.content(), form.placeOrFirst()));
  }

  /** "Everywhere else" keeps its name and has no parts. */
  @PutMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeDeliveryArea(
      @AuthenticationPrincipal UserId admin,
      @PathVariable UUID id,
      @RequestParam long version,
      @Valid @RequestBody Form form) {
    areas.change(admin, id, version, form.content());
  }

  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void removeDeliveryArea(
      @AuthenticationPrincipal UserId admin, @PathVariable UUID id, @RequestParam long version) {
    areas.remove(admin, id, version);
  }

  /** @param version of the order that the page showed */
  @PutMapping("/order")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void reorderDeliveryAreas(
      @AuthenticationPrincipal UserId admin,
      @RequestParam long version,
      @Valid @RequestBody Order order) {
    areas.reorder(admin, version, order.areas());
  }

  /** What a new area would move. Nothing is saved. */
  @PostMapping("/preview")
  Preview previewNewDeliveryArea(@Valid @RequestBody Form form) {
    return Preview.of(areas.previewAdd(form.content(), form.placeOrFirst()));
  }

  /** What a change would move, or a delete when the body has no form. Nothing is saved. */
  @PostMapping("/{id}/preview")
  Preview previewDeliveryAreaChange(
      @PathVariable UUID id, @RequestParam long version, @Valid @RequestBody ChangePreview body) {
    return Preview.of(
        areas.previewChange(id, version, body.form() == null ? null : body.form().content()));
  }

  /**
   * @param version of the order, to send back with a move
   * @param pincodes how many pincodes the shop knows
   * @param withoutPoint how many of them have no point, so that no circle covers them
   * @param items in the order of the list, "Everywhere else" last
   */
  record Overview(long version, int pincodes, int withoutPoint, List<Listed> items) {}

  /**
   * @param everywhereElse the last area, which cannot be moved, deleted, renamed or given parts
   * @param version of the area, to send back with a change
   * @param answersFor how many pincodes it answers for
   * @param coveredAbove how many more it covers, for which an area higher in the list answers
   */
  record Listed(
      UUID id,
      String name,
      boolean everywhereElse,
      DeliveryRule rule,
      @Nullable Integer fewestDays,
      @Nullable Integer mostDays,
      boolean cashOnDelivery,
      long version,
      Covers covers,
      int answersFor,
      int coveredAbove) {}

  /** How many parts of each kind an area has. */
  record Covers(int states, int districts, int pincodes, int circles) {}

  /**
   * @param answersFor how many pincodes it answers for
   * @param answered the first 100 of them, in the order of their digits
   * @param unknownPincodes the pincodes of its list that the directory does not have
   */
  record Detail(
      UUID id,
      String name,
      boolean everywhereElse,
      DeliveryRule rule,
      @Nullable Integer fewestDays,
      @Nullable Integer mostDays,
      boolean cashOnDelivery,
      long version,
      PartsView parts,
      int answersFor,
      List<PincodeView> answered,
      List<String> unknownPincodes) {}

  /** Each state, district and circle with how many pincodes it covers. */
  record PartsView(
      List<StateView> states, List<DistrictView> districts, List<String> pincodes, List<CircleView> circles) {}

  record StateView(IndianState state, int pincodes) {}

  record DistrictView(IndianState state, String name, int pincodes) {}

  record CircleView(BigDecimal latitude, BigDecimal longitude, int radiusMetres, int pincodes) {}

  /** @param latitude null when the directory gives no point for it */
  record PincodeView(
      String pincode,
      String district,
      IndianState state,
      @Nullable BigDecimal latitude,
      @Nullable BigDecimal longitude) {

    private static PincodeView of(PincodeAt at) {
      Point point = at.point();
      return new PincodeView(
          at.pincode(),
          at.district(),
          at.state(),
          point == null ? null : point.latitude(),
          point == null ? null : point.longitude());
    }
  }

  /** @param items all 36 states and union territories, in the order of their codes */
  record Places(List<StatePlaces> items) {}

  /** @param districts in the order of their names */
  record StatePlaces(IndianState state, int pincodes, List<DistrictPlace> districts) {}

  record DistrictPlace(String name, int pincodes) {}

  /**
   * @param name 1 to 60 letters. "Everywhere else" keeps its own
   * @param parts at least one, except for "Everywhere else", which has none
   * @param fewestDays 1 to 30, only with IN_DAYS
   * @param mostDays fewestDays to 30, only with IN_DAYS
   * @param cashOnDelivery only with IN_DAYS
   * @param place where a new area stands, FIRST when it is not given. A change does not move an area
   */
  record Form(
      @NotBlank @Size(max = 60) String name,
      @NotNull @Valid PartsForm parts,
      @NotNull DeliveryRule rule,
      @Nullable Integer fewestDays,
      @Nullable Integer mostDays,
      boolean cashOnDelivery,
      @Nullable AreaPlace place) {

    Form {
      name = Tidy.text(name);
    }

    private AreaContent content() {
      return new AreaContent(name, parts.parts(), rule, fewestDays, mostDays, cashOnDelivery);
    }

    private AreaPlace placeOrFirst() {
      return place == null ? AreaPlace.FIRST : place;
    }
  }

  /** The same state, district or pincode twice counts once. */
  record PartsForm(
      @NotNull @Size(max = 36) List<@NotNull IndianState> states,
      @NotNull @Size(max = AreaParts.MOST_DISTRICTS) List<@NotNull @Valid DistrictForm> districts,
      @NotNull @Size(max = AreaParts.MOST_PINCODES) List<@NotNull @Pattern(regexp = Pincode.PATTERN) String> pincodes,
      @NotNull @Size(max = AreaParts.MOST_CIRCLES) List<@NotNull @Valid CircleForm> circles) {

    private AreaParts parts() {
      return new AreaParts(
          states,
          districts.stream().map(district -> new AreaParts.District(district.state(), district.name())).toList(),
          pincodes,
          circles.stream()
              .map(
                  circle ->
                      new AreaParts.Circle(
                          new Point(circle.latitude(), circle.longitude()), circle.radiusMetres()))
              .toList());
    }
  }

  /** @param name as the directory names it, such as "Lucknow" */
  record DistrictForm(@NotNull IndianState state, @NotNull @Size(min = 1, max = 80) String name) {

    DistrictForm {
      name = Tidy.text(name);
    }
  }

  /**
   * @param latitude of the middle, 6 to 38, with at most six decimals
   * @param longitude of the middle, 68 to 98, with at most six decimals
   * @param radiusMetres from the middle to the edge, 1,000 to 500,000
   */
  record CircleForm(
      @NotNull @DecimalMin("6") @DecimalMax("38") @Digits(integer = 2, fraction = 6) BigDecimal latitude,
      @NotNull @DecimalMin("68") @DecimalMax("98") @Digits(integer = 2, fraction = 6) BigDecimal longitude,
      @NotNull @Min(AreaParts.Circle.SMALLEST) @Max(AreaParts.Circle.LARGEST) Integer radiusMetres) {}

  /** @param areas the id of every area but "Everywhere else", in the new order */
  record Order(@NotNull @Size(max = 10_000) List<@NotNull UUID> areas) {}

  record Added(UUID id) {}

  /** @param form null to see what a delete would move */
  record ChangePreview(@Nullable @Valid Form form) {}

  /**
   * @param moves which pincodes would go from which area to which, most first
   * @param answersFor how many pincodes the area would answer for
   * @param unknownPincodes the pincodes of its list that the directory does not have
   * @param withoutPointCount pincodes without a point in the districts that its circles reach
   * @param withoutPoint the first 20 of them
   */
  record Preview(
      List<Move> moves,
      int answersFor,
      List<String> unknownPincodes,
      int withoutPointCount,
      List<PincodeView> withoutPoint) {

    private static Preview of(DeliveryAreas.Preview preview) {
      return new Preview(
          preview.moves().stream()
              .map(move -> new Move(move.from(), move.to(), move.pincodes(), move.first()))
              .toList(),
          preview.answersFor(),
          preview.unknownPincodes(),
          preview.withoutPoint().count(),
          preview.withoutPoint().first().stream().map(PincodeView::of).toList());
    }
  }

  /**
   * @param from the name of the area that answers now
   * @param to the name of the area that would answer
   * @param first the first 5 of them, in the order of their digits
   */
  record Move(String from, String to, int pincodes, List<String> first) {}

  /** @param pincode six digits, and the first is not 0 */
  record CheckRequest(@NotNull @Pattern(regexp = Pincode.PATTERN) String pincode) {}

  /**
   * @param district null when the shop does not know the pincode
   * @param latitude of its point. Null when it has none, so that no circle covers it
   * @param area the area that answers. Null for an unknown pincode
   * @param because the most exact part of that area that covers it
   * @param metres from the middle of the circle, when a circle is the reason
   * @param radiusMetres of that circle
   * @param alsoCoveredBy the names of the areas lower in the list that cover it too, in their order
   */
  record Check(
      String pincode,
      @Nullable String district,
      @Nullable IndianState state,
      @Nullable BigDecimal latitude,
      @Nullable BigDecimal longitude,
      @Nullable UUID area,
      @Nullable String areaName,
      @Nullable Because because,
      @Nullable Integer metres,
      @Nullable Integer radiusMetres,
      DeliveryOutcome outcome,
      @Nullable Integer fewestDays,
      @Nullable Integer mostDays,
      boolean cashOnDelivery,
      List<String> alsoCoveredBy) {}
}
