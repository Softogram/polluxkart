package com.polluxkart;

import com.polluxkart.identity.api.AdminsApi;
import com.polluxkart.shared.EmailAddress;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

/**
 * What {@code java -jar app.jar make-admin priya@example.com} runs, next to the shop that is open. It is
 * the same program, but it answers nobody and leaves the jobs to the other one.
 */
final class MakeAdminCommand {

  private static final Logger LOG = LoggerFactory.getLogger(MakeAdminCommand.class);

  private MakeAdminCommand() {}

  static void run(String email, String[] args) {
    var address = new EmailAddress(email);
    var program =
        new SpringApplicationBuilder(PolluxKartApplication.class)
            .web(WebApplicationType.NONE)
            // So that whoever runs it finds the one line that matters.
            .properties(
                "logging.level.root=warn",
                "logging.level." + MakeAdminCommand.class.getName() + "=info");
    // Closing it waits until the audit log has the entry.
    try (var shop = program.run(args)) {
      LOG.info(
          switch (shop.getBean(AdminsApi.class).makeAdmin(address)) {
            case DONE -> "Done. They are signed out everywhere, and an admin when they sign in again.";
            case WAS_ADMIN_ALREADY -> "Nothing has changed, because they are an admin already.";
            case NO_ACCOUNT ->
                throw new IllegalArgumentException(
                    "No account has this address. They have to create one on the page /register first,"
                        + " and open the link in our email.");
          });
    }
  }
}
