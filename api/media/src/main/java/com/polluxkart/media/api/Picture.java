package com.polluxkart.media.api;

import java.util.List;
import java.util.UUID;

/**
 * A picture that shoppers can see.
 *
 * @param files the same picture in several sizes, the smallest first. A browser takes the one that fits
 */
public record Picture(UUID id, List<File> files) {

  /**
   * @param address where a browser finds it. What is there never changes
   * @param width in pixels, as {@code height}. A page keeps the place free with them
   */
  public record File(String address, int width, int height) {}
}
