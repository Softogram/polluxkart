package com.polluxkart.catalog.internal.web;

import com.polluxkart.catalog.internal.NewsBarAdmin;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The sentence in the thin bar above the header of every page for shoppers (#438). Everybody may read it, and the
 * website keeps it for everybody.
 */
@RestController
class NewsBarController {

  private final NewsBarAdmin bar;

  NewsBarController(NewsBarAdmin bar) {
    this.bar = bar;
  }

  @GetMapping("/api/v1/news-bar")
  View readNewsBar() {
    return new View(bar.read().sentence());
  }

  /** @param sentence plain text of at most 120 letters, or null when there is no bar */
  record View(@Nullable String sentence) {}
}
