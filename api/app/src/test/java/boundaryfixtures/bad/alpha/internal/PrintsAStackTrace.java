package boundaryfixtures.bad.alpha.internal;

class PrintsAStackTrace {
  void run() {
    new IllegalStateException().printStackTrace();
  }
}
