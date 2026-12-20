package boundaryfixtures.bad.alpha.internal;

import org.springframework.scheduling.annotation.Async;

class ForgetsOnARestart {
  @Async
  void sendEmail() {}
}
