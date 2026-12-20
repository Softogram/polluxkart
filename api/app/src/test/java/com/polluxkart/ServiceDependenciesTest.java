package com.polluxkart;

import static java.util.stream.Collectors.toCollection;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.ApplicationModule;
import org.w3c.dom.Element;

/**
 * Who may depend on whom is written in three places: the owner's table, the Maven files and each
 * service's own declaration. This test keeps them the same.
 */
class ServiceDependenciesTest {

  private static final Path API = Path.of("").toAbsolutePath().getParent();
  private static final Path TABLE =
      API.resolveSibling("docs/design/high-level/service-boundaries.md");

  @Test
  void theTableListsThirteenServices() throws IOException {
    assertThat(ruleSeven().keySet())
        .containsExactlyInAnyOrder(
            "identity", "catalog", "media", "inventory", "cart", "order", "payment", "invoice",
            "shipping", "promotion", "review", "notification", "audit");
  }

  @Test
  void mavenFollowsTheTable() throws Exception {
    var table = ruleSeven();
    var maven = new TreeMap<String, Set<String>>();
    for (String service : table.keySet()) {
      maven.put(service, polluxkartDependencies(service));
    }
    assertThat(maven).isEqualTo(table);
    assertThat(polluxkartDependencies("app")).isEqualTo(withShared(table.keySet()));
    assertThat(polluxkartDependencies("shared-kernel")).isEmpty();
  }

  @Test
  void everyServiceDeclaresTheSameDependencies() throws Exception {
    var table = ruleSeven();
    var declared = new TreeMap<String, Set<String>>();
    for (String service : table.keySet()) {
      var module =
          Class.forName("com.polluxkart." + service + ".package-info")
              .getAnnotation(ApplicationModule.class);
      declared.put(
          service,
          Arrays.stream(module.allowedDependencies())
              .map(name -> name.equals("shared") ? "shared-kernel" : name)
              .peek(name -> assertThat(name).matches("shared-kernel|[a-z]+::api"))
              .map(name -> name.replace("::api", ""))
              .collect(toCollection(TreeSet::new)));
    }
    assertThat(declared).isEqualTo(table);
  }

  /** Reads the Rule 7 table. Every service may use shared-kernel, so the table does not repeat it. */
  private static Map<String, Set<String>> ruleSeven() throws IOException {
    String section = Files.readString(TABLE).split("\n## Rule 7")[1].split("\n## ")[0];
    var rows = new TreeMap<String, Set<String>>();
    section
        .lines()
        .filter(line -> line.matches("\\| [a-z-]+ \\| .* \\|"))
        .map(line -> line.split("\\|"))
        .forEach(
            cells -> {
              String service = cells[1].strip();
              if (!service.equals("app") && !service.equals("shared-kernel")) {
                rows.put(service, withShared(Set.of(cells[2].strip().split(",\\s*"))));
              }
            });
    return rows;
  }

  private static Set<String> withShared(Set<String> services) {
    var all = new TreeSet<>(services);
    all.add("shared-kernel");
    return all;
  }

  private static Set<String> polluxkartDependencies(String module) throws Exception {
    var pom =
        DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(API.resolve(module).resolve("pom.xml").toFile());
    var found = new TreeSet<String>();
    var dependencies = pom.getElementsByTagName("dependency");
    for (int i = 0; i < dependencies.getLength(); i++) {
      var dependency = (Element) dependencies.item(i);
      if (text(dependency, "groupId").equals("com.polluxkart")) {
        found.add(text(dependency, "artifactId"));
      }
    }
    return found;
  }

  private static String text(Element parent, String tag) {
    return parent.getElementsByTagName(tag).item(0).getTextContent().strip();
  }
}
