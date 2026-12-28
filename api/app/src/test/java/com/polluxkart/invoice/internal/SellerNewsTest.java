package com.polluxkart.invoice.internal;

import static com.polluxkart.invoice.internal.Invoicing.dayOf;
import static com.polluxkart.invoice.internal.Invoicing.inBengaluru;
import static com.polluxkart.invoice.internal.Invoicing.inLucknow;
import static com.polluxkart.invoice.internal.Invoicing.ownYear;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.IntegrationTest;
import com.polluxkart.Photo;
import com.polluxkart.shared.UserId;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Invoice tells of other seller details only when a page shows something else (#171). A new prefix needs a financial
 * year without invoices, so it is tried here, at a day of such a year. The id is that of the test plan,
 * docs/design/test/issue-171-seller-details-footer.md; what the website hears is in {@code catalog.WebsiteNewsTest}.
 */
@IntegrationTest
class SellerNewsTest {

  @Autowired private ApplicationContext shop;
  @Autowired private JdbcTemplate database;

  private Invoicing invoicing;

  @BeforeEach
  void aShopThatMayIssue() {
    invoicing = new Invoicing(shop, database);
    invoicing.complete(inLucknow("PK"));
  }

  @AfterEach
  void asANewShopHasThem() {
    invoicing.asANewShopHasThem();
  }

  /** S18: the prefix and the signature stand on invoices only. */
  @Test
  void aNewPrefixOrSignatureTellsNoPage() {
    TaxSettingsAdmin settings = invoicing.settingsAt(dayOf(ownYear(), 0));
    long before = news();

    settings.change(someone(), settings.read().typed().version(), inLucknow("AB"));
    settings.changeSignature(someone(), settings.read().signature().version(), Photo.jpeg(300, 120));

    assertThat(Objects.requireNonNull(settings.read().typed().settings().details()).prefix()).isEqualTo("AB");
    assertThat(news()).isEqualTo(before);
    settings.change(someone(), settings.read().typed().version(), inBengaluru("AB"));
    assertThat(news()).as("another address and state").isEqualTo(before + 1);
  }

  /** Each is stored together with its change, so it is there when the change is. */
  private long news() {
    return database.queryForObject(
        "SELECT count(*) FROM platform.event_publication WHERE listener_id = 'app.seller_changed'", Long.class);
  }

  private static UserId someone() {
    return new UserId(UUID.randomUUID());
  }
}
