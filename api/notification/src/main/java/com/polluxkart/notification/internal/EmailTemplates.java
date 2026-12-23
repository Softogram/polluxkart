package com.polluxkart.notification.internal;

import com.polluxkart.notification.internal.transport.OutgoingEmail;
import com.polluxkart.shared.EmailAddress;
import com.polluxkart.shared.OurShop;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.thymeleaf.TemplateSpec;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

/**
 * Fills in the texts of the emails. Each email has two files in {@code resources/email}: {@code .txt},
 * whose first line is the subject, and {@code .html}. In a file, {@code email} is the record that the
 * caller passed, {@code format} writes a moment or a link, see {@link Formats}, and {@code shop} is the name of the
 * shop. What all emails share is in {@code parts}.
 */
@Component
class EmailTemplates {

  private static final String SUBJECT = "Subject: ";

  private final SpringTemplateEngine engine = new SpringTemplateEngine();
  private final Formats format;
  private final String nameStart;
  private final String nameEnd;

  @Autowired
  EmailTemplates(SiteSettings site) {
    this(site, OurShop.NAME_START, OurShop.NAME_END);
  }

  /** The name of the shop in two parts, because the logo writes the second one in another colour. */
  EmailTemplates(SiteSettings site, String nameStart, String nameEnd) {
    this.format = new Formats(site.publicUrl());
    this.nameStart = nameStart;
    this.nameEnd = nameEnd;
    var files = new ClassLoaderTemplateResolver(EmailTemplates.class.getClassLoader());
    files.setPrefix("email/");
    files.setCharacterEncoding("UTF-8");
    engine.setTemplateResolver(files);
  }

  OutgoingEmail fill(String template, EmailAddress to, Object email) {
    var values =
        new Context(
            Locale.ENGLISH,
            Map.of(
                "email", email,
                "format", format,
                "shop", nameStart + nameEnd,
                "nameStart", nameStart,
                "nameEnd", nameEnd));
    String text = engine.process(new TemplateSpec(template + ".txt", TemplateMode.TEXT), values);
    // The subject ends with its line, so a value can never add a line of its own to the email's head.
    String[] parts = text.split("\\R", 2);
    if (parts.length < 2 || !parts[0].startsWith(SUBJECT)) {
      throw new IllegalStateException(template + ".txt does not start with a subject");
    }
    String subject = parts[0].substring(SUBJECT.length()).strip();
    String footer = engine.process(new TemplateSpec("parts/footer.txt", TemplateMode.TEXT), values);
    values.setVariable("subject", subject);
    String html = engine.process(new TemplateSpec(template + ".html", TemplateMode.HTML), values);
    return new OutgoingEmail(to, subject, parts[1].strip() + "\n\n" + footer, html);
  }
}
