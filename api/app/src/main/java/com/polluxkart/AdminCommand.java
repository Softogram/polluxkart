package com.polluxkart;

import com.polluxkart.identity.api.AdminOutcome;
import com.polluxkart.identity.api.AdminsApi;
import com.polluxkart.notification.api.SuppressionsApi;
import com.polluxkart.shared.EmailAddress;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.function.BiFunction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ApplicationContext;

/**
 * What {@code java -jar app.jar make-admin priya@example.com} runs, next to the shop that is open. It is
 * the same program, but it answers nobody and leaves the jobs to the other one.
 */
enum AdminCommand {
  MAKE_ADMIN(
      (shop, person) -> shop.getBean(AdminsApi.class).makeAdmin(person),
      "Done. They are signed out everywhere, and an admin when they sign in again.",
      "Nothing has changed, because they are an admin already."),
  REMOVE_ADMIN(
      (shop, person) -> shop.getBean(AdminsApi.class).removeAdmin(person),
      "Done. They are signed out everywhere, and a shopper when they sign in again.",
      "Nothing has changed, because they are no admin."),
  FORGET_AUTHENTICATOR(
      (shop, person) -> shop.getBean(AdminsApi.class).forgetAuthenticator(person),
      "Done. They are signed out everywhere. Ask them to sign in and set up an app now, because until"
          + " then their password alone is enough.",
      "Nothing has changed, because they have no app."),
  ALLOW_EMAIL(
      (shop, person) ->
          shop.getBean(SuppressionsApi.class).lift(person)
              ? AdminOutcome.DONE
              : AdminOutcome.NOTHING_TO_DO,
      "Done. The shop sends emails to this address again. What it did not send in the meantime stays"
          + " unsent.",
      "Nothing has changed, because this address is not on the list.");

  private static final Logger LOG = LoggerFactory.getLogger(AdminCommand.class);

  private final BiFunction<ApplicationContext, EmailAddress, AdminOutcome> work;
  private final String done;
  private final String nothingToDo;

  AdminCommand(
      BiFunction<ApplicationContext, EmailAddress, AdminOutcome> work,
      String done,
      String nothingToDo) {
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
          switch (work.apply(shop, address)) {
            case DONE -> done;
            case NOTHING_TO_DO -> nothingToDo;
            case NO_ACCOUNT ->
                throw new IllegalArgumentException(
                    this == MAKE_ADMIN
                        ? "No account has this address. They have to create one on the page /register"
                            + " first, and open the link in our email."
                        : "No account has this address.");
          });
    }
  }
}
