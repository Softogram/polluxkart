package com.polluxkart.notification.internal.transport;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.shared.EmailAddress;
import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.MimeMessage;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class SmtpEmailSenderTest {

  private static final OutgoingEmail EMAIL =
      new OutgoingEmail(
          new EmailAddress("priya@example.com"),
          "₹1,299 paid",
          "Thank you.",
          "<p><img src=\"cid:logo\" alt=\"\">Thank you.</p>");

  /** Nothing is sent: the server's address is never asked for before {@code send}. */
  private final SmtpEmailSender sender =
      new SmtpEmailSender("127.0.0.1", 1, new EmailAddress("shop@polluxkart.test"));

  @Test
  void carriesTheLogoInsideTheEmailWhereItsHtmlNamesIt() throws Exception {
    var message = sender.messageOf(EMAIL);
    message.saveChanges();

    var logo =
        partsOf(message).stream().filter(part -> contentTypeOf(part).startsWith("image/")).toList();
    assertThat(logo).hasSize(1);
    var picture = (BodyPart) logo.getFirst();
    assertThat(picture.getContentType()).isEqualTo("image/png; name=" + EmailLogo.FILE_NAME);
    assertThat(picture.getHeader("Content-ID")).containsExactly("<" + EmailLogo.CONTENT_ID + ">");
    assertThat(picture.getDisposition()).isEqualTo(Part.INLINE);
    assertThat(picture.getInputStream().readAllBytes()).isEqualTo(EmailLogo.picture());
    // Beside the HTML that names it, as email apps look for it.
    assertThat(((Multipart) picture.getParent()).getContentType()).startsWith("multipart/related");
  }

  @Test
  void keepsBothTexts() throws Exception {
    var message = sender.messageOf(EMAIL);
    message.saveChanges();

    var texts =
        partsOf(message).stream().filter(part -> contentTypeOf(part).startsWith("text/")).toList();
    assertThat(texts).extracting(SmtpEmailSenderTest::contentTypeOf)
        .containsExactly("text/plain; charset=UTF-8", "text/html;charset=UTF-8");
    assertThat(texts.getFirst().getContent()).isEqualTo("Thank you.");
    assertThat(texts.getLast().getContent()).isEqualTo(EMAIL.html());
    assertThat(message.getSubject()).isEqualTo("₹1,299 paid");
  }

  @Test
  void theLogoIsTheSameForEveryEmailAndCannotBeChanged() {
    var first = EmailLogo.picture();
    first[0] = 0;

    assertThat(EmailLogo.picture()).isNotEqualTo(first);
    assertThat(EmailLogo.picture()).startsWith((byte) 137, (byte) 'P', (byte) 'N', (byte) 'G');
  }

  /** Every part of the email that is no frame of other parts. */
  private static List<Part> partsOf(MimeMessage message) throws Exception {
    var found = new ArrayList<Part>();
    collect(message, found);
    return found;
  }

  private static void collect(Part part, List<Part> found) throws Exception {
    if (part.getContent() instanceof Multipart parts) {
      for (int i = 0; i < parts.getCount(); i++) {
        collect(parts.getBodyPart(i), found);
      }
    } else {
      found.add(part);
    }
  }

  private static String contentTypeOf(Part part) {
    try {
      return part.getContentType();
    } catch (jakarta.mail.MessagingException e) {
      throw new IllegalStateException(e);
    }
  }
}
