package com.polluxkart;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.polluxkart.shared.Limit;
import com.polluxkart.shared.RateLimiter;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.TimeMeter;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * Counts in this program's own memory. Right only while the API runs once: with a second copy, each would
 * count for itself and allow twice as much.
 */
@Component
class InMemoryRateLimiter implements RateLimiter {

  /** For each limit by itself, so a flood against one cannot push out what another has counted. */
  static final int MOST_KEPT = 50_000;

  private final Map<Limit, Cache<String, Bucket>> counted = new ConcurrentHashMap<>();
  private final TimeMeter time;

  InMemoryRateLimiter(Clock clock) {
    this.time = new ClockTime(clock);
  }

  @Override
  public void count(Limit limit, String who) {
    Duration wait = waitFor(limit, who);
    if (wait.isPositive()) {
      throw new TooManyAttempts(limit, wait);
    }
  }

  @Override
  public boolean allows(Limit limit, String who) {
    return waitFor(limit, who).isZero();
  }

  @Override
  public void countConnection(Limit limit) {
    Object connection =
        RequestContextHolder.currentRequestAttributes()
            .getAttribute(RateLimitFilter.CONNECTION, RequestAttributes.SCOPE_REQUEST);
    // The filter names none for our own servers, which are never limited.
    if (connection != null) {
      count(limit, (String) connection);
    }
  }

  /** Counts one attempt. Zero means go ahead, and anything else is how long to wait for the next. */
  Duration waitFor(Limit limit, String who) {
    var attempt = keptFor(limit).get(who, w -> full(limit)).tryConsumeAndReturnRemaining(1);
    return Duration.ofNanos(attempt.getNanosToWaitForRefill());
  }

  long kept(Limit limit) {
    var kept = keptFor(limit);
    kept.cleanUp();
    return kept.estimatedSize();
  }

  private Cache<String, Bucket> keptFor(Limit limit) {
    return counted.computeIfAbsent(
        limit,
        l ->
            Caffeine.newBuilder()
                .maximumSize(MOST_KEPT)
                // After one whole period everything is allowed again, so there is nothing to remember.
                .expireAfterAccess(l.per())
                .ticker(time::currentTimeNanos)
                .build());
  }

  /** Attempts come back one by one, so nobody can use up two periods' worth around a full hour. */
  private Bucket full(Limit limit) {
    return Bucket.builder()
        .withCustomTimePrecision(time)
        .addLimit(l -> l.capacity(limit.times()).refillGreedy(limit.times(), limit.per()))
        .build();
  }

  private record ClockTime(Clock clock) implements TimeMeter {

    @Override
    public long currentTimeNanos() {
      return TimeUnit.MILLISECONDS.toNanos(clock.millis());
    }

    @Override
    public boolean isWallClockBased() {
      return true;
    }
  }
}
