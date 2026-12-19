package com.polluxkart.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import org.junit.jupiter.api.Test;

class ServiceExceptionTest {

  private enum SampleError implements ErrorCode {
    SOLD_OUT;

    @Override
    public String code() {
      return "sold_out";
    }

    @Override
    public ErrorCategory category() {
      return ErrorCategory.FAILED_PRECONDITION;
    }

    @Override
    public String title() {
      return "Sold out";
    }
  }

  @Test
  void carriesItsCodeAndCause() {
    var cause = new IllegalStateException("row locked");
    var failure = new ServiceException(SampleError.SOLD_OUT, "sku 42 has none left", cause);

    assertThat(failure.errorCode()).isEqualTo(SampleError.SOLD_OUT);
    assertThat(failure).hasMessage("sku 42 has none left").hasCause(cause);
  }

  @Test
  void alwaysHasACode() {
    assertThatNullPointerException().isThrownBy(() -> new ServiceException(null, "no code"));
  }
}
