package vigil.engine;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import vigil.engine.api.EndReason;
import vigil.engine.api.RunFinished;
import vigil.engine.api.RunMode;
import vigil.engine.api.RunStarted;
import vigil.engine.api.RunState;
import vigil.engine.api.RunView;
import vigil.engine.api.StepChanged;
import vigil.engine.api.StepExecutionState;
import vigil.engine.api.StepExecutionView;
import vigil.incidents.api.IncidentService;
import vigil.incidents.api.Severity;
import vigil.intake.IntakeFixture;
import vigil.routing.api.RoutingResult;
import vigil.shared.Ids;
import vigil.shared.StepCall.StepType;
import vigil.testsupport.MutableClock;
import vigil.testsupport.TestSecrets;
import vigil.testsupport.VigilDatabase;
import vigil.testsupport.VigilTestApp;

/** Test-mode runs of P-36 spec Section 6.3 on the run executors, with {@link TestHandlers}. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TestRunIT {

  private static final MutableClock CLOCK = new MutableClock(Instant.parse("2026-11-30T10:00:00Z"));
  private static final String HOST = "a.test-run.test";
  private static final String ALERTNAME = "NodeFilesystemFull";
  private static final RoutingResult ROUTING =
      new RoutingResult(Severity.P1, "db-ops", List.of("vas-service-owners", "customer-care"));

  /** The test clock and the recorder of the engine's events. */
  static class TestBeans {

    @Bean
    @Primary
    Clock testClock() {
      return CLOCK;
    }

    @Bean
    EventRecorder testRunEventRecorder() {
      return new EventRecorder();
    }
  }

  /** Records the events of AR-E-10 when they are published. */
  static class EventRecorder {

    final List<Object> events = new CopyOnWriteArrayList<>();

    @EventListener
    void on(RunStarted event) {
      events.add(event);
    }

    @EventListener
    void on(StepChanged event) {
      events.add(event);
    }

    @EventListener
    void on(RunFinished event) {
      events.add(event);
    }
  }

  private WireMockServer wiremock;
  private JdbcClient postgres;
  private VigilTestApp app;
  private EngineFixture a;
  private TestHandlers handlers;
  private EventRecorder recorder;
  private int component;

  @BeforeAll
  void start() {
    wiremock = new WireMockServer(options().bindAddress("127.0.0.1").dynamicPort());
    wiremock.start();
    IntakeFixture.stub(wiremock);
    VigilDatabase database = VigilDatabase.fresh();
    postgres = database.postgres();
    TestSecrets secrets = IntakeFixture.secrets(database, "");
    app =
        VigilTestApp.start(
            database, secrets.folder(), List.of(), TestBeans.class, TestHandlers.Beans.class);
    app.awaitStarted();
    a =
        EngineFixture.create(
            app, secrets, "Tenant A", HOST, "http://127.0.0.1:" + wiremock.port(), "");
    handlers = app.context().getBean(TestHandlers.class);
    recorder = app.context().getBean(EventRecorder.class);
  }

  @AfterAll
  void stop() {
    app.close();
    wiremock.stop();
  }

  /** A new open incident on a component used once in this class. */
  private UUID openIncident() {
    component++;
    return a.openIncident(CLOCK, "nowhere-" + component, "i-1", ALERTNAME);
  }

  /** A finished live run of the incident's episode on the content. */
  private UUID liveRun(UUID incident, long episode, String content) {
    UUID run =
        a.engine
            .startLiveRun(
                a.tenant,
                EngineFixture.WORKFLOWS,
                incident,
                episode,
                Ids.newId(),
                content,
                episode > 1)
            .orElseThrow();
    a.awaitRunState(run, RunState.FINISHED);
    return run;
  }

  /** A test run of the incident on the content, as a version replay. */
  private UUID testRun(UUID incident, UUID testReplay, String content) {
    return a.engine.startTestRun(
        a.tenant,
        EngineFixture.WORKFLOWS,
        incident,
        testReplay,
        Ids.newId(),
        null,
        null,
        content,
        ROUTING);
  }

  private RunView awaitEnded(UUID run, Duration wait) {
    await(
        () -> {
          RunState state = a.run(run).state();
          return state == RunState.FINISHED || state == RunState.FAILED;
        },
        wait);
    return a.run(run);
  }

  private static void await(BooleanSupplier condition, Duration wait) {
    long deadline = System.nanoTime() + wait.toNanos();
    while (!condition.getAsBoolean()) {
      assertThat(System.nanoTime()).as("condition met within %s", wait).isLessThan(deadline);
      IntakeFixture.sleep(Duration.ofMillis(50));
    }
  }

  private Instant stableAt(UUID incident) {
    return app.context()
        .getBean(IncidentService.class)
        .incident(a.tenant, incident)
        .orElseThrow()
        .stableAt();
  }

  private long auditEvents() {
    return postgres
        .sql("SELECT count(*) FROM audit.audit_event WHERE tenant_id = :t")
        .param("t", a.tenant.value())
        .query(Long.class)
        .single();
  }

  /** The diagnostic answers of the live run: done after 5 s, then failed after 7 s, ... */
  private void timedDiagnostics(String... outputs) {
    List<String> remaining = new CopyOnWriteArrayList<>(List.of(outputs));
    handlers.answer(
        StepType.DIAGNOSTIC,
        call -> {
          String output = remaining.removeFirst();
          CLOCK.advance(Duration.ofSeconds(output.equals("done") ? 5 : 7));
          return TestHandlers.completed(output);
        });
  }

  @Test
  @DisplayName("DM-R-48 stored results come from the first live run, each used once and in order")
  void storedResults() {
    handlers.reset();
    UUID incident = openIncident();
    String live = TestContents.linear("diagnostic", "diagnostic", "ai_task");
    timedDiagnostics("done", "failed");
    UUID first = liveRun(incident, 1, live);
    List<StepExecutionView> firstSteps = a.executions(first);
    // A later live run (episode 2) with other outputs is not used.
    timedDiagnostics("failed", "failed");
    liveRun(incident, 2, live);
    handlers.reset();
    UUID run =
        testRun(
            incident,
            Ids.newId(),
            TestContents.linear("diagnostic", "diagnostic", "diagnostic", "ai_task"));
    assertThat(awaitEnded(run, Duration.ofSeconds(10)).state()).isEqualTo(RunState.FINISHED);
    List<StepExecutionView> steps = a.executions(run);
    assertThat(steps.stream().map(StepExecutionView::namedOutput))
        .containsExactly("next", "done", "failed", "failed", "done");
    assertThat(steps.get(1).stepState())
        .isEqualTo("{\"stored_step_execution_id\": \"" + firstSteps.get(1).id() + "\"}");
    assertThat(steps.get(2).stepState())
        .isEqualTo("{\"stored_step_execution_id\": \"" + firstSteps.get(2).id() + "\"}");
    assertThat(steps.get(3).stepState()).isNull();
    assertThat(steps.get(3).testNote()).isEqualTo("No stored result.");
    assertThat(steps.get(4).stepState())
        .isEqualTo("{\"stored_step_execution_id\": \"" + firstSteps.get(3).id() + "\"}");
    // The clock moved by the stored durations: 5 s, then 7 s.
    Instant stable = stableAt(incident);
    assertThat(steps.get(2).simulatedAt()).isEqualTo(stable.plusSeconds(5));
    assertThat(steps.get(3).simulatedAt()).isEqualTo(stable.plusSeconds(12));
    assertThat(a.run(run).simulatedNow()).isEqualTo(stable.plusSeconds(12));
  }

  @Test
  @DisplayName("PM-M12-09 a test-mode run asks no step handler and writes no audit event")
  void noHandler() {
    handlers.reset();
    UUID incident = openIncident();
    liveRun(incident, 1, TestContents.version1());
    a.awaitPublications();
    int calls = handlers.calls().size();
    int cancels = handlers.cancels().size();
    long audits = auditEvents();
    UUID run = testRun(incident, Ids.newId(), TestContents.version1());
    assertThat(awaitEnded(run, Duration.ofSeconds(10)).state()).isEqualTo(RunState.FINISHED);
    a.awaitPublications();
    // Without a similarity search result there is no simulated proposal (DM-R-29).
    assertThat(a.steps(run)).contains("s-diagnose", "s-similar", "s-approve", "s-escalate");
    assertThat(handlers.calls()).hasSize(calls);
    assertThat(handlers.calls(run)).isEmpty();
    assertThat(handlers.cancels()).hasSize(cancels);
    assertThat(auditEvents()).isEqualTo(audits);
    assertThat(
            postgres
                .sql("SELECT count(*) FROM engine.durable_timer WHERE run_id = :r")
                .param("r", run)
                .query(Long.class)
                .single())
        .isZero();
  }

  @Test
  @DisplayName(
      "DM-E-50 a test-mode run keeps its mode, test replay, routing result and simulated clock")
  void runFields() {
    handlers.reset();
    UUID incident = openIncident();
    liveRun(incident, 1, TestContents.linear("ticket"));
    UUID replay = Ids.newId();
    UUID draft = Ids.newId();
    String content = TestContents.linear("wait", "notification");
    UUID run =
        a.engine.startTestRun(
            a.tenant, EngineFixture.WORKFLOWS, incident, replay, null, draft, 3L, content, ROUTING);
    RunView view = awaitEnded(run, Duration.ofSeconds(10));
    assertThat(view.state()).isEqualTo(RunState.FINISHED);
    assertThat(view.mode()).isEqualTo(RunMode.TEST);
    assertThat(view.testReplayId()).isEqualTo(replay);
    assertThat(view.incidentId()).isEqualTo(incident);
    assertThat(view.episode()).isNull();
    assertThat(view.workflowVersionId()).isNull();
    assertThat(view.draftId()).isEqualTo(draft);
    assertThat(view.draftRevision()).isEqualTo(3L);
    assertThat(TestContents.JSON.readTree(view.contentJson()))
        .isEqualTo(TestContents.JSON.readTree(content));
    // The Wait step of 60 s moved the clock from the incident's stable_at.
    assertThat(view.simulatedNow()).isEqualTo(stableAt(incident).plusSeconds(60));
    Map<String, Object> row =
        postgres
            .sql("SELECT routing_result::text AS r FROM engine.workflow_run WHERE id = :id")
            .param("id", run)
            .query()
            .singleRow();
    assertThat(TestContents.JSON.readTree((String) row.get("r")))
        .isEqualTo(
            TestContents.JSON.readTree(
                "{\"severity\": \"P1\", \"owner_team_key\": \"db-ops\","
                    + " \"informed_team_keys\": [\"customer-care\", \"vas-service-owners\"]}"));
    // A live run has none.
    assertThat(
            postgres
                .sql(
                    "SELECT count(*) FROM engine.workflow_run WHERE tenant_id = :t"
                        + " AND mode = 'live' AND (routing_result IS NOT NULL"
                        + " OR simulated_now IS NOT NULL)")
                .param("t", a.tenant.value())
                .query(Long.class)
                .single())
        .isZero();
  }

  @Test
  @DisplayName("DM-E-51 every test-mode step execution has its simulated time and note")
  void stepFields() {
    handlers.reset();
    UUID incident = openIncident();
    liveRun(incident, 1, TestContents.linear("diagnostic"));
    UUID run =
        testRun(
            incident,
            Ids.newId(),
            TestContents.linear("diagnostic", "wait", "ticket", "notification", "escalation"));
    assertThat(awaitEnded(run, Duration.ofSeconds(10)).state()).isEqualTo(RunState.FINISHED);
    List<StepExecutionView> steps = a.executions(run);
    Instant stable = stableAt(incident);
    assertThat(steps).allSatisfy(step -> assertThat(step.simulatedAt()).isNotNull());
    assertThat(steps)
        .allSatisfy(step -> assertThat(step.state()).isEqualTo(StepExecutionState.COMPLETED));
    assertThat(steps.stream().map(StepExecutionView::simulatedAt))
        .containsExactly(
            stable,
            stable,
            stable,
            stable.plusSeconds(60),
            stable.plusSeconds(60),
            stable.plusSeconds(60));
    assertThat(steps.stream().map(StepExecutionView::testNote))
        .containsExactly(
            null,
            "Stored result of the original run.",
            "Simulated wait of 60 s.",
            "Simulated: no ticket change.",
            "Simulated: would notify Database Operations.",
            "Simulated escalation to level 1: NOC Shift Lead.");
    // The live run's step executions have none.
    assertThat(
            postgres
                .sql(
                    "SELECT count(*) FROM engine.step_execution s JOIN engine.workflow_run r"
                        + " ON r.id = s.run_id WHERE r.tenant_id = :t AND r.mode = 'live'"
                        + " AND (s.simulated_at IS NOT NULL OR s.test_note IS NOT NULL)")
                .param("t", a.tenant.value())
                .query(Long.class)
                .single())
        .isZero();
  }

  @Test
  @DisplayName("AR-E-10 test-mode events carry mode test and the test replay id")
  void events() {
    handlers.reset();
    UUID incident = openIncident();
    liveRun(incident, 1, TestContents.linear("ticket"));
    UUID replay = Ids.newId();
    UUID run = testRun(incident, replay, TestContents.linear("ticket", "wait"));
    assertThat(awaitEnded(run, Duration.ofSeconds(10)).state()).isEqualTo(RunState.FINISHED);
    List<Object> events =
        recorder.events.stream()
            .filter(
                event ->
                    switch (event) {
                      case RunStarted e -> e.runId().equals(run);
                      case StepChanged e -> e.runId().equals(run);
                      case RunFinished e -> e.runId().equals(run);
                      default -> false;
                    })
            .toList();
    assertThat(events.getFirst())
        .isEqualTo(new RunStarted(a.tenant, run, incident, RunMode.TEST, replay));
    assertThat(events.getLast())
        .isEqualTo(new RunFinished(a.tenant, run, incident, RunMode.TEST, replay));
    List<StepChanged> changes =
        events.stream().filter(StepChanged.class::isInstance).map(StepChanged.class::cast).toList();
    // The Trigger once, then each step when it starts and when it completes.
    assertThat(changes).hasSize(5);
    assertThat(changes)
        .allSatisfy(
            change -> {
              assertThat(change.mode()).isEqualTo(RunMode.TEST);
              assertThat(change.testReplayId()).isEqualTo(replay);
              assertThat(change.incidentId()).isEqualTo(incident);
            });
  }

  @Test
  @DisplayName("DM-R-47 a test run fails with step_limit_reached after 1,000 step executions")
  void stepLimit() {
    handlers.reset();
    UUID incident = openIncident();
    liveRun(incident, 1, TestContents.linear("ticket"));
    ObjectNode content = (ObjectNode) TestContents.JSON.readTree(TestContents.linear("wait"));
    ArrayNode connections = (ArrayNode) content.get("connections");
    connections.removeAll();
    connections.add(connection("s-trigger", "next", "s-1"));
    connections.add(connection("s-1", "timed_out", "s-1"));
    connections.add(connection("s-1", "event_received", "s-1"));
    UUID run = testRun(incident, Ids.newId(), TestContents.JSON.writeValueAsString(content));
    RunView view = awaitEnded(run, Duration.ofSeconds(300));
    assertThat(view.state()).isEqualTo(RunState.FAILED);
    assertThat(view.endReason()).isEqualTo(EndReason.STEP_LIMIT_REACHED);
    List<StepExecutionView> steps = a.executions(run);
    assertThat(steps).hasSize(1000);
    assertThat(steps)
        .allSatisfy(step -> assertThat(step.state()).isEqualTo(StepExecutionState.COMPLETED));
    assertThat(steps.getLast().visit()).isEqualTo(999);
    assertThat(view.simulatedNow()).isEqualTo(stableAt(incident).plusSeconds(999L * 60));
  }

  private static ObjectNode connection(String from, String output, String to) {
    ObjectNode connection = TestContents.JSON.createObjectNode();
    connection.put("from_step_id", from);
    connection.put("from_output", output);
    connection.put("to_step_id", to);
    return connection;
  }
}
