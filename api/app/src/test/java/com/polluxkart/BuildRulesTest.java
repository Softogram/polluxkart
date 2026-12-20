package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Rules about the files under api/ that the compiler cannot check. */
class BuildRulesTest {

  private static final Path API = Path.of("").toAbsolutePath().getParent();

  @Test
  void onlyTheParentChoosesVersions() throws IOException {
    for (Path pom : files().filter(f -> f.endsWith("pom.xml")).toList()) {
      if (pom.equals(API.resolve("pom.xml"))) {
        continue;
      }
      String withoutParent = Files.readString(pom).replaceAll("(?s)<parent>.*?</parent>", "");
      assertThat(withoutParent).as("%s declares its own version", pom).doesNotContain("<version>");
    }
  }

  @Test
  void theRejectedWordIsNotUsed() throws IOException {
    // The owner rejected this word on 2026-09-13. It is split so that this file passes its own check.
    String rejected = "mono" + "lith";
    for (Path file : files().filter(BuildRulesTest::isText).toList()) {
      assertThat(Files.readString(file).toLowerCase(Locale.ROOT)).as("%s", file).doesNotContain(rejected);
    }
  }

  @Test
  void nothingIsNamedCommonUtilOrHelpers() throws IOException {
    var vague = Set.of("common", "util", "utils", "helper", "helpers");
    for (Path file : files().toList()) {
      for (Path part : API.relativize(file)) {
        String name = part.toString().toLowerCase(Locale.ROOT).replaceFirst("\\.java$", "");
        assertThat(vague).as("%s: name it for what it provides", file).doesNotContain(name);
      }
    }
  }

  private static Stream<Path> files() throws IOException {
    try (var walk = Files.walk(API)) {
      return walk
          .filter(Files::isRegularFile)
          .filter(f -> !API.relativize(f).toString().matches("(.*/)?target/.*"))
          .toList()
          .stream();
    }
  }

  private static boolean isText(Path file) {
    return List.of(".java", ".xml", ".md", ".yml", ".yaml", ".properties", ".sql").stream()
        .anyMatch(ending -> file.toString().endsWith(ending));
  }
}
