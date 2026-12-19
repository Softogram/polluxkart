package boundaryfixtures.bad.alpha.internal;

import org.springframework.scheduling.annotation.Scheduled;

class RunsByItself {
  @Scheduled(fixedDelay = 1000)
  void everySecond() {}
}
