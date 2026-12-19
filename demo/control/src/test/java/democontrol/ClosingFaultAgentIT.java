package democontrol;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The storm button against a fault agent that answers in HTTP/1.0 and closes every connection after
 * its answer, as demo-faults does (CTX-D-114 (1), (2)).
 */
class ClosingFaultAgentIT {

  @TempDir Path folder;
  private Fixture fixture;
  private Agent agent;

  @BeforeEach
  void start() throws Exception {
    fixture = new Fixture(folder, Duration.ofSeconds(5), Duration.ofMillis(200));
    agent = new Agent();
  }

  @AfterEach
  void stop() throws IOException {
    agent.close();
    fixture.close();
  }

  @Test
  @DisplayName(
      "AR-X-03 the storm injects SL-F-3 after SL-F-1 on a fault agent that closes its connections")
  void stormOnClosingAgent() {
    Settings base = fixture.settings;
    Settings settings =
        new Settings(
            base.vigilUrl(),
            agent.url(),
            base.zabbixUrl(),
            base.alertmanagerUrl(),
            base.values(),
            folder.resolve("closing").resolve("state.json"),
            base.secrets(),
            true,
            base.product(),
            base.demoDomain());
    Panel panel =
        new Panel(Clock.systemUTC(), settings.product(), settings.vigilUrl(), settings.stateFile());
    panel.labChecked(null, null);
    panel.vigilChecked(null);
    Operations operations =
        new Operations(
            panel,
            new Lab(settings, fixture.secrets),
            fixture.vigilClient,
            settings.values(),
            Clock.systemUTC(),
            Duration.ofSeconds(5),
            Duration.ofMillis(200));

    assertThat(operations.press(Button.STORM.key).refusal()).isNull();
    Fixture.until(() -> agent.requests.size() == 2, Duration.ofSeconds(10));
    Fixture.sleep(Duration.ofMillis(300));

    assertThat(agent.requests)
        .containsExactly("POST /faults/SL-F-1/inject", "POST /faults/SL-F-3/inject");
    assertThat(agent.authorizations)
        .containsExactly("Bearer " + fixture.faultsToken, "Bearer " + fixture.faultsToken);
    assertThat(agent.connections.get()).isEqualTo(2);
    assertThat(panel.view().get("last_result")).isNull();
    assertThat(panel.status()).isEqualTo("Idle");
  }

  /** A fault agent on a plain socket: HTTP/1.0 answers 200, then closes the connection. */
  static final class Agent implements AutoCloseable {

    static final Duration CLOSE_AFTER = Duration.ofMillis(100);
    final List<String> requests = new CopyOnWriteArrayList<>();
    final List<String> authorizations = new CopyOnWriteArrayList<>();
    final AtomicInteger connections = new AtomicInteger();
    private final ServerSocket server;
    private final Thread thread;

    Agent() throws IOException {
      server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
      thread = Thread.ofVirtual().start(this::serve);
    }

    String url() {
      return "http://127.0.0.1:" + server.getLocalPort();
    }

    private void serve() {
      while (!server.isClosed()) {
        try (Socket socket = server.accept()) {
          connections.incrementAndGet();
          answer(socket);
        } catch (IOException e) {
          if (server.isClosed()) {
            return;
          }
        }
      }
    }

    private void answer(Socket socket) throws IOException {
      InputStream in = socket.getInputStream();
      String head = readHead(in);
      String[] lines = head.split("\r\n");
      int length = 0;
      for (String line : lines) {
        if (line.toLowerCase(Locale.ROOT).startsWith("content-length:")) {
          length = Integer.parseInt(line.substring("content-length:".length()).trim());
        } else if (line.toLowerCase(Locale.ROOT).startsWith("authorization:")) {
          authorizations.add(line.substring("authorization:".length()).trim());
        }
      }
      in.readNBytes(length);
      String[] request = lines[0].split(" ");
      requests.add(request[0] + " " + request[1]);
      String fault = request[1].replaceAll("^/faults/([^/]+)/inject$", "$1");
      byte[] body = ("{\"active\":[\"" + fault + "\"]}").getBytes(StandardCharsets.UTF_8);
      OutputStream out = socket.getOutputStream();
      out.write(
          ("HTTP/1.0 200 OK\r\nContent-Type: application/json\r\nContent-Length: "
                  + body.length
                  + "\r\nConnection: close\r\n\r\n")
              .getBytes(StandardCharsets.US_ASCII));
      out.write(body);
      out.flush();
      // The close reaches the client a moment after the answer, as on the demo host, where the
      // storm's next call followed 7 ms after SL-F-1's answer (CTX-D-114 (1)): a client that kept
      // the connection for its next call sends it here and gets no answer.
      try {
        Thread.sleep(CLOSE_AFTER);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    }

    private static String readHead(InputStream in) throws IOException {
      ByteArrayOutputStream head = new ByteArrayOutputStream();
      int matched = 0;
      byte[] end = {'\r', '\n', '\r', '\n'};
      int next;
      while (matched < end.length && (next = in.read()) != -1) {
        head.write(next);
        matched = next == end[matched] ? matched + 1 : (next == '\r' ? 1 : 0);
      }
      return head.toString(StandardCharsets.US_ASCII);
    }

    @Override
    public void close() throws IOException {
      server.close();
      try {
        thread.join(Duration.ofSeconds(2));
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    }
  }
}
