package com.polluxkart.notification.internal;

import com.polluxkart.notification.internal.transport.OutgoingEmail;
import com.polluxkart.shared.EmailAddress;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.thymeleaf.TemplateSpec;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

/**
 * Fills in the texts of the emails. Each email has two files in {@code resources/email}: {@code .txt},
 * whose first line is the subject, and {@code .html}. In a file, {@code email} is the record that the
 * caller passed, and {@code format} writes a moment or a link, see {@link Formats}. What all emails share is
 * in {@code parts}.
 */
@Component
class EmailTemplates {

  private static final String SUBJECT = "Subject: ";

  private final SpringTemplateEngine engine = new SpringTemplateEngine();
  private final Formats format;

  EmailTemplates(SiteSettings site) {
    this.format = new Formats(site.publicUrl());
    var files = new ClassLoaderTemplateResolver(EmailTemplates.class.getClassLoader());
    files.setPrefix("email/");
    files.setCharacterEncoding("UTF-8");
    engine.setTemplateResolver(files);
  }

  OutgoingEmail fill(String template, EmailAddress to, Object email) {
    var values = new Context(Locale.ENGLISH, Map.of("email", email, "format", format));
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
