package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.shared.ErrorCode;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The website decides what to show by the code alone, so a code has one form and one meaning. */
class ErrorCodesTest {

  @Test
  void everyCodeOfTheShopIsWellFormedAndUsedOnce() {
    var codes = ErrorCodes.ofTheShop();

    assertThat(codes).extracting(ErrorCode::code).contains("not_found", "internal_error");
    assertThat(problemsIn(codes)).isEmpty();
  }

  @Test
  void aCodeTwoServicesShareAndAMisshapenOneAreRefused() {
    var codes = ErrorCodes.in(new ClassFileImporter(), "errorcodefixtures");

    assertThat(problemsIn(codes))
        .containsExactlyInAnyOrder(
            "sold_out is in both CartError and StockError",
            "SoldOut is not in the form small_letters_with_underscores",
            "cart_empty has no title");
  }

  private static List<String> problemsIn(List<ErrorCode> codes) {
    var problems = new ArrayList<String>();
    var owners = new HashMap<String, String>();
    for (ErrorCode code : codes) {
      String owner = ((Enum<?>) code).getDeclaringClass().getSimpleName();
      String other = owners.putIfAbsent(code.code(), owner);
      if (other != null) {
        problems.add("%s is in both %s and %s".formatted(code.code(), min(owner, other), max(owner, other)));
      }
      if (!code.code().matches("[a-z][a-z0-9]*(_[a-z0-9]+)*")) {
        problems.add(code.code() + " is not in the form small_letters_with_underscores");
      }
      if (code.title().isBlank()) {
        problems.add(code.code() + " has no title");
      }
    }
    return problems;
  }

  private static String min(String a, String b) {
    return a.compareTo(b) < 0 ? a : b;
  }

  private static String max(String a, String b) {
    return a.compareTo(b) < 0 ? b : a;
  }
}
