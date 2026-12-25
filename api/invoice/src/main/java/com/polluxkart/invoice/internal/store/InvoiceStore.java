package com.polluxkart.invoice.internal.store;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;

/** Keeps the PDFs of the invoices and of the credit notes. Nothing in it has a public address: only the API hands a file out. */
public interface InvoiceStore {

  /**
   * Storing the same file again changes nothing.
   *
   * @throws IOException when it may not be stored
   */
  void put(String name, byte[] pdf) throws IOException;

  /** @throws IOException when there is no such file, and when it could not be read */
  byte[] get(String name) throws IOException;

  /** The address has the form that {@code InvoiceSettings} describes. */
  static InvoiceStore at(URI address) {
    return switch (address.getScheme()) {
      case "s3" -> S3InvoiceStore.in(address.getHost(), address.getPath().substring(1));
      case "file" -> new FolderInvoiceStore(Path.of(address));
      default -> throw new IllegalArgumentException("no store of invoices at " + address);
    };
  }
}
