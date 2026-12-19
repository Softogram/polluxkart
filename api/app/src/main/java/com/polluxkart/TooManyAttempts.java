package com.polluxkart;

import com.polluxkart.shared.Limit;
import com.polluxkart.shared.ServiceException;
import java.time.Duration;
import org.springframework.http.HttpHeaders;

class TooManyAttempts extends ServiceException {

  private static final long serialVersionUID = 1L;

  private final Duration wait;

  TooManyAttempts(Limit limit, Duration wait) {
    super(CommonErrorCode.RATE_LIMITED, "over the limit " + limit.name());
    this.wait = wait;
  }

  HttpHeaders headers() {
    var headers = new HttpHeaders();
    headers.set(HttpHeaders.RETRY_AFTER, seconds(wait));
    return headers;
  }

  /** Rounded up, because whoever comes back a moment too early is refused again. */
  static String seconds(Duration wait) {
    return String.valueOf(wait.plusSeconds(1).minusNanos(1).toSeconds());
  }
}
