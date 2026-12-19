package com.polluxkart.identity.internal.web;

import static java.util.Map.entry;

import java.util.List;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * Finds a name that a shopper recognises, such as "Chrome on Android", in what a browser says about
 * itself. That text is long, and different for every version and phone. We keep nothing else of it.
 */
final class BrowserName {

  /** The first one that fits. Most of them also claim to be Chrome, and Chrome claims to be Safari. */
  private static final List<Entry<String, String>> BROWSERS =
      List.of(
          entry("Edg", "Edge"),
          entry("SamsungBrowser", "Samsung Internet"),
          entry("OPR/", "Opera"),
          entry("UCBrowser", "UC Browser"),
          entry("Firefox", "Firefox"),
          entry("FxiOS", "Firefox"),
          entry("CriOS", "Chrome"),
          entry("Chrome", "Chrome"),
          entry("Safari", "Safari"));

  private static final List<Entry<String, String>> SYSTEMS =
      List.of(
          entry("iPhone", "iPhone"),
          entry("iPad", "iPad"),
          entry("Android", "Android"),
          entry("Windows", "Windows"),
          entry("Macintosh", "Mac"),
          entry("CrOS", "Chromebook"),
          entry("Linux", "Linux"));

  private BrowserName() {}

  /** Returns null when it says nothing that we know. */
  static @Nullable String in(@Nullable String userAgent) {
    if (userAgent == null) {
      return null;
    }
    String name =
        Stream.of(firstIn(userAgent, BROWSERS), firstIn(userAgent, SYSTEMS))
            .flatMap(Optional::stream)
            .collect(Collectors.joining(" on "));
    return name.isEmpty() ? null : name;
  }

  private static Optional<String> firstIn(String userAgent, List<Entry<String, String>> known) {
    return known.stream()
        .filter(name -> userAgent.contains(name.getKey()))
        .map(Entry::getValue)
        .findFirst();
  }
}
