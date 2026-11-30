package vigil.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;
import vigil.incidents.api.IncidentView;
import vigil.testsupport.ApiClient;
import vigil.testsupport.ApiClient.Request;
import vigil.testsupport.ApiClient.Response;
import vigil.workflows.DemoContents;
import vigil.workflows.ReplayFixture;
import vigil.workflows.api.TestReplayState;
import vigil.workflows.api.TestReplaySubject;

/**
 * AR-I-47 to AR-I-49 and the topic {@code test-replay} (P-36 spec Section 6.5; AR-I-49's
 * violations, P-45 spec Section 6.2), demo bundle.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class TestReplayApiIT {

  private static final String HOST = "test-replay-api.test";

  private ReplayFixture f;
  private ApiClient client;
  private UUID first;
  private UUID second;
  private UUID versionReplay;

  @BeforeAll
  void start() {
    f = new ReplayFixture(HOST);
    client = new ApiClient(f.demo.app);
    first = f.stormIncident();
    second = f.stormIncident();
  }

  @AfterAll
  void stop() {
    f.close();
  }

  /** A new session of the user with its CSRF header on {@code request}. */
  private Request as(String username, Request request) {
    Response login = client.login(HOST, username, f.demo.password(username));
    assertThat(login.status()).isEqualTo(200);
    String csrf = login.cookieValue("vigil_csrf");
    return request
        .host(HOST)
        .cookie("vigil_session", login.cookieValue("vigil_session"))
        .cookie("vigil_csrf", csrf)
        .header("X-Vigil-CSRF", csrf);
  }

  private Response send(String username, Request request) {
    return as(username, request).send();
  }

  private Response start(String body) {
    return send("admin", client.post("/api/v1/test-replays").json(body));
  }

  private static String body(UUID incident, String kind, String field, Object number) {
    return "{\"incident_id\":\""
        + incident
        + "\",\"subject_kind\":\""
        + kind
        + "\",\""
        + field
        + "\":"
        + number
        + "}";
  }

  private static void assertError(Response response, int status, String code) {
    assertThat(response.status()).as(response.text()).isEqualTo(status);
    assertThat(response.json().get("error").get("code").stringValue()).isEqualTo(code);
  }

  @Test
  @Order(1)
  @DisplayName("AR-I-47 the candidates newest first")
  void candidates() {
    f.formingIncident();
    Response response = send("admin", client.get("/api/v1/test-replays/candidates"));
    assertThat(response.status()).isEqualTo(200);
    JsonNode incidents = response.json().get("incidents");
    assertThat(incidents.valueStream().map(i -> i.get("incident_id").stringValue()).toList())
        .containsExactly(second.toString(), first.toString());
    IncidentView view = f.incidents.incident(f.tenant, second).orElseThrow();
    assertThat(incidents.get(0).get("number").longValue()).isEqualTo(view.number());
    assertThat(incidents.get(0).get("title").stringValue()).isEqualTo(view.title());
  }

  @Test
  @Order(2)
  @DisplayName("AR-I-48 201 for running and failed results, 400, 404 and 409")
  void startReplay() {
    Response running = start(body(first, "version", "version_number", 1));
    assertThat(running.status()).as(running.text()).isEqualTo(201);
    versionReplay = UUID.fromString(running.json().get("test_replay_id").stringValue());
    assertThat(f.awaitFinished(versionReplay).state()).isEqualTo(TestReplayState.COMPLETED);
    Response failed = start(body(f.incidentWithoutRun(), "version", "version_number", 1));
    assertThat(failed.status()).isEqualTo(201);
    UUID failedId = UUID.fromString(failed.json().get("test_replay_id").stringValue());
    assertThat(f.result(failedId).state()).isEqualTo(TestReplayState.FAILED);
    for (String bad :
        List.of(
            "[]",
            "\"x\"",
            "{}",
            "{\"incident_id\":\"not-a-uuid\",\"subject_kind\":\"version\",\"version_number\":1}",
            "{\"incident_id\":7,\"subject_kind\":\"version\",\"version_number\":1}",
            body(first, "workflow", "version_number", 1),
            body(first, "version", "draft_revision", 1),
            body(first, "version", "version_number", 0),
            body(first, "version", "version_number", 1.5),
            body(first, "version", "version_number", "\"1\""),
            body(first, "draft", "version_number", 1))) {
      assertError(start(bad), 400, "bad_request");
    }
    assertError(start(body(UUID.randomUUID(), "version", "version_number", 1)), 404, "not_found");
    assertError(start(body(first, "version", "version_number", 99)), 404, "not_found");
    assertError(start(body(first, "draft", "draft_revision", 99)), 409, "conflict");
  }

  @Test
  @Order(3)
  @DisplayName("AR-I-49 the result with its dry run and path lines")
  void result() {
    Response response = send("presenter", client.get("/api/v1/test-replays/" + versionReplay));
    assertThat(response.status()).as(response.text()).isEqualTo(200);
    JsonNode result = response.json();
    IncidentView incident = f.incidents.incident(f.tenant, first).orElseThrow();
    assertThat(result.get("test_replay_id").stringValue()).isEqualTo(versionReplay.toString());
    assertThat(result.get("incident_id").stringValue()).isEqualTo(first.toString());
    assertThat(result.get("incident_number").longValue()).isEqualTo(incident.number());
    assertThat(result.get("subject_kind").stringValue()).isEqualTo("version");
    assertThat(result.get("version_number").longValue()).isEqualTo(1);
    assertThat(result.get("draft_revision").isNull()).isTrue();
    assertThat(result.get("state").stringValue()).isEqualTo("completed");
    assertThat(result.get("failure_reason").isNull()).isTrue();
    assertThat(result.get("started_by"))
        .isEqualTo(
            DemoContents.JSON.readTree(
                "{\"kind\":\"user\",\"user_id\":\""
                    + f.admin
                    + "\",\"display_name\":\"Platform Administrator\"}"));
    assertThat(result.get("routing"))
        .isEqualTo(
            DemoContents.JSON.readTree(
                "{\"rule_set_revision\":1,\"severity\":\"P1\",\"owner_team\":{\"team_key\":"
                    + "\"db-ops\",\"name\":\"Database Operations\"},\"informed_teams\":"
                    + "[{\"team_key\":\"vas-service-owners\",\"name\":\"VAS Service Owners\"}]}"));
    JsonNode path = result.get("path");
    assertThat(path.get(0))
        .isEqualTo(
            DemoContents.JSON.readTree(
                "{\"position\":1,\"step_id\":\"s-trigger\",\"label\":\"Incident created or"
                    + " reopened\",\"step_type\":\"trigger\",\"step_type_display_name\":"
                    + "\"Trigger\",\"named_output\":\"next\",\"named_output_display_text\":"
                    + "\"next\",\"simulated_at\":\""
                    + ApiTimes.format(incident.stableAt())
                    + "\",\"offset_s\":0,\"note\":null}"));
    Map<String, JsonNode> lines = new LinkedHashMap<>();
    path.forEach(line -> lines.put(line.get("step_id").stringValue(), line));
    assertThat(lines.get("s-severity").get("named_output_display_text").stringValue())
        .isEqualTo("p1");
    assertThat(lines.get("s-severity").get("step_type_display_name").stringValue())
        .isEqualTo("Condition");
    assertThat(lines.get("s-notify").get("note").stringValue())
        .isEqualTo("Simulated: would notify Database Operations, NOC L1, VAS Service Owners.");
    assertThat(lines.get("s-wait-ack").get("label").stringValue())
        .isEqualTo("Wait for acknowledgement");
    assertThat(lines.get("s-wait-ack").get("offset_s").longValue()).isZero();
    assertThat(lines.get("s-similar").get("offset_s").longValue())
        .isEqualTo(ReplayFixture.ACKNOWLEDGED_AFTER_S);
    assertThat(lines.get("s-recover").get("step_type_display_name").stringValue())
        .isEqualTo("Recovery check");
    assertThat(lines.get("s-recover").get("named_output_display_text").stringValue())
        .isEqualTo("recovered");
    for (int i = 0; i < path.size(); i++) {
      assertThat(path.get(i).get("position").intValue()).isEqualTo(i + 1);
    }
    assertError(
        send("presenter", client.get("/api/v1/test-replays/" + UUID.randomUUID())),
        404,
        "not_found");
    assertError(send("presenter", client.get("/api/v1/test-replays/x")), 404, "not_found");
    // A failed result has no dry run.
    UUID failed = f.replay(f.incidentWithoutRun(), TestReplaySubject.VERSION, 1);
    JsonNode failedResult = send("presenter", client.get("/api/v1/test-replays/" + failed)).json();
    assertThat(failedResult.get("routing").isNull()).isTrue();
    assertThat(failedResult.get("path")).isEmpty();
    assertThat(failedResult.get("failure_reason").stringValue())
        .isEqualTo("This incident cannot be replayed: it has no workflow run.");
  }

  @Test
  @Order(4)
  @DisplayName("AR-I-07 presenter reads a result but cannot list candidates or start a replay")
  void permissions() {
    assertError(send("presenter", client.get("/api/v1/test-replays/candidates")), 403, "forbidden");
    assertError(
        send(
            "presenter",
            client.post("/api/v1/test-replays").json(body(first, "version", "version_number", 1))),
        403,
        "forbidden");
    assertThat(send("presenter", client.get("/api/v1/test-replays/" + versionReplay)).status())
        .isEqualTo(200);
    assertError(
        send("noc-l1", client.get("/api/v1/test-replays/" + versionReplay)), 403, "forbidden");
  }

  /** A notice read from a stream: its topic and id. */
  private record Notice(String topic, String id) {}

  private ApiClient.Stream open(String topics) {
    Response login = client.login(HOST, "presenter", f.demo.password("presenter"));
    ApiClient.Stream stream =
        client
            .get("/api/v1/live?topics=" + topics)
            .host(HOST)
            .cookie("vigil_session", login.cookieValue("vigil_session"))
            .open();
    assertThat(stream.status()).isEqualTo(200);
    assertThat(stream.nextLine(Duration.ofSeconds(5)).orElseThrow().text())
        .isEqualTo("retry: 1000\n");
    return stream;
  }

  /** Every notice of the stream until none arrives within {@code quiet}. */
  private static List<Notice> notices(ApiClient.Stream stream, Duration quiet) {
    List<Notice> notices = new ArrayList<>();
    while (true) {
      Optional<ApiClient.Line> line = stream.nextLine(quiet);
      if (line.isEmpty()) {
        return notices;
      }
      if (line.get().text().startsWith("data: ")) {
        JsonNode data = DemoContents.JSON.readTree(line.get().text().substring(6));
        notices.add(new Notice(data.get("topic").stringValue(), data.get("id").stringValue()));
      }
    }
  }

  /**
   * A replay of version 1 of the incident started in a transaction during which the streams are
   * opened on the topics {@code topics} gives with the replay's and its run's ids; answers the ids.
   */
  private UUID[] replayWithStreams(
      UUID incident,
      BiFunction<UUID, UUID, List<ApiClient.Stream>> streams,
      List<List<ApiClient.Stream>> opened) {
    JdbcClient app = f.demo.app.context().getBean(JdbcClient.class);
    return f.tx.execute(
        status -> {
          UUID id = f.replay(incident, TestReplaySubject.VERSION, 1);
          UUID run =
              app.sql("SELECT test_run_id FROM workflows.test_replay_result WHERE id = :id")
                  .param("id", id)
                  .query(UUID.class)
                  .single();
          opened.add(streams.apply(id, run));
          return new UUID[] {id, run};
        });
  }

  @Test
  @Order(5)
  @DisplayName(
      "AR-I-04 a replay sends notices on test-replay:{id} and none on run, incident or incidents")
  void topic() {
    List<List<ApiClient.Stream>> opened = new ArrayList<>();
    UUID[] ids =
        replayWithStreams(
            first,
            (id, run) ->
                List.of(open("incidents,incident:" + first + ",run:" + run + ",test-replay:" + id)),
            opened);
    try (ApiClient.Stream stream = opened.getFirst().getFirst()) {
      assertThat(f.awaitFinished(ids[0]).state()).isEqualTo(TestReplayState.COMPLETED);
      List<Notice> notices = notices(stream, Duration.ofSeconds(2));
      assertThat(notices).isNotEmpty();
      assertThat(notices).allSatisfy(n -> assertThat(n.topic()).isEqualTo("test-replay:" + ids[0]));
      // The run's events (RunStarted, StepChanged, RunFinished) and TestReplayFinished once.
      assertThat(notices).contains(new Notice("test-replay:" + ids[0], ids[1].toString()));
      assertThat(notices.stream().filter(n -> n.id().equals(ids[0].toString())).count())
          .isEqualTo(1);
    }
  }

  @Test
  @Order(6)
  @DisplayName("DM-R-59 a test run's step changes reach only its test replay's topic")
  void stepChanges() {
    List<List<ApiClient.Stream>> opened = new ArrayList<>();
    UUID[] ids =
        replayWithStreams(
            second,
            (id, run) ->
                List.of(
                    open("run:" + run + ",incident:" + second + ",incidents"),
                    open("test-replay:" + id)),
            opened);
    try (ApiClient.Stream live = opened.getFirst().get(0);
        ApiClient.Stream replay = opened.getFirst().get(1)) {
      assertThat(f.awaitFinished(ids[0]).state()).isEqualTo(TestReplayState.COMPLETED);
      List<Notice> replayNotices = notices(replay, Duration.ofSeconds(2));
      int steps = f.result(ids[0]).path().size();
      // RunStarted, the Trigger, each later step twice (started, completed), RunFinished, and
      // TestReplayFinished.
      assertThat(replayNotices.stream().filter(n -> n.id().equals(ids[1].toString())).count())
          .isEqualTo(1 + 1 + 2L * (steps - 1) + 1);
      assertThat(notices(live, Duration.ofSeconds(1))).isEmpty();
    }
  }

  /** What the incident's workspace, the list and the dashboard answer to presenter. */
  private Map<String, String> liveAnswers(UUID incident) {
    Map<String, String> answers = new LinkedHashMap<>();
    for (String path :
        List.of(
            "/api/v1/incidents",
            "/api/v1/incidents/" + incident,
            "/api/v1/incidents/" + incident + "/run",
            "/api/v1/incidents/" + incident + "/timeline",
            "/api/v1/incidents/" + incident + "/investigation",
            "/api/v1/incidents/" + incident + "/response",
            "/api/v1/incidents/" + incident + "/recovery",
            "/api/v1/incidents/" + incident + "/notified-teams",
            "/api/v1/dashboard")) {
      Response response = send("presenter", client.get(path));
      assertThat(response.status()).as(path).isEqualTo(200);
      answers.put(path, response.text());
    }
    return answers;
  }

  @Test
  @Order(7)
  @DisplayName(
      "DC-U-14 a replay changes nothing the incident's workspace, list, dashboard or audit trail"
          + " answers")
  void testsStayApart() {
    Map<String, String> before = liveAnswers(first);
    long audits = f.demo.auditEvents(f.tenant);
    Response started = start(body(first, "version", "version_number", 1));
    UUID id = UUID.fromString(started.json().get("test_replay_id").stringValue());
    assertThat(f.awaitFinished(id).state()).isEqualTo(TestReplayState.COMPLETED);
    assertThat(liveAnswers(first)).isEqualTo(before);
    assertThat(f.demo.auditEvents(f.tenant)).isEqualTo(audits);
  }

  @Test
  @Order(8)
  @DisplayName("AR-I-49 a draft replay answers its violations; a version replay answers none")
  void violations() {
    ObjectNode invalid = ReplayFixture.draftOfVersion2();
    ((ObjectNode) DemoContents.step(invalid, "s-approve-2").get("parameters")).remove("expiry");
    long revision = f.saveDraft(invalid);
    Response started = start(body(first, "draft", "draft_revision", revision));
    assertThat(started.status()).as(started.text()).isEqualTo(201);
    String id = started.json().get("test_replay_id").stringValue();
    JsonNode result = send("presenter", client.get("/api/v1/test-replays/" + id)).json();
    assertThat(result.get("state").stringValue()).isEqualTo("failed");
    assertThat(result.get("failure_reason").stringValue()).isEqualTo("The draft has 1 problem.");
    assertThat(result.get("violations"))
        .isEqualTo(
            DemoContents.JSON.readTree(
                "[{\"rule\":\"parameter_valid\",\"step_id\":\"s-approve-2\",\"output\":null,"
                    + "\"message\":\"Expiry: a value is needed\"}]"));
    JsonNode version =
        send("presenter", client.get("/api/v1/test-replays/" + versionReplay)).json();
    assertThat(version.get("violations").isArray()).isTrue();
    assertThat(version.get("violations")).isEmpty();
  }
}
