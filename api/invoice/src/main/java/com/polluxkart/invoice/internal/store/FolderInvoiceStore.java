package com.polluxkart.invoice.internal.store;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** A folder on your own machine, so that nobody needs an account at Amazon to work on the shop. */
record FolderInvoiceStore(Path folder) implements InvoiceStore {

  /** Written under another name first, so nobody ever reads half a file. Only the API's own user may read it. */
  @Override
  public void put(String name, byte[] pdf) throws IOException {
    Files.createDirectories(folder);
    Path unfinished = Files.createTempFile(folder, "unfinished-", "");
    Files.write(unfinished, pdf);
    Files.move(unfinished, folder.resolve(name), StandardCopyOption.ATOMIC_MOVE);
  }

  @Override
  public byte[] get(String name) throws IOException {
    return Files.readAllBytes(folder.resolve(name));
  }
}
