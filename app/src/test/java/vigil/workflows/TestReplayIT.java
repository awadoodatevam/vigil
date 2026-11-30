package vigil.workflows;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.util.AopTestUtils;
import tools.jackson.databind.node.ObjectNode;
import vigil.engine.api.RunFinished;
import vigil.engine.api.RunMode;
import vigil.engine.api.RunView;
import vigil.engine.api.StepExecutionState;
import vigil.engine.api.StepExecutionView;
import vigil.incidents.api.IncidentView;
import vigil.incidents.api.Severity;
import vigil.routing.api.EvaluationView;
import vigil.routing.api.NotAppliedReason;
import vigil.routing.api.RequestedBy;
import vigil.shared.Actor;
import vigil.testsupport.DoubleDelivery;
import vigil.workflows.api.TestReplayFinished;
import vigil.workflows.api.TestReplayState;
import vigil.workflows.api.TestReplayStep;
import vigil.workflows.api.TestReplaySubject;
import vigil.workflows.api.TestReplayView;
import vigil.workflows.api.ValidationViolation;
import vigil.workflows.api.WorkflowVersionView;

/** The test replays of P-36 spec Section 6.4 on the demo bundle (SB-D02 step 3). */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class TestReplayIT {

  private static final String DEMO_NOTE =
      "Simulated: would notify Customer Care, Database Operations, NOC L1, VAS Service Owners.";
  private static final String FIRST_APPROVAL = "Simulated approval. Eligible: Database Operations.";
  private static final String SECOND_APPROVAL =
      "Simulated approval. Eligible: Database Operations. The approver must differ from the"
          + " approvers of earlier Approval steps.";

  private ReplayFixture f;
  private JdbcClient postgres;
  private UUID storm;
  private UUID draftReplay;
  private final List<UUID> replays = new ArrayList<>();

  @BeforeAll
  void start() {
    f = new ReplayFixture("test-replay.test");
    postgres = f.demo.postgres;
    storm = f.stormIncident();
  }

  @AfterAll
  void stop() {
    f.close();
  }

  private UUID replay(UUID incident, TestReplaySubject subject, long number) {
    UUID id = f.replay(incident, subject, number);
    replays.add(id);
    return id;
  }

  private long count(String sql) {
    return postgres.sql(sql).param("t", f.tenant.value()).query(Long.class).single();
  }

  private long testRuns() {
    return count("SELECT count(*) FROM engine.workflow_run WHERE tenant_id = :t AND mode = 'test'");
  }

  private long dryRuns() {
    return count(
        "SELECT count(*) FROM routing.routing_evaluation WHERE tenant_id = :t"
            + " AND requested_by = 'test_replay'");
  }

  private Map<String, Object> row(UUID replay) {
    return postgres
        .sql("SELECT * FROM workflows.test_replay_result WHERE id = :id")
        .param("id", replay)
        .query()
        .singleRow();
  }

  private static List<String> ids(TestReplayView view) {
    return view.path().stream().map(TestReplayStep::stepId).toList();
  }

  private static TestReplayStep step(TestReplayView view, String stepId) {
    return view.path().stream().filter(s -> s.stepId().equals(stepId)).findFirst().orElseThrow();
  }

  @Test
  @Order(1)
  @DisplayName(
      "SL-A2-06 a replay of the storm incident on the draft gives SB-D02 step 3's path, notes and"
          + " dry run")
  void stormOnDraft() {
    IncidentView incident = f.incidents.incident(f.tenant, storm).orElseThrow();
    assertThat(incident.severity()).isEqualTo(Severity.P1);
    assertThat(incident.ownerTeamKey()).isEqualTo("db-ops");
    UUID live = f.awaitLiveRun(storm);
    StepExecutionView waitAck =
        f.engine.stepExecutions(f.tenant, live).stream()
            .filter(s -> s.stepId().equals("s-wait-ack"))
            .findFirst()
            .orElseThrow();
    assertThat(incident.acknowledgedAt())
        .isEqualTo(waitAck.startedAt().plusSeconds(ReplayFixture.ACKNOWLEDGED_AFTER_S));
    f.changeRouting();
    long revision = f.saveDraft(ReplayFixture.draftOfVersion2());
    long auditsBefore = f.demo.auditEvents(f.tenant);
    int calls = f.handlers.calls().size();
    draftReplay = replay(storm, TestReplaySubject.DRAFT, revision);
    TestReplayView view = f.awaitFinished(draftReplay);
    assertThat(view.state()).isEqualTo(TestReplayState.COMPLETED);
    // The dry run with the routing rules saved before.
    EvaluationView dryRun =
        f.routing.evaluation(f.tenant, view.routingEvaluationId()).orElseThrow();
    assertThat(dryRun.result().severity()).isEqualTo(Severity.P1);
    assertThat(dryRun.result().ownerTeamKey()).isEqualTo("db-ops");
    assertThat(dryRun.result().informedTeamKeys())
        .containsExactly("customer-care", "vas-service-owners");
    assertThat(dryRun.ruleSetRevision()).isEqualTo(2);
    // The path: the P1 branch with both approvals.
    assertThat(ids(view))
        .containsExactly(
            "s-trigger",
            "s-severity",
            "s-diagnose",
            "s-investigate",
            "s-summarise",
            "s-ticket",
            "s-notify",
            "s-wait-ack",
            "s-similar",
            "s-approve",
            "s-approve-2",
            "s-action",
            "s-recover",
            "s-resolve");
    assertThat(step(view, "s-severity").namedOutput()).isEqualTo("p1");
    assertThat(step(view, "s-notify").note()).isEqualTo(DEMO_NOTE);
    assertThat(step(view, "s-wait-ack").note())
        .startsWith(
            "Simulated escalation to level 1: NOC Shift Lead (not acknowledged within 120 s).")
        .isEqualTo(
            "Simulated escalation to level 1: NOC Shift Lead (not acknowledged within 120 s)."
                + " Acknowledged at +3:20.");
    assertThat(step(view, "s-approve").namedOutput()).isEqualTo("approved");
    assertThat(step(view, "s-approve").note()).isEqualTo(FIRST_APPROVAL);
    assertThat(step(view, "s-approve-2").namedOutput()).isEqualTo("approved");
    assertThat(step(view, "s-approve-2").note()).isEqualTo(SECOND_APPROVAL);
    assertThat(step(view, "s-action").namedOutput()).isEqualTo("succeeded");
    assertThat(step(view, "s-action").note()).isEqualTo("Stored result of the original run.");
    assertThat(step(view, "s-recover").namedOutput()).isEqualTo("recovered");
    assertThat(step(view, "s-resolve").note()).isEqualTo("Simulated: no ticket change.");
    assertThat(step(view, "s-approve-2").label()).isEqualTo("DB Ops second approval");
    // No step handler, connector or audit event.
    assertThat(f.handlers.calls()).hasSize(calls);
    assertThat(f.demo.auditEvents(f.tenant)).isEqualTo(auditsBefore);
  }

  @Test
  @Order(2)
  @DisplayName("PM-M11-08 a replay of a version runs that version's content and stores its result")
  void version() {
    WorkflowVersionView version1 = f.workflows.versions(f.tenant).getLast();
    UUID id = replay(storm, TestReplaySubject.VERSION, 1);
    TestReplayView view = f.awaitFinished(id);
    assertThat(view.state()).isEqualTo(TestReplayState.COMPLETED);
    assertThat(view.subjectKind()).isEqualTo(TestReplaySubject.VERSION);
    assertThat(view.versionId()).isEqualTo(version1.id());
    assertThat(view.versionNumber()).isEqualTo(1);
    RunView run = f.engine.run(f.tenant, view.testRunId()).orElseThrow();
    assertThat(DemoContents.JSON.readTree(run.contentJson()))
        .isEqualTo(DemoContents.JSON.readTree(version1.contentJson()));
    assertThat(ids(view)).doesNotContain("s-approve-2").contains("s-approve", "s-action");
    // Version 1's 600 s timer: acknowledged within it.
    assertThat(step(view, "s-wait-ack").note()).isEqualTo("Acknowledged at +3:20.");
  }

  @Test
  @Order(3)
  @DisplayName("DM-E-49 the result holds its subject, dry run, test run and path")
  void resultFields() {
    TestReplayView view = f.result(draftReplay);
    Map<String, Object> row = row(draftReplay);
    assertThat(view.sourceIncidentId()).isEqualTo(storm);
    assertThat(view.incidentNumber())
        .isEqualTo(f.incidents.incident(f.tenant, storm).orElseThrow().number());
    assertThat(view.subjectKind()).isEqualTo(TestReplaySubject.DRAFT);
    assertThat(view.draftId()).isEqualTo(f.workflows.draft(f.tenant).orElseThrow().id());
    assertThat(view.draftRevision()).isEqualTo(2);
    assertThat(view.versionId()).isNull();
    assertThat(view.startedBy()).isEqualTo(Actor.user(f.admin));
    assertThat(view.finishedAt()).isNotNull();
    assertThat(view.failureReason()).isNull();
    // The validation stored before the replay.
    assertThat(
            postgres
                .sql("SELECT valid FROM workflows.validation_result WHERE id = :id")
                .param("id", view.validationResultId())
                .query(Boolean.class)
                .single())
        .isTrue();
    assertThat(row.get("validation_result_id")).isEqualTo(view.validationResultId());
    // The dry run: recorded, not applied.
    EvaluationView dryRun =
        f.routing.evaluation(f.tenant, view.routingEvaluationId()).orElseThrow();
    assertThat(dryRun.requestedBy()).isEqualTo(RequestedBy.TEST_REPLAY);
    assertThat(dryRun.applied()).isFalse();
    assertThat(dryRun.notAppliedReason()).isEqualTo(NotAppliedReason.DRY_RUN);
    // The test run and the path from its completed step executions.
    RunView run = f.engine.run(f.tenant, view.testRunId()).orElseThrow();
    assertThat(run.mode()).isEqualTo(RunMode.TEST);
    assertThat(run.testReplayId()).isEqualTo(draftReplay);
    List<StepExecutionView> steps = f.engine.stepExecutions(f.tenant, run.id());
    assertThat(view.path())
        .containsExactlyElementsOf(
            steps.stream()
                .filter(s -> s.state() == StepExecutionState.COMPLETED)
                .map(
                    s ->
                        new TestReplayStep(
                            s.stepId(),
                            s.stepType(),
                            s.namedOutput(),
                            s.testNote(),
                            s.simulatedAt(),
                            view.path().stream()
                                .filter(p -> p.stepId().equals(s.stepId()))
                                .findFirst()
                                .orElseThrow()
                                .label()))
                .toList());
    assertThat(view.path().getFirst().simulatedAt())
        .isEqualTo(f.incidents.incident(f.tenant, storm).orElseThrow().stableAt());
  }

  @Test
  @Order(4)
  @DisplayName("PM-M11-04 a draft with violations is not replayed")
  void invalidDraft() {
    ObjectNode invalid = ReplayFixture.draftOfVersion2();
    ((ObjectNode) DemoContents.step(invalid, "s-approve-2").get("parameters")).remove("expiry");
    long revision = f.saveDraft(invalid);
    long runs = testRuns();
    long evaluations = dryRuns();
    UUID id = replay(storm, TestReplaySubject.DRAFT, revision);
    TestReplayView view = f.result(id);
    assertThat(view.state()).isEqualTo(TestReplayState.FAILED);
    assertThat(view.testRunId()).isNull();
    assertThat(view.routingEvaluationId()).isNull();
    assertThat(testRuns()).isEqualTo(runs);
    assertThat(dryRuns()).isEqualTo(evaluations);
    assertThat(view.path()).isEmpty();
  }

  @Test
  @Order(5)
  @DisplayName("DM-E49-R2 the failed result keeps the validation result and its reason")
  void invalidDraftResult() {
    long revision = f.workflows.draft(f.tenant).orElseThrow().revision();
    UUID id = replay(storm, TestReplaySubject.DRAFT, revision);
    TestReplayView view = f.result(id);
    assertThat(view.state()).isEqualTo(TestReplayState.FAILED);
    assertThat(view.failureReason()).isEqualTo("The draft has 1 problem.");
    assertThat(view.finishedAt()).isEqualTo(view.startedAt());
    Map<String, Object> validation =
        postgres
            .sql(
                "SELECT valid, draft_revision, violations::text AS v FROM"
                    + " workflows.validation_result WHERE id = :id")
            .param("id", view.validationResultId())
            .query()
            .singleRow();
    assertThat(validation.get("valid")).isEqualTo(false);
    assertThat(validation.get("draft_revision")).isEqualTo(revision);
    assertThat((String) validation.get("v")).contains("parameter_valid", "s-approve-2");
  }

  @Test
  @Order(5)
  @DisplayName("DM-E49-R2 the result's view holds the stored violations")
  void invalidDraftViolations() {
    long revision = f.workflows.draft(f.tenant).orElseThrow().revision();
    TestReplayView view = f.result(replay(storm, TestReplaySubject.DRAFT, revision));
    String stored =
        postgres
            .sql("SELECT violations::text FROM workflows.validation_result WHERE id = :id")
            .param("id", view.validationResultId())
            .query(String.class)
            .single();
    List<ValidationViolation> expected = new ArrayList<>();
    for (var violation : DemoContents.JSON.readTree(stored)) {
      expected.add(
          new ValidationViolation(
              violation.get("rule").stringValue(),
              violation.get("step_id").isNull() ? null : violation.get("step_id").stringValue(),
              violation.get("output").isNull() ? null : violation.get("output").stringValue(),
              violation.get("message").stringValue()));
    }
    assertThat(view.violations()).isEqualTo(expected);
    assertThat(view.violations())
        .singleElement()
        .satisfies(
            v -> {
              assertThat(v.rule()).isEqualTo("parameter_valid");
              assertThat(v.stepId()).isEqualTo("s-approve-2");
              assertThat(v.output()).isNull();
              assertThat(v.message()).isEqualTo("Expiry: a value is needed");
            });
    // A version replay and a valid draft's replay hold none.
    assertThat(f.result(draftReplay).violations()).isEmpty();
    assertThat(f.result(replay(storm, TestReplaySubject.VERSION, 1)).violations()).isEmpty();
  }

  @Test
  @Order(6)
  @DisplayName("DM-R-68 forming, merged and never-run incidents give failed results")
  void notReplayable() {
    long runs = testRuns();
    for (UUID incident : List.of(f.formingIncident(), f.mergedIncident(), f.incidentWithoutRun())) {
      TestReplayView view = f.result(replay(incident, TestReplaySubject.VERSION, 1));
      assertThat(view.state()).isEqualTo(TestReplayState.FAILED);
      assertThat(view.testRunId()).isNull();
    }
    assertThat(testRuns()).isEqualTo(runs);
    // The candidates: open, resolved or closed with a live run, newest first.
    assertThat(f.workflows.testReplayCandidates(f.tenant))
        .extracting(c -> c.incidentId())
        .containsExactly(storm);
  }

  /**
   * A replay of version 1 started in a transaction in which its test run is then ended {@code
   * failed} with {@code step_failed_repeatedly}; {@code RunFinished} is published when {@code
   * publish}. Answers the replay's id and its run's id.
   */
  private UUID[] failedRun(boolean publish) {
    JdbcClient app = f.demo.app.context().getBean(JdbcClient.class);
    ApplicationEventPublisher events = f.demo.app.context();
    return f.tx.execute(
        status -> {
          UUID id = f.replay(storm, TestReplaySubject.VERSION, 1);
          replays.add(id);
          UUID run =
              app.sql("SELECT test_run_id FROM workflows.test_replay_result WHERE id = :id")
                  .param("id", id)
                  .query(UUID.class)
                  .single();
          app.sql(
                  "UPDATE engine.workflow_run SET state = 'failed', end_reason ="
                      + " 'step_failed_repeatedly', end_detail = 'step ''Check the DB server'' did"
                      + " not answer after 4 attempts', finished_at = now(), next_step_id = NULL"
                      + " WHERE id = :id")
              .param("id", run)
              .update();
          if (publish) {
            events.publishEvent(new RunFinished(f.tenant, run, storm, RunMode.TEST, id));
          }
          return new UUID[] {id, run};
        });
  }

  @Test
  @Order(7)
  @DisplayName("DC-TX-11 every test replay failure reason")
  void failureReasons() {
    ObjectNode invalid = ReplayFixture.draftOfVersion2();
    ((ObjectNode) DemoContents.step(invalid, "s-approve-2").get("parameters")).remove("expiry");
    ((ObjectNode) DemoContents.step(invalid, "s-approve").get("parameters")).remove("expiry");
    long revision = f.saveDraft(invalid);
    assertThat(f.result(replay(storm, TestReplaySubject.DRAFT, revision)).failureReason())
        .isEqualTo("The draft has 2 problems.");
    assertThat(f.result(replay(f.formingIncident(), TestReplaySubject.VERSION, 1)).failureReason())
        .isEqualTo("This incident cannot be replayed while it is forming or merged.");
    assertThat(
            f.result(replay(f.incidentWithoutRun(), TestReplaySubject.VERSION, 1)).failureReason())
        .isEqualTo("This incident cannot be replayed: it has no workflow run.");
    UUID failed = failedRun(true)[0];
    assertThat(f.awaitFinished(failed).failureReason())
        .isEqualTo(
            "The test run failed: step 'Check the DB server' did not answer after 4 attempts.");
    long loop = f.saveDraft(ReplayFixture.loopDraft());
    UUID limit = replay(storm, TestReplaySubject.DRAFT, loop);
    TestReplayView view = f.awaitFinished(limit, Duration.ofSeconds(300));
    assertThat(view.state()).isEqualTo(TestReplayState.FAILED);
    assertThat(view.failureReason()).isEqualTo("The test run stopped after 1,000 steps.");
    assertThat(view.path()).hasSize(1000);
  }

  @Test
  @Order(8)
  @DisplayName("DC-A-15 a failed result always has its failure reason")
  void failedHasReason() {
    List<Map<String, Object>> failed =
        postgres
            .sql(
                "SELECT failure_reason, finished_at FROM workflows.test_replay_result"
                    + " WHERE tenant_id = :t AND state = 'failed'")
            .param("t", f.tenant.value())
            .query()
            .listOfRows();
    assertThat(failed).hasSizeGreaterThanOrEqualTo(8);
    assertThat(failed)
        .allSatisfy(
            r -> {
              assertThat((String) r.get("failure_reason")).isNotBlank();
              assertThat(r.get("finished_at")).isNotNull();
            });
    // The table refuses a failed result without one.
    assertThatThrownBy(
            () ->
                postgres
                    .sql(
                        "UPDATE workflows.test_replay_result SET failure_reason = NULL"
                            + " WHERE tenant_id = :t AND state = 'failed'")
                    .param("t", f.tenant.value())
                    .update())
        .hasMessageContaining("check constraint");
  }

  @Test
  @Order(9)
  @DisplayName("DM-SM-16 a result moves from running to completed or failed once")
  void onceOnly() {
    UUID[] stalled = failedRun(false);
    TestReplayView running = f.result(stalled[0]);
    assertThat(running.state()).isEqualTo(TestReplayState.RUNNING);
    assertThat(running.finishedAt()).isNull();
    assertThat(running.path()).isEmpty();
    TestReplayListener listener =
        AopTestUtils.getUltimateTargetObject(
            f.demo.app.context().getBean(TestReplayListener.class));
    RunFinished event = new RunFinished(f.tenant, stalled[1], storm, RunMode.TEST, stalled[0]);
    f.tx.executeWithoutResult(status -> listener.on(event));
    Map<String, Object> ended = row(stalled[0]);
    assertThat(ended.get("state")).isEqualTo("failed");
    // A completed result stays as it is when its run's end comes again.
    Map<String, Object> completed = row(draftReplay);
    TestReplayView view = f.result(draftReplay);
    f.tx.executeWithoutResult(
        status ->
            listener.on(
                new RunFinished(f.tenant, view.testRunId(), storm, RunMode.TEST, draftReplay)));
    f.tx.executeWithoutResult(status -> listener.on(event));
    assertThat(row(draftReplay)).isEqualTo(completed);
    assertThat(row(stalled[0])).isEqualTo(ended);
  }

  /** Per table of every schema except engine, workflows and platform: rows and last update. */
  private Map<String, List<Object>> otherRecords() {
    Map<String, List<Object>> records = new LinkedHashMap<>();
    List<Map<String, Object>> tables =
        postgres
            .sql(
                "SELECT t.table_schema, t.table_name, EXISTS (SELECT 1 FROM"
                    + " information_schema.columns c WHERE c.table_schema = t.table_schema AND"
                    + " c.table_name = t.table_name AND c.column_name = 'updated_at') AS updated"
                    + " FROM information_schema.tables t WHERE t.table_type = 'BASE TABLE' AND"
                    + " t.table_schema NOT IN ('engine', 'workflows', 'platform', 'pg_catalog',"
                    + " 'information_schema', 'public') ORDER BY 1, 2")
            .query()
            .listOfRows();
    for (Map<String, Object> table : tables) {
      String name = table.get("table_schema") + "." + table.get("table_name");
      String sql =
          "SELECT count(*)::text"
              + (Boolean.TRUE.equals(table.get("updated"))
                  ? " || ' ' || coalesce(max(updated_at)::text, '')"
                  : "")
              + " FROM "
              + name;
      records.put(name, List.of(postgres.sql(sql).query(String.class).single()));
    }
    return records;
  }

  @Test
  @Order(10)
  @DisplayName(
      "DM-C-09 a replay creates or changes no record outside vigil-engine, vigil-workflows and the"
          + " dry run")
  void isolation() {
    Map<String, List<Object>> before = otherRecords();
    long evaluations = dryRuns();
    Instant clock = ReplayFixture.CLOCK.instant();
    UUID id = replay(storm, TestReplaySubject.VERSION, 1);
    assertThat(f.awaitFinished(id).state()).isEqualTo(TestReplayState.COMPLETED);
    Map<String, List<Object>> after = otherRecords();
    assertThat(dryRuns()).isEqualTo(evaluations + 1);
    before.remove("routing.routing_evaluation");
    after.remove("routing.routing_evaluation");
    assertThat(after).isEqualTo(before);
    assertThat(ReplayFixture.CLOCK.instant()).isEqualTo(clock);
  }

  @Test
  @Order(11)
  @DisplayName("AR-E-15 every finished replay is announced once")
  void announced() {
    assertThat(replays).hasSizeGreaterThanOrEqualTo(10);
    for (UUID id : replays) {
      ReplayFixture.await(
          () -> f.demo.publications(TestReplayFinished.class.getName(), id.toString()) >= 1);
      assertThat(f.demo.publications(TestReplayFinished.class.getName(), id.toString()))
          .as("announcements of %s", id)
          .isEqualTo(1);
    }
  }

  @Test
  @Order(12)
  @DisplayName("AR-Q-05 the test replay listener: RunFinished delivered twice")
  void doubleDelivery() {
    UUID[] stalled = failedRun(false);
    TestReplayListener listener =
        AopTestUtils.getUltimateTargetObject(
            f.demo.app.context().getBean(TestReplayListener.class));
    DoubleDelivery.assertSameResult(
        f.demo.app.context().getBean(JdbcClient.class),
        "workflows",
        f.tx,
        () -> listener.on(new RunFinished(f.tenant, stalled[1], storm, RunMode.TEST, stalled[0])));
    assertThat(f.result(stalled[0]).state()).isEqualTo(TestReplayState.FAILED);
  }
}
