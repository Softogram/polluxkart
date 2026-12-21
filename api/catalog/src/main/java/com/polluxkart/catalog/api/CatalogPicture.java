package com.polluxkart.catalog.api;

import java.util.List;

/**
 * A picture of a product.
 *
 * @param files the same picture in several sizes, the smallest first. A browser takes the one that fits
 * @param alt what is to be seen on it, for somebody who cannot see it
 */
public record CatalogPicture(List<File> files, String alt) {

  public CatalogPicture {
    files = List.copyOf(files);
  }

  /**
   * @param address where a browser finds it. What is there never changes
   * @param width in pixels, as {@code height}. A page keeps the place free with them
   */
  public record File(String address, int width, int height) {}
}
