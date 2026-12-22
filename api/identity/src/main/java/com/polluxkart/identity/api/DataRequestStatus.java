package com.polluxkart.identity.api;

/** Where a shopper's request for their data stands. The names are kept for years, so they never change. */
public enum DataRequestStatus {
  /** The file is being made, or the server stopped while it was. */
  STARTED,
  /** The file was made and sent. */
  DONE,
  /** A part could not be read, and the shopper got no file. */
  FAILED
}
