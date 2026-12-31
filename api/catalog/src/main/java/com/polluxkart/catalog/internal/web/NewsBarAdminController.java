package com.polluxkart.catalog.internal.web;

import com.polluxkart.catalog.internal.NewsBar;
import com.polluxkart.catalog.internal.NewsBarAdmin;
import com.polluxkart.shared.Tidy;
import com.polluxkart.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Where an admin writes the sentence in the thin bar above the header of every page for shoppers (#438). */
@RestController
@RequestMapping("/api/v1/admin/catalog/news-bar")
class NewsBarAdminController {

  private final NewsBarAdmin bar;

  NewsBarAdminController(NewsBarAdmin bar) {
    this.bar = bar;
  }

  @GetMapping
  View readNewsBarAsAdmin() {
    NewsBar now = bar.read();
    return new View(now.sentence(), now.version());
  }

  /** @param version of the bar that the form showed. 409 when somebody changed it since */
  @PutMapping
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeNewsBar(
      @AuthenticationPrincipal UserId admin, @RequestParam long version, @Valid @RequestBody Form form) {
    bar.change(admin, version, form.sentence());
  }

  /**
   * @param sentence null when there is no bar
   * @param version to send back with a change
   */
  record View(@Nullable String sentence, long version) {}

  /** @param sentence plain text on one line. Null, or only spaces, takes the bar away */
  record Form(@Nullable @Size(max = NewsBar.LONGEST) String sentence) {

    Form {
      sentence = Tidy.text(sentence);
    }
  }
}
