package com.polluxkart.media.internal.store;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** A folder on your own machine, so that nobody needs an account at Amazon to work on the shop. */
record FolderPictureStore(Path folder) implements PictureStore {

  /** Written under another name first, so nobody ever sees half a picture. */
  @Override
  public void put(String name, byte[] jpeg) throws IOException {
    Files.createDirectories(folder);
    Path unfinished = Files.createTempFile(folder, "unfinished-", "");
    Files.write(unfinished, jpeg);
    // The program that shows the pictures runs as somebody else.
    unfinished.toFile().setReadable(true, false);
    Files.move(unfinished, folder.resolve(name), StandardCopyOption.ATOMIC_MOVE);
  }
}
