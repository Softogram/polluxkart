package com.polluxkart;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Stands between the program and the test database, so that a test can take the database away and bring
 * it back while the other tests keep using it.
 */
final class DatabaseDoor implements AutoCloseable {

  private enum State {
    OPEN,
    /** Like a database that was stopped: connections break, and new ones are turned away. */
    SHUT,
    /** Like a server that vanished from the network: connections stay, and nothing answers. */
    SILENT
  }

  private final URI database;
  private final ServerSocket entrance;
  private final Set<Socket> sockets = ConcurrentHashMap.newKeySet();
  private volatile State state = State.OPEN;

  DatabaseDoor(String database) throws IOException {
    this.database = URI.create(database.substring("jdbc:".length()));
    this.entrance = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
    Thread.startVirtualThread(this::letIn);
  }

  String url() {
    return "jdbc:postgresql://127.0.0.1:%d%s".formatted(entrance.getLocalPort(), database.getPath());
  }

  void open() {
    disconnectEveryone();
    state = State.OPEN;
  }

  void shut() {
    state = State.SHUT;
    disconnectEveryone();
  }

  void goSilent() {
    state = State.SILENT;
  }

  @Override
  public void close() throws IOException {
    entrance.close();
    disconnectEveryone();
  }

  private void letIn() {
    while (!entrance.isClosed()) {
      try {
        Socket program = entrance.accept();
        sockets.add(program);
        if (state == State.SHUT) {
          program.close();
        } else {
          Socket server = new Socket(database.getHost(), database.getPort());
          sockets.add(server);
          Thread.startVirtualThread(() -> pass(program, server));
          Thread.startVirtualThread(() -> pass(server, program));
        }
      } catch (IOException e) {
        // The door was closed, or one visitor left early. Neither concerns the others.
      }
    }
  }

  private void pass(Socket from, Socket to) {
    try (from;
        to) {
      var bytes = new byte[8192];
      for (int n = from.getInputStream().read(bytes); n >= 0; n = from.getInputStream().read(bytes)) {
        if (state != State.SILENT) {
          to.getOutputStream().write(bytes, 0, n);
        }
      }
    } catch (IOException e) {
      // One side hung up, so the other is let go too.
    }
  }

  /**
   * Each one leaves the list as it is closed. Clearing the list afterwards forgot those that came in meanwhile,
   * and they stayed open through the next {@link #shut} (DatabaseDoorTest).
   */
  private void disconnectEveryone() {
    for (Socket socket : sockets) {
      sockets.remove(socket);
      try {
        socket.close();
      } catch (IOException e) {
        // It was gone already.
      }
    }
  }
}
