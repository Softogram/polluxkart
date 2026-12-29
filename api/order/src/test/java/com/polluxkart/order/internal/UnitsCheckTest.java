package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.order.internal.UnitsCheck.Line;
import com.polluxkart.order.internal.UnitsCheck.Sold;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.SkuId;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * What an admin may record as found in a parcel that came back (#152) or in a return that the shop accepts (#401),
 * before anything is read or written: one number of units back for each line, each within its line, and a note
 * whenever a unit is written off. The ids are those of docs/design/test/issue-152-returned-to-origin.md, which
 * docs/design/test/issue-401-accept-returns.md shares.
 */
class UnitsCheckTest {

  private static final SkuId PHONE = new SkuId(UUID.fromString("00000000-0000-4000-8000-000000000001"));
  private static final SkuId COVER = new SkuId(UUID.fromString("00000000-0000-4000-8000-000000000002"));

  /** An order of two phones and one cover. */
  private static final List<Sold> SOLD = List.of(new Sold(1, PHONE, 2), new Sold(2, COVER, 1));

  private static final String NOTE = "The box of one phone was crushed.";

  /** U1: every unit back: nothing is written off, and a note is allowed but not needed. */
  @Test
  void everyUnitBackNeedsNoNote() {
    UnitsCheck check = UnitsCheck.of(SOLD, List.of(2, 1), null);

    assertThat(check.lines()).containsExactly(new Line(1, PHONE, 2, 2), new Line(2, COVER, 1, 1));
    assertThat(check.writesOff()).isFalse();
    assertThat(check.note()).isNull();
    assertThat(check.lines()).allSatisfy(line -> assertThat(line.writtenOff()).isZero());
    assertThat(UnitsCheck.of(SOLD, List.of(2, 1), "  All fine.  ").note()).isEqualTo("All fine.");
  }

  /** U2: one phone of two back and no cover: one phone and the cover are written off, and the note says why. */
  @Test
  void unitsWrittenOffAreThoseThatDidNotComeBack() {
    UnitsCheck check = UnitsCheck.of(SOLD, List.of(1, 0), " " + NOTE + "\n");

    assertThat(check.lines()).extracting(Line::writtenOff).containsExactly(1, 1);
    assertThat(check.lines()).extracting(Line::unitsBack).containsExactly(1, 0);
    assertThat(check.writesOff()).isTrue();
    assertThat(check.note()).isEqualTo(NOTE);
  }

  /** U3: a unit written off without a note, or with a note of spaces alone. */
  @Test
  void aUnitWrittenOffNeedsANote() {
    for (String note : Arrays.asList(null, "", "   ", "\n\t")) {
      assertRefused(() -> UnitsCheck.of(SOLD, List.of(1, 1), note), "write_off_note_needed");
    }
  }

  /** U4: one number fewer than lines, one more, or none. */
  @Test
  void oneNumberForEachLine() {
    for (List<@Nullable Integer> units : List.<List<@Nullable Integer>>of(List.of(2), List.of(2, 1, 0), List.of())) {
      assertRefused(() -> UnitsCheck.of(SOLD, units, NOTE), "units_back_invalid");
    }
  }

  /** U5: a number below 0, one above its line's quantity, or none in its place. */
  @Test
  void eachNumberWithinItsLine() {
    for (List<@Nullable Integer> units :
        List.<List<@Nullable Integer>>of(
            List.of(-1, 1), List.of(3, 1), List.of(2, 2), Arrays.asList(2, null), Arrays.asList(null, 1))) {
      assertRefused(() -> UnitsCheck.of(SOLD, units, NOTE), "units_back_invalid");
    }
    assertThatThrownBy(() -> new Line(1, PHONE, 2, 3)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new UnitsCheck(List.of(), null)).isInstanceOf(IllegalArgumentException.class);
  }

  /** A repeat of a request asks the same units back of each line, whatever its note. */
  @Test
  void aRepeatAsksTheSameUnitsBack() {
    UnitsCheck first = UnitsCheck.of(SOLD, List.of(1, 1), NOTE);

    assertThat(first.sameUnitsAs(UnitsCheck.of(SOLD, List.of(1, 1), "Another note.").lines())).isTrue();
    assertThat(first.sameUnitsAs(UnitsCheck.of(SOLD, List.of(2, 1), null).lines())).isFalse();
    assertThat(first.sameUnitsAs(UnitsCheck.of(SOLD, List.of(1, 0), NOTE).lines())).isFalse();
  }

  private static void assertRefused(Runnable check, String code) {
    assertThatThrownBy(check::run)
        .isInstanceOfSatisfying(
            ServiceException.class, refused -> assertThat(refused.errorCode().code()).isEqualTo(code));
  }
}
