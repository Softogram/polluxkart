package com.polluxkart.catalog.internal;

import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.catalog.internal.persistence.NewsBars;
import com.polluxkart.shared.UserId;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Where an admin writes the one sentence above the header of every page for shoppers, and takes it away (#438). */
@Service
public class NewsBarAdmin {

  private final NewsBars bars;
  private final AdminLog log;
  private final WebsiteNews news;

  NewsBarAdmin(NewsBars bars, AdminLog log, WebsiteNews news) {
    this.bars = bars;
    this.log = log;
    this.news = news;
  }

  public NewsBar read() {
    return bars.read();
  }

  /**
   * @param version of the bar that the admin saw. When somebody else has changed it since, nothing changes
   * @param sentence null takes the bar away
   */
  @Transactional
  public void change(UserId admin, long version, @Nullable String sentence) {
    NewsBar before = bars.hold();
    Versions.mustBeTheNewest(version, before.version());
    // A save that changes nothing leaves no trace.
    if (Objects.equals(before.sentence(), sentence)) {
      return;
    }
    bars.change(sentence);
    log.write(
        admin,
        AuditedAction.NEWS_BAR_CHANGED,
        List.of(new Change(AuditedField.NEWS_BAR_SENTENCE, before.sentence(), sentence)));
    news.aboutNewsBar();
  }
}
