package com.polluxkart.media;

import static com.polluxkart.Browser.atOnce;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.Photo;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.http.HttpRequest.BodyPublishers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** How an admin uploads a picture, and what becomes of a file that is none. */
@IntegrationTest
class PicturesTest {

  private static final String PICTURES = "/api/v1/admin/media/pictures";

  @TempDir private static Path place;

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;

  private Person admin;
  private Browser browser;
  private Path folder;

  @DynamicPropertySource
  static void storeInAFolderOfItsOwn(DynamicPropertyRegistry settings) {
    settings.add("polluxkart.media.store", () -> place.resolve("pictures").toUri().toString());
  }

  @BeforeEach
  void anAdminAndNoFiles() throws IOException {
    admin = people.admin(port);
    browser = admin.browser();
    folder = place.resolve("pictures");
    for (String name : stored()) {
      Files.delete(folder.resolve(name));
    }
  }

  @Test
  void aPictureIsStoredInSeveralSizes() throws IOException {
    JsonNode picture = accepted(upload(Photo.jpeg(1600, 1200)));

    List<String> sizes =
        picture
            .required("files")
            .valueStream()
            .map(file -> file.required("width") + "x" + file.required("height"))
            .toList();
    assertThat(sizes).containsExactly("320x240", "640x480", "1280x960");
    // One more for apps that show a picture beside a link.
    List<String> previews =
        stored().stream().filter(name -> name.endsWith("-preview.jpg")).toList();
    assertThat(stored()).hasSize(4);
    assertThat(previews).hasSize(1);
    var preview = ImageIO.read(folder.resolve(previews.getFirst()).toFile());
    assertThat(preview.getWidth()).isEqualTo(1200);
    assertThat(preview.getHeight()).isEqualTo(630);
    for (JsonNode file : picture.required("files")) {
      String address = file.required("address").asString();
      assertThat(address).matches("https://media\\.shop\\.test/[0-9a-f]{64}-(320|640|1280)\\.jpg");
      Path name = folder.resolve(address.substring(address.lastIndexOf('/') + 1));
      var painted = ImageIO.read(name.toFile());
      assertThat(painted.getWidth()).isEqualTo(file.required("width").asInt());
      assertThat(painted.getHeight()).isEqualTo(file.required("height").asInt());
      // The program that shows it to browsers runs as somebody else.
      assertThat(Files.getPosixFilePermissions(name)).contains(PosixFilePermission.OTHERS_READ);
    }
  }

  @Test
  void aWebPageIsNoPictureWhateverItIsCalled() throws IOException {
    byte[] page = "<!doctype html><script>alert(1)</script>".getBytes();

    Answer answer = upload(page);

    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("picture_unreadable");
    assertThat(stored()).isEmpty();
  }

  /** The browser of an admin makes a JPEG of every picture, so nothing else has a reason to come. */
  @ParameterizedTest
  @ValueSource(strings = {"image/png", "image/svg+xml", "text/html", "application/json"})
  void nothingButAJpegIsTaken(String type) throws IOException {
    byte[] photo = Photo.jpeg(640, 480);

    Answer answer = browser.upload(PICTURES, type, BodyPublishers.ofByteArray(photo));

    assertThat(answer.status()).isEqualTo(415);
    assertThat(stored()).isEmpty();
  }

  @Test
  void aPictureOfTheWrongSizeIsRefused() throws IOException {
    for (byte[] wrong : List.of(Photo.jpeg(639, 200), Photo.jpeg(2001, 10))) {
      assertThat(upload(wrong).code()).isEqualTo("picture_wrong_size");
    }
    assertThat(stored()).isEmpty();
  }

  /** The rest of a JPEG after its end means nothing, so it can make the file as large as we need. */
  @ParameterizedTest
  @CsvSource({
    "true,  4194304, 201",
    "true,  4194305, 413",
    "false, 131072,  201",
    "false, 131073,  413"
  })
  void aFileHasALimitAlsoWhenItDoesNotSayHowLongItIs(boolean says, int bytes, int status) {
    byte[] file = Arrays.copyOf(Photo.jpeg(640, 480), bytes);
    var body =
        says
            ? BodyPublishers.ofByteArray(file)
            : BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(file));

