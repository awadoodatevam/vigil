package democontrol;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/** The client names of DC-S12-08 through the panel's HTTP interface and its Reset. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ClientNamesIT {

  static final Path FOLDER;
  static final String PASSWORD = Fixture.random();
  private static final String JSON = "application/json";

  static {
    try {
      FOLDER = Files.createTempDirectory("client-names-it");
      Files.createDirectories(FOLDER.resolve("secrets"));
      Files.writeString(FOLDER.resolve("secrets").resolve("control-password"), PASSWORD);
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    registry.add("demo-control.secrets", () -> FOLDER.resolve("secrets").toString());
    registry.add("demo-control.state-file", () -> FOLDER.resolve("state.json").toString());
  }

  @LocalServerPort int port;
  @TempDir Path folder;
  private Fixture fixture;

  @AfterEach
  void stop() {
    if (fixture != null) {
      fixture.close();
    }
  }

  private String signIn() throws Exception {
    HttpResponse<String> ok =
        LoginIT.send(
            port, "POST", "/api/session", JSON, LoginIT.credentials("operator", PASSWORD), null);
    assertThat(ok.statusCode()).isEqualTo(204);
    return ok.headers().firstValue("Set-Cookie").orElseThrow().split(";")[0];
  }

  private JsonNode client(String cookie) throws Exception {
    HttpResponse<String> state = LoginIT.send(port, "GET", "/api/state", null, null, cookie);
    assertThat(state.statusCode()).isEqualTo(200);
    return Http.JSON.readTree(state.body()).path("client");
  }

  private static String body(String client, String noc, String engineer, String lead) {
    Map<String, String> body = new LinkedHashMap<>();
    body.put("client", client);
    body.put("noc-l1", noc);
    body.put("dbops-engineer", engineer);
    body.put("dbops-lead", lead);
    return Http.JSON.writeValueAsString(body);
  }

  private static Map<String, String> names(JsonNode node) {
    Map<String, String> names = new LinkedHashMap<>();
    node.properties().forEach(e -> names.put(e.getKey(), e.getValue().asString()));
    return names;
  }

  private static final Map<String, String> DEFAULTS =
      Map.of(
          "client", "Jazz",
          "noc-l1", "Hira Baig",
          "dbops-engineer", "Usman Tariq",
          "dbops-lead", "Farah Naqvi");

  @Test
  @DisplayName("DC-S12-08 each refused value gives its problem text and nothing is saved")
  void refused() throws Exception {
    String cookie = signIn();
    JsonNode client = client(cookie);
    assertThat(client.propertyNames()).containsExactly("defaults", "saved", "applied");
    for (String part : List.of("defaults", "saved", "applied")) {
      assertThat(client.path(part).propertyNames())
          .containsExactly("client", "noc-l1", "dbops-engineer", "dbops-lead");
    }
    assertThat(names(client.path("defaults"))).isEqualTo(DEFAULTS);

    HttpResponse<String> saved =
        LoginIT.send(
            port,
            "PUT",
            "/api/client",
            JSON,
            body("  Asiacell ", "Ali Hassan", "Sara Karim Ahmed", "x".repeat(40)),
            cookie);
    assertThat(saved.statusCode()).isEqualTo(204);
    Map<String, String> before = names(client(cookie).path("saved"));
    assertThat(before)
        .containsExactly(
            Map.entry("client", "Asiacell"),
            Map.entry("noc-l1", "Ali Hassan"),
            Map.entry("dbops-engineer", "Sara Karim Ahmed"),
            Map.entry("dbops-lead", "x".repeat(40)));
    // saving is not a button: it changes neither the applied names nor the status.
    assertThat(names(client(cookie).path("applied"))).isEqualTo(DEFAULTS);

    String problem = ": 1 to 40 characters, without \" \\ $ { }";
    Map<String, String> labels =
        Map.of(
            "client", "Client",
            "noc-l1", "NOC L1 engineer",
            "dbops-engineer", "DB Ops engineer",
            "dbops-lead", "DB Ops lead");
    for (String bad :
        List.of(
            "",
            "   ",
            "x".repeat(41),
            "Jazz \"lab\"",
            "a\\b",
            "$HOME",
            "${client}",
            "a{b",
            "a}b",
            "tab\there",
            "line\nbreak",
            "bell\u0007")) {
      for (String key : labels.keySet()) {
        Map<String, String> values = new LinkedHashMap<>(DEFAULTS);
        values.put(key, bad);
        HttpResponse<String> refused =
            LoginIT.send(
                port,
                "PUT",
                "/api/client",
                JSON,
                body(
                    values.get("client"),
                    values.get("noc-l1"),
                    values.get("dbops-engineer"),
                    values.get("dbops-lead")),
                cookie);
        assertThat(refused.statusCode()).as("%s %s", key, bad).isEqualTo(400);
        assertThat(Http.JSON.readTree(refused.body()))
            .as("%s %s", key, bad)
            .isEqualTo(
                Http.JSON.readTree(
                    Http.JSON.writeValueAsString(
                        Map.of("problems", Map.of(key, labels.get(key) + problem)))));
      }
    }
    // every field refused at once, a missing key, a value that is no string, a body that is no
    // object.
    HttpResponse<String> all =
        LoginIT.send(port, "PUT", "/api/client", JSON, body("", "", "", ""), cookie);
    assertThat(Http.JSON.readTree(all.body()).path("problems").propertyNames())
        .containsExactly("client", "noc-l1", "dbops-engineer", "dbops-lead");
    for (String other :
        List.of(
            "{\"client\":\"Asia\",\"noc-l1\":\"A\",\"dbops-engineer\":\"B\"}",
            "{\"client\":1,\"noc-l1\":\"A\",\"dbops-engineer\":\"B\",\"dbops-lead\":\"C\"}",
            "[]",
            "not json")) {
      HttpResponse<String> refused = LoginIT.send(port, "PUT", "/api/client", JSON, other, cookie);
      assertThat(refused.statusCode()).as(other).isEqualTo(400);
      assertThat(Http.JSON.readTree(refused.body()).path("problems").isObject()).isTrue();
    }
    assertThat(names(client(cookie).path("saved"))).isEqualTo(before);
    assertThat(Http.JSON.readTree(Files.readString(FOLDER.resolve("state.json"))).path("client"))
        .isEqualTo(client(cookie).path("saved"));

    assertThat(
            LoginIT.send(
                    port,
                    "PUT",
                    "/api/client",
                    JSON,
                    body("Jazz", "Hira Baig", "Usman Tariq", "Farah Naqvi"),
                    cookie)
                .statusCode())
        .isEqualTo(204);
    assertThat(names(client(cookie).path("saved"))).isEqualTo(DEFAULTS);
  }

  @Test
  @DisplayName("DC-S12-08 PUT /api/client needs a session")
  void needsSession() throws Exception {
    String names = body("Asiacell", "Ali Hassan", "Sara Karim", "Noor Jabbar");
    HttpResponse<String> none = LoginIT.send(port, "PUT", "/api/client", JSON, names, null);
    assertThat(none.statusCode()).isEqualTo(401);
    assertThat(none.body()).isEqualTo("{}");
    HttpResponse<String> wrong =
        LoginIT.send(port, "PUT", "/api/client", JSON, names, "control_session=" + "A".repeat(43));
    assertThat(wrong.statusCode()).isEqualTo(401);
    String cookie = signIn();
    assertThat(names(client(cookie).path("saved"))).isEqualTo(DEFAULTS);
    assertThat(LoginIT.send(port, "PUT", "/api/client", "text/plain", names, cookie).statusCode())
        .isEqualTo(415);
    assertThat(names(client(cookie).path("saved"))).isEqualTo(DEFAULTS);
  }

  private LastResult reset(Operations operations) {
    assertThat(operations.press(Button.RESET.key).refusal()).isNull();
    return fixture.awaitResult("Reset", Duration.ofSeconds(20));
  }

  /** The last seed bundle uploaded to Vigil, as text (its entries are STORED). */
  private String uploaded() {
    List<LoggedRequest> uploads =
        Fixture.journal(fixture.vigil).stream()
            .map(e -> (LoggedRequest) e.getRequest())
            .filter(r -> r.getUrl().endsWith("/seed-imports"))
            .toList();
    return uploads.getLast().getBodyAsString();
  }

  @Test
  @DisplayName(
      "DC-S12-08 the saved and applied names survive a restart, and applied changes only when a"
          + " Reset completes")
  void restartAndReset() throws Exception {
    fixture =
        new Fixture(folder, Duration.ofSeconds(20), Duration.ofMillis(200))
            .connected()
            .faultsAnswer()
            .labReads(0);
    Path file = folder.resolve("state").resolve("state.json");
    ClientNames defaults = ClientNames.defaults();
    // a state file without the names (as on p40-2) gives the defaults for both.
    assertThat(fixture.panel.view().get("client"))
        .isEqualTo(
            Map.of("defaults", defaults.map(), "saved", defaults.map(), "applied", defaults.map()));

    fixture.panel.saveNames(ClientNamesTest.OTHER);
    fixture.vigilAnswers(
        Fixture.seedImport(
            "failed",
            "[{\"module\":\"identity\",\"outcome\":\"failed\",\"counts\":{},"
                + "\"error\":\"refused\"}]"));
    assertThat(reset(fixture.operations).completed()).isFalse();
    assertThat(uploaded()).contains("customer_name: \"Asiacell\"");
    Map<String, Object> client = clientOf(fixture.panel);
    assertThat(client.get("saved")).isEqualTo(ClientNamesTest.OTHER.map());
    assertThat(client.get("applied")).isEqualTo(defaults.map());

    fixture.vigil.resetAll();
    fixture.vigilAnswers(Fixture.succeeded());
    fixture.lab.resetAll();
    fixture.faultsAnswer().labReads(0);
    // a save while the Reset runs: the Reset keeps the names it started with.
    assertThat(fixture.operations.press(Button.RESET.key).refusal()).isNull();
    fixture.panel.saveNames(defaults);
    LastResult done = fixture.awaitResult("Reset", Duration.ofSeconds(20));
    assertThat(done.completed()).isTrue();
    assertThat(uploaded())
        .contains("customer_name: \"Asiacell\"")
        .contains("\"Sara Karim Ahmed (DB Ops)\"")
        .contains("Approvals — Noor\"")
        .doesNotContain("Jazz");
    client = clientOf(fixture.panel);
    assertThat(client.get("saved")).isEqualTo(defaults.map());
    assertThat(client.get("applied")).isEqualTo(ClientNamesTest.OTHER.map());

    JsonNode stored = Http.JSON.readTree(Files.readString(file));
    assertThat(stored.path("client").path("client").asString()).isEqualTo("Jazz");
    assertThat(stored.path("client_applied").path("client").asString()).isEqualTo("Asiacell");
    Panel restarted =
        new Panel(Clock.systemUTC(), "Techfinity", "http://demo.vigil.test:8080", file);
    assertThat(restarted.view().get("client")).isEqualTo(fixture.panel.view().get("client"));
    assertThat(restarted.savedNames()).isEqualTo(defaults);

    // a Reset with the defaults applies them again.
    fixture.vigil.resetAll();
    fixture.vigilAnswers(Fixture.succeeded());
    assertThat(reset(fixture.operations).completed()).isTrue();
    assertThat(uploaded()).contains("customer_name: \"Jazz\"").doesNotContain("Asiacell");
    assertThat(clientOf(fixture.panel).get("applied")).isEqualTo(defaults.map());
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> clientOf(Panel panel) {
    return (Map<String, Object>) panel.view().get("client");
  }
}
