package com.polluxkart.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/** Who is who on the pages of admins, such as the history of the stock. */
@IntegrationTest
class AdminNamesTest {

  private static final String NAMES = "/api/v1/admin/users/names";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;

  @Test
  void anAdminIsCalledByTheirNameOrElseByTheirEmailAddress() {
    Person named = people.admin(port);
    Person unnamed = people.admin(port);
    database.update("UPDATE identity.users SET name = 'Ramesh Gupta' WHERE id = ?", named.id());
    String email =
        database.queryForObject(
            "SELECT email FROM identity.users WHERE id = ?", String.class, unnamed.id());
    UUID nobody = UUID.randomUUID();

    Answer answer =
        named
            .browser()
            .get(NAMES + "?id=" + named.id() + "&id=" + nobody + "&id=" + unnamed.id() + "&id=" + named.id());

    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    assertThat(answer.body())
        .contains("{\"id\":\"" + named.id() + "\",\"name\":\"Ramesh Gupta\"}")
        .contains("{\"id\":\"" + unnamed.id() + "\",\"name\":\"" + email + "\"}")
        .doesNotContain(nobody.toString());
    assertThat(answer.body().split("\"id\"")).hasSize(3);
  }

  @Test
  void askingForNobodyOrForTooManyIsRefused() {
    Browser admin = people.admin(port).browser();
    String many = "id=" + UUID.randomUUID() + "&id=" + UUID.randomUUID();
    for (int i = 0; i < 99; i++) {
      many += "&id=" + UUID.randomUUID();
    }

    assertThat(admin.get(NAMES).status()).isEqualTo(400);
    assertThat(admin.get(NAMES + "?" + many).status()).isEqualTo(400);
  }

  /** Every address of an admin is also in WhoMayCallWhatTest. This one names a person, so once more. */
  @Test
  void aShopperLearnsNoNames() {
    Person shopper = people.shopper(port);

    assertThat(shopper.browser().get(NAMES + "?id=" + shopper.id()).status()).isEqualTo(403);
    assertThat(new Browser(port).get(NAMES + "?id=" + shopper.id()).status()).isEqualTo(401);
  }
}
