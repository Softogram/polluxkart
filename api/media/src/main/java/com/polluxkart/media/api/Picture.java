package com.polluxkart.media.api;

import java.util.List;
import java.util.UUID;

/**
 * A picture that shoppers can see.
 *
 * @param files the same picture in several sizes, the smallest first. A browser takes the one that fits
 * @param preview the same picture on white, for apps such as WhatsApp that show one beside a link. They all want
 *     the same shape, whatever shape the picture has
 */
public record Picture(UUID id, List<File> files, File preview) {

  /**
   * @param address where a browser finds it. What is there never changes
   * @param width in pixels, as {@code height}. A page keeps the place free with them
   */
  public record File(String address, int width, int height) {}
}
