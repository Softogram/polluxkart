package com.polluxkart.inventory.api;

/**
 * For the command that somebody runs on the server to bring in the India Post directory of pincodes. No web
 * address leads here.
 */
public interface PincodeDirectoryApi {

  /**
   * Adds the pincodes of the file that are new, and changes those whose district or state is different now.
   * It never deletes one, and a second run with the same file writes nothing. Rows that cannot be read are
   * refused and reported, and the good rows still come in.
   *
   * @param file the CSV file as it was downloaded from data.gov.in, with its line of column names
   */
  DirectoryImport importDirectory(String file);
}
