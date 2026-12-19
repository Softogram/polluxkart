package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springdoc.webmvc.api.OpenApiWebMvcResource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

/** The website's code is generated from this file, so a file that is behind breaks the website. */
@IntegrationTest
@TestPropertySource(properties = "springdoc.api-docs.enabled=true")
@Import(ApiDescription.class)
class ApiDescriptionTest {

  private static final Path FILE = Path.of("../openapi/openapi.json");

  @Autowired private OpenApiWebMvcResource springdoc;

  @Test
  void theFileDescribesTheApiAsItIs() throws Exception {
    String now = ApiDescription.of(springdoc);
    if ("write".equals(System.getProperty("api.description"))) {
      write(now);
    }

    assertThat(FILE)
        .as("The API has changed. Write the file again, see \"The API's description\" in api/README.md")
        .exists()
        .content()
        .isEqualTo(now);
  }

  private static void write(String description) throws IOException {
    Files.createDirectories(FILE.getParent());
    Files.writeString(FILE, description);
  }
}
