package com.polluxkart.media.internal.store;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;

/** Keeps the files of pictures. */
public interface PictureStore {

  /**
   * Storing the same file again changes nothing.
   *
   * @throws IOException when it may not be stored
   */
  void put(String name, byte[] jpeg) throws IOException;

  /** The address has the form that {@code MediaSettings} describes. */
  static PictureStore at(URI address) {
    return switch (address.getScheme()) {
      case "s3" -> S3PictureStore.in(address.getHost(), address.getPath().substring(1));
      case "file" -> new FolderPictureStore(Path.of(address));
      default -> throw new IllegalArgumentException("no store of pictures at " + address);
    };
  }
}
