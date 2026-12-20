package com.polluxkart.catalog.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.shared.ServiceException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class SlugsTest {

  @ParameterizedTest
  @CsvSource({
    "Phones,                phones",
    "Phones & Tablets,      phones-tablets",
    "'  4K TVs (LED) ',     4k-tvs-led",
    "Café Crème,            cafe-creme",
    "ﬁlters,                filters",
    "Phones (फ़ोन),          phones",
    "TITLE,                 title"
  })
  void aNameBecomesAWebAddress(String name, String slug) {
    assertThat(Slugs.of(name)).isEqualTo(slug);
  }

  @ParameterizedTest
  @ValueSource(strings = {"फ़ोन", "!?", " "})
  void aNameWithoutLatinLettersGivesNone(String name) {
    assertThatThrownBy(() -> Slugs.of(name))
        .isInstanceOfSatisfying(
            ServiceException.class,
            refused ->
                assertThat(refused.errorCode()).isEqualTo(CatalogErrorCode.NAME_WITHOUT_LETTERS));
  }
}
