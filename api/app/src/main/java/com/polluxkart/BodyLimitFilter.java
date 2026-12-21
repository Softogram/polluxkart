package com.polluxkart;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Refuses a request that is too large before anything else looks at it. Except for a picture and a delivery
 * area, the largest honest request is a long product description.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 30)
class BodyLimitFilter extends OncePerRequestFilter {

  static final int MAX_BYTES = 128 * 1024;

  /** An admin's browser makes a picture smaller before it sends it, so it stays far below this. */
  static final int MAX_PICTURE_BYTES = 4 * 1024 * 1024;

  static final String PICTURES = "/api/v1/admin/media/pictures";

  /**
   * A delivery area may name 20,000 pincodes, as many as a courier's list of where it delivers, and 1,000
   * districts: about 350 KB as JSON.
   */
  static final int MAX_DELIVERY_AREA_BYTES = 512 * 1024;

  static final String DELIVERY_AREAS = "/api/v1/admin/inventory/delivery-areas";

  private final ProblemResponses problems;

  BodyLimitFilter(ProblemResponses problems) {
    this.problems = problems;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    long announced = request.getContentLengthLong();
    if (announced > largestFor(request.getServletPath())) {
      problems.write(request, response, CommonErrorCode.PAYLOAD_TOO_LARGE, null);
    } else if (announced >= 0) {
      // The web server reads no further than what was announced.
      chain.doFilter(request, response);
    } else {
      withoutLength(request, response, chain);
    }
  }

  private static int largestFor(String path) {
    if (PICTURES.equals(path)) {
      return MAX_PICTURE_BYTES;
    }
    if (DELIVERY_AREAS.equals(path) || path.startsWith(DELIVERY_AREAS + "/")) {
      return MAX_DELIVERY_AREA_BYTES;
    }
    return MAX_BYTES;
  }

  /**
   * A request may leave out how long it is, and then only reading it tells. Nobody knows here yet who
   * sends it, so even a picture or a delivery area may then be no larger than any other request.
   */
  private void withoutLength(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    byte[] body;
    try {
      body = request.getInputStream().readNBytes(MAX_BYTES + 1);
    } catch (IOException e) {
      // The caller broke off, which is no failure of ours.
      problems.write(request, response, CommonErrorCode.MALFORMED_BODY, e);
      return;
    }
    if (body.length > MAX_BYTES) {
      problems.write(request, response, CommonErrorCode.PAYLOAD_TOO_LARGE, null);
    } else {
      chain.doFilter(body.length == 0 ? request : new AlreadyRead(request, body), response);
    }
  }

  /** Gives the body that was read here to whoever asks for it next. */
  private static final class AlreadyRead extends HttpServletRequestWrapper {
    private final ServletInputStream body;

    AlreadyRead(HttpServletRequest request, byte[] body) {
      super(request);
      this.body = new InMemory(new ByteArrayInputStream(body));
    }

    @Override
    public ServletInputStream getInputStream() {
      return body;
    }

    @Override
    public BufferedReader getReader() {
      String charset = getCharacterEncoding();
      return new BufferedReader(
          new InputStreamReader(
              body, charset == null ? StandardCharsets.UTF_8 : Charset.forName(charset)));
    }
  }

  private static final class InMemory extends ServletInputStream {
    private final ByteArrayInputStream bytes;

    InMemory(ByteArrayInputStream bytes) {
      this.bytes = bytes;
    }

    @Override
    public int read() {
      return bytes.read();
    }

    @Override
    public int read(byte[] target, int offset, int length) {
      return bytes.read(target, offset, length);
    }

    @Override
    public boolean isFinished() {
      return bytes.available() == 0;
    }

    @Override
    public boolean isReady() {
      return true;
    }

    @Override
    public void setReadListener(ReadListener listener) {
      throw new UnsupportedOperationException("the API reads requests on the thread that serves them");
    }
  }
}
