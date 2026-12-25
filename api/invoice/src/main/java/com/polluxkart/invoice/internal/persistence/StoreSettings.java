package com.polluxkart.invoice.internal.persistence;

import com.polluxkart.invoice.internal.SavedSettings;
import com.polluxkart.invoice.internal.Signature;
import com.polluxkart.invoice.internal.TaxSettings;
import com.polluxkart.invoice.internal.TaxSettings.Details;
import com.polluxkart.shared.IndianState;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The shop's tax settings, in a table of one row, and the picture of its signature, in another one. */
@Repository
public class StoreSettings {

  private static final String SETTINGS =
      """
      settings.state, settings.legal_name, settings.gstin, settings.address_line1, settings.address_line2,
      settings.city, settings.pincode, settings.invoice_prefix, settings.version
      """;

  private final JdbcClient database;

  StoreSettings(JdbcClient database) {
    this.database = database;
  }

  /** In one query, so always from one moment. It does not read the picture. */
  public SavedSettings read() {
    return database
        .sql(
            "SELECT "
                + SETTINGS
                + """
                , signature.sha256, signature.version AS signature_version
                FROM invoice.store_settings settings CROSS JOIN invoice.store_signature signature
                """)
        .query(
            (row, number) ->
                new SavedSettings(
                    saved(row, number),
                    new Signature(row.getString("sha256"), row.getLong("signature_version"))))
        .single();
  }

  /** And holds the settings until the transaction ends, so that a second admin waits. */
  public TaxSettings.Saved hold() {
    return database
        .sql("SELECT " + SETTINGS + " FROM invoice.store_settings settings FOR UPDATE")
        .query(StoreSettings::saved)
        .single();
  }

  /** @param settings with details, because what was typed in once is replaced and never taken away */
  public void change(TaxSettings settings) {
    Details details = settings.details();
    if (details == null) {
      throw new IllegalArgumentException("the details of the shop are never taken away");
    }
    database
        .sql(
            """
            UPDATE invoice.store_settings
               SET state = :state, legal_name = :legalName, gstin = :gstin, address_line1 = :line1,
                   address_line2 = :line2, city = :city, pincode = :pincode, invoice_prefix = :prefix,
                   version = version + 1
            """)
        .param("state", settings.state().name())
        .param("legalName", details.legalName())
        .param("gstin", details.gstin())
        .param("line1", details.addressLine1())
        .param("line2", details.addressLine2())
        .param("city", details.city())
        .param("pincode", details.pincode())
        .param("prefix", details.prefix())
        .update();
  }

  /** The picture, or null while there is none. */
  public byte @Nullable [] signature() {
    return database
        .sql("SELECT picture FROM invoice.store_signature")
        .query((row, number) -> new Picture(row.getBytes("picture")))
        .single()
        .jpeg();
  }

  public Signature holdSignature() {
    return database
        .sql("SELECT sha256, version FROM invoice.store_signature FOR UPDATE")
        .query((row, number) -> new Signature(row.getString("sha256"), row.getLong("version")))
        .single();
  }

  public void changeSignature(byte[] jpeg, String sha256) {
    database
        .sql("UPDATE invoice.store_signature SET picture = :picture, sha256 = :sha256, version = version + 1")
        .param("picture", jpeg)
        .param("sha256", sha256)
        .update();
  }

  /** A query cannot answer with null itself. */
  private record Picture(byte @Nullable [] jpeg) {}

  private static TaxSettings.Saved saved(ResultSet row, int number) throws SQLException {
    // The database keeps all of them or none.
    String legalName = row.getString("legal_name");
    Details details =
        legalName == null
            ? null
            : new Details(
                legalName,
                row.getString("gstin"),
                row.getString("address_line1"),
                row.getString("address_line2"),
                row.getString("city"),
                row.getString("pincode"),
                row.getString("invoice_prefix"));
    return new TaxSettings.Saved(
        new TaxSettings(IndianState.valueOf(row.getString("state")), details), row.getLong("version"));
  }
}
