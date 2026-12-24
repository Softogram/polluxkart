package com.polluxkart.payment.internal.web;

import com.polluxkart.payment.internal.RazorpayMessages;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Where Razorpay's servers send their messages (#140). Anybody can reach it, with no session and no CSRF token: the
 * signature over the exact bytes is the only proof. The website never calls it.
 */
@RestController
class RazorpayWebhookController {

  private static final byte[] NOTHING = new byte[0];

  private final RazorpayMessages messages;

  RazorpayWebhookController(RazorpayMessages messages) {
    this.messages = messages;
  }

  /**
   * Keeps a signed message once and answers at once; Razorpay is asked about its payment after the answer. The bytes
   * come as they are, because a JSON object read and written again would no longer fit its signature.
   */
  @PostMapping("/api/v1/webhooks/razorpay")
  @ResponseStatus(HttpStatus.OK)
  void receiveRazorpayMessage(
      @RequestBody(required = false) byte @Nullable [] body,
      @RequestHeader(name = "X-Razorpay-Signature", required = false) @Nullable String signature,
      @RequestHeader(name = "X-Razorpay-Event-Id", required = false) @Nullable String eventId) {
    messages.receive(body == null ? NOTHING : body, signature, eventId);
  }
}
