package com.polluxkart.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** Every service depends on shared-kernel, so a type added here couples all of them at once. */
class SharedKernelStaysSmallTest {

  @Test
  void holdsOnlyTheAgreedTypes() throws IOException, URISyntaxException {
    Path classes =
        Path.of(Money.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    try (var files = Files.walk(classes)) {
      var types =
          files
              .map(file -> classes.relativize(file).toString())
              .filter(name -> name.endsWith(".class") && !name.endsWith("package-info.class"))
              .map(name -> name.replace(".class", "").replace('/', '.').replace('\\', '.'));

      assertThat(types)
          .as("a new type here needs a dated entry in docs/platform/decisions.md first")
          .containsExactlyInAnyOrder(
              "com.polluxkart.shared.Money",
              "com.polluxkart.shared.EmailAddress",
              "com.polluxkart.shared.UserId",
              "com.polluxkart.shared.SkuId",
              "com.polluxkart.shared.OrderId",
              "com.polluxkart.shared.ErrorCode",
              "com.polluxkart.shared.ErrorCategory",
              "com.polluxkart.shared.ServiceException",
              "com.polluxkart.shared.Secret",
              "com.polluxkart.shared.IndianState",
              "com.polluxkart.shared.Tidy",
              "com.polluxkart.shared.EncryptionKey",
              "com.polluxkart.shared.Limit",
              "com.polluxkart.shared.RateLimiter",
              "com.polluxkart.shared.Job",
              "com.polluxkart.shared.OurShop");
    }
  }
}
