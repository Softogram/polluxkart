package com.polluxkart.media.internal;

import com.polluxkart.audit.api.Actor;
import com.polluxkart.audit.api.AuditEntry;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.media.api.MediaApi;
import com.polluxkart.media.api.Picture;
import com.polluxkart.media.internal.store.PictureStore;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Takes pictures from admins, and knows where each one is. */
@Service
public class Pictures implements MediaApi {

  private final PictureStore store;
  private final MediaSettings settings;
  private final JdbcClient database;
  private final TransactionTemplate transaction;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  Pictures(
      PictureStore store,
      MediaSettings settings,
      JdbcClient database,
      TransactionTemplate transaction,
      ApplicationEventPublisher events,
      Clock clock) {
    this.store = store;
    this.settings = settings;
    this.database = database;
    this.transaction = transaction;
    this.events = events;
    this.clock = clock;
  }

  /**
   * The files are stored before we write down that they exist. So what we know about is always there, and a
   * file that nobody knows harms nobody.
   */
  public Picture add(UserId admin, byte[] upload) {
    String sha256 = sha256Of(upload);
    List<Picture> known = find(sha256);
    if (!known.isEmpty()) {
      return known.getFirst();
    }
    PictureFiles picture = PictureFiles.read(upload);
    try {
      for (PictureFiles.File file : picture.inOurSizes()) {
        store.put(nameOf(sha256, file.longerSide()), file.jpeg());
      }
      store.put(previewOf(sha256), picture.preview());
    } catch (IOException e) {
      throw new ServiceException(
          MediaErrorCode.PICTURE_STORE_UNAVAILABLE, "the picture could not be stored", e);
    }
    return transaction.execute(status -> remember(admin, sha256, picture.size()));
  }

  private Picture remember(UserId admin, String sha256, PictureFiles.Size size) {
    int added =
        database
            .sql(
                """
                INSERT INTO media.pictures (sha256, width, height, uploaded_at)
                VALUES (:sha256, :width, :height, :now)
                ON CONFLICT (sha256) DO NOTHING
                """)
            .param("sha256", sha256)
            .param("width", size.width())
            .param("height", size.height())
            .param("now", Timestamp.from(clock.instant()))
            .update();
    Picture picture = find(sha256).getFirst();
    if (added == 1) {
      events.publishEvent(
          AuditEntry.now(
              clock,
              Actor.admin(admin),
              AuditedAction.PICTURE_UPLOADED,
              picture.id().toString()));
    }
    return picture;
  }

  private List<Picture> find(String sha256) {
    return database
        .sql("SELECT * FROM media.pictures WHERE sha256 = :sha256")
        .param("sha256", sha256)
        .query(this::picture)
        .list();
  }

  @Override
  public List<Picture> picturesWith(List<UUID> ids) {
    if (ids.isEmpty()) {
      return List.of();
    }
    return database
        .sql("SELECT * FROM media.pictures WHERE id IN (:ids)")
        .param("ids", ids)
        .query(this::picture)
        .list();
  }

  private Picture picture(ResultSet row, int number) throws SQLException {
    String sha256 = row.getString("sha256");
    var sent = new PictureFiles.Size(row.getInt("width"), row.getInt("height"));
    return new Picture(
        row.getObject("id", UUID.class),
        PictureFiles.SIDES.stream()
            .map(side -> file(nameOf(sha256, side), sent.within(side)))
            .toList(),
        file(previewOf(sha256), PictureFiles.PREVIEW));
  }

  private Picture.File file(String name, PictureFiles.Size size) {
    return new Picture.File(settings.address() + "/" + name, size.width(), size.height());
  }

  private static String nameOf(String sha256, int longerSide) {
    return sha256 + "-" + longerSide + ".jpg";
  }

  private static String previewOf(String sha256) {
    return sha256 + "-preview.jpg";
  }

  private static String sha256Of(byte[] file) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("every Java has SHA-256", e);
    }
  }
}