    assertThat(browser.upload(PICTURES, "image/jpeg", body).status()).isEqualTo(status);
  }

  @Test
  void twoAdminsWhoUploadTheSamePictureGetOne() throws Exception {
    Browser other = people.admin(port).browser();
    for (int round = 0; round < 5; round++) {
      byte[] photo = Photo.jpeg(800, 600);
      var body = BodyPublishers.ofByteArray(photo);

      List<Answer> answers =
          atOnce(() -> upload(photo), () -> other.upload(PICTURES, "image/jpeg", body));

      JsonNode picture = accepted(answers.get(0));
      assertThat(accepted(answers.get(1))).isEqualTo(picture);
      assertThat(entriesAbout(picture)).hasSize(1);
    }
    assertThat(stored()).hasSize(5 * 4);
  }

  /** Our program may one day paint it differently, and what is at an address never changes. */
  @Test
  void aPictureThatWeHaveIsNotStoredAgain() throws IOException {
    byte[] photo = Photo.jpeg(800, 600);
    JsonNode first = accepted(upload(photo));
    for (String name : stored()) {
      Files.delete(folder.resolve(name));
    }

    assertThat(accepted(upload(photo))).isEqualTo(first);
    assertThat(stored()).isEmpty();
  }

  @Test
  void theAuditLogSaysWhoUploadedIt() {
    JsonNode picture = accepted(upload(Photo.jpeg(800, 600)));

    assertThat(entriesAbout(picture)).containsExactly("PICTURE_UPLOADED " + admin.id());
  }

  @Test
  void aPictureThatCouldNotBeStoredDoesNotExist() throws IOException {
    byte[] photo = Photo.jpeg(800, 600);
    long before = count();
    Files.deleteIfExists(folder);
    Files.createFile(folder); // A file in its place, so nothing can be put there.
    try {
      Answer answer = upload(photo);

      assertThat(answer.status()).isEqualTo(503);
      assertThat(answer.code()).isEqualTo("picture_store_unavailable");
      assertThat(count()).isEqualTo(before);
    } finally {
      Files.delete(folder);
    }
    accepted(upload(photo));
    assertThat(stored()).hasSize(4);
  }

  /** The name of its files must never change, and an old page may still show them. */
  @ParameterizedTest
  @ValueSource(strings = {"UPDATE media.pictures SET width = 1", "DELETE FROM media.pictures"})
  void theShopCannotChangeOrDeleteAPicture(String change) {
    assertThatThrownBy(() -> database.update(change))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("permission denied");
  }

  @ParameterizedTest
  @CsvSource({
    "pictures_sha256_form,  0,  1, 1",
    "pictures_width_range,  64, 0, 1",
    "pictures_height_range, 64, 1, 0"
  })
  void theDatabaseRefusesWhatOurCodeMustNotSend(String rule, int signs, int width, int height) {
    assertThatThrownBy(
            () ->
                database.update(
                    "INSERT INTO media.pictures (sha256, width, height, uploaded_at) VALUES (?, ?, ?, now())",
                    "0".repeat(signs),
                    width,
                    height))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("\"" + rule + "\"");
  }

  private Answer upload(byte[] file) {
    return browser.upload(PICTURES, "image/jpeg", BodyPublishers.ofByteArray(file));
  }

  private static JsonNode accepted(Answer answer) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    return new JsonMapper().readTree(answer.body());
  }

  /** The names of all files, also of those that were never finished. */
  private List<String> stored() throws IOException {
    if (!Files.isDirectory(folder)) {
      return List.of();
    }
    try (var files = Files.list(folder)) {
      return files.map(file -> file.getFileName().toString()).toList();
    }
  }

  private long count() {
    return database.queryForObject("SELECT count(*) FROM media.pictures", Long.class);
  }

  private List<String> entriesAbout(JsonNode picture) {
    UUID id = UUID.fromString(picture.required("id").asString());
    return await()
        .atMost(Duration.ofSeconds(10))
        .until(
            () ->
                database.queryForList(
                    "SELECT action || ' ' || actor_id FROM audit.audit_log WHERE subject = ?",
                    String.class,
                    id.toString()),
            found -> !found.isEmpty());
  }
}
