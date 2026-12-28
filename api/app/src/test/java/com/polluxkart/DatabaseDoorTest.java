package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;

/**
 * The door that {@link HealthTest} takes the database away with. A connection that one of its tests found still
 * working after the door was shut made that test fail now and then (full check of #152).
 */
class DatabaseDoorTest {

  private static final int CONNECTIONS = 300;

  /**
   * The pool of the program opens connections whenever it lost some, also while the door is opened again. One
   * that came in while the door was letting everybody go was forgotten, and so stayed open after {@code shut}.
   */
  @Test
  void aShutDoorLeavesNoConnectionThatAnswers() throws Exception {
    try (var server = new ServerSocket(0, CONNECTIONS, InetAddress.getLoopbackAddress());
        var door = new DatabaseDoor("jdbc:postgresql://127.0.0.1:" + server.getLocalPort() + "/shop")) {
      Thread.startVirtualThread(() -> echoEverything(server));
      int entrance = URI.create(door.url().substring("jdbc:".length())).getPort();
      List<Socket> visitors = new CopyOnWriteArrayList<>();
      Thread arriving =
          Thread.startVirtualThread(
              () -> {
                for (int i = 0; i < CONNECTIONS; i++) {
                  try {
                    visitors.add(new Socket(InetAddress.getLoopbackAddress(), entrance));
                  } catch (IOException e) {
                    // Turned away, which is what a closed door may do.
                  }
                }
              });
      while (arriving.isAlive()) {
        door.open();
      }

      door.shut();

      try {
        assertThat(visitors.stream().filter(DatabaseDoorTest::answers).count()).isZero();
      } finally {
        for (Socket visitor : visitors) {
          visitor.close();
        }
      }
    }
  }

  /** Whether a byte sent through the door comes back. */
  private static boolean answers(Socket visitor) {
    try {
      visitor.setSoTimeout(2_000);
      visitor.getOutputStream().write(7);
      return visitor.getInputStream().read() == 7;
    } catch (IOException e) {
      return false;
    }
  }

  private static void echoEverything(ServerSocket server) {
    while (!server.isClosed()) {
      try {
        Socket socket = server.accept();
        Thread.startVirtualThread(
            () -> {
              try (socket;
                  InputStream in = socket.getInputStream()) {
                for (int b = in.read(); b >= 0; b = in.read()) {
                  socket.getOutputStream().write(b);
                }
              } catch (IOException e) {
                // The door let this one go.
              }
            });
      } catch (IOException e) {
        // The test is over.
      }
    }
  }
}
