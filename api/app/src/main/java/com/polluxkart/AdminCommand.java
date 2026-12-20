package com.polluxkart;

import com.polluxkart.identity.api.AdminOutcome;
import com.polluxkart.identity.api.AdminsApi;
import com.polluxkart.shared.EmailAddress;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.function.BiFunction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

/**
 * What {@code java -jar app.jar make-admin priya@example.com} runs, next to the shop that is open. It is
 * the same program, but it answers nobody and leaves the jobs to the other one.
 */
enum AdminCommand {
  MAKE_ADMIN(
      AdminsApi::makeAdmin,
      "Done. They are signed out everywhere, and an admin when they sign in again.",
      "Nothing has changed, because they are an admin already."),
  FORGET_AUTHENTICATOR(
      AdminsApi::forgetAuthenticator,
      "Done. They are signed out everywhere. Ask them to sign in and set up an app now, because until"
          + " then their password alone is enough.",
      "Nothing has changed, because they have no app.");

  private static final Logger LOG = LoggerFactory.getLogger(AdminCommand.class);

  private final BiFunction<AdminsApi, EmailAddress, AdminOutcome> work;
  private final String done;
  private final String nothingToDo;

  AdminCommand(
      BiFunction<AdminsApi, EmailAddress, AdminOutcome> work, String done, String nothingToDo) {
    this.work = work;
    this.done = done;
    this.nothingToDo = nothingToDo;
  }

  static Optional<AdminCommand> named(String typed) {
    return Arrays.stream(values()).filter(command -> command.typed().equals(typed)).findFirst();
  }

  private String typed() {
    return name().toLowerCase(Locale.ROOT).replace('_', '-');
  }

  void run(String email, String[] args) {
    var address = new EmailAddress(email);
    var program =
        new SpringApplicationBuilder(PolluxKartApplication.class)
            .web(WebApplicationType.NONE)
            // So that whoever runs it finds the one line that matters.
            .properties(
                "logging.level.root=warn",
                "logging.level." + AdminCommand.class.getName() + "=info");
    // Closing it waits until the audit log has the entry.
    try (var shop = program.run(args)) {
      LOG.info(
          switch (work.apply(shop.getBean(AdminsApi.class), address)) {
            case DONE -> done;
            case NOTHING_TO_DO -> nothingToDo;
            case NO_ACCOUNT ->
                throw new IllegalArgumentException(
                    "No account has this address. They have to create one on the page /register first,"
                        + " and open the link in our email.");
          });
    }
  }
}
