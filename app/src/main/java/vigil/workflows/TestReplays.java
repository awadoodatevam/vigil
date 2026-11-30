package vigil.workflows;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import vigil.engine.api.EndReason;
import vigil.engine.api.EngineService;
import vigil.engine.api.RunMode;
import vigil.engine.api.RunState;
import vigil.engine.api.RunView;
import vigil.engine.api.StepExecutionState;
import vigil.identity.api.IdentityService;
import vigil.identity.api.Permission;
import vigil.incidents.api.IncidentService;
import vigil.incidents.api.IncidentState;
import vigil.incidents.api.IncidentView;
import vigil.routing.api.EvaluationView;
import vigil.routing.api.RequestedBy;
import vigil.routing.api.RoutingService;
import vigil.shared.Actor;
import vigil.shared.Ids;
import vigil.shared.TenantId;
import vigil.shared.Timestamps;
import vigil.shared.VigilError;
import vigil.workflows.TestReplayRecords.PathStep;
import vigil.workflows.TestReplayRecords.Row;
import vigil.workflows.api.TestReplayCandidate;
import vigil.workflows.api.TestReplayFinished;
import vigil.workflows.api.TestReplayState;
import vigil.workflows.api.TestReplayStep;
import vigil.workflows.api.TestReplaySubject;
import vigil.workflows.api.TestReplayView;
import vigil.workflows.api.WorkflowDraftView;
import vigil.workflows.api.WorkflowVersionView;

/**
 * Test replays (PM-M11-08, DM-E-49, DM-R-68, DM-SM-16; P-36 spec Section 6.4): the candidates, the
 * start with the validation of a draft and the routing dry run, the end of a test run and the read.
 * A replay writes no audit event and makes no external call (DM-C-09).
 */
@Component
class TestReplays {

  private static final Logger LOG = LoggerFactory.getLogger(TestReplays.class);
  private static final Actor WORKFLOWS = Actor.module("vigil-workflows");

  static final String FORMING_OR_MERGED =
      "This incident cannot be replayed while it is forming or merged.";
  static final String NO_RUN = "This incident cannot be replayed: it has no workflow run.";
  static final String STEP_LIMIT = "The test run stopped after 1,000 steps.";

  private final WorkflowRecords workflows;
  private final TestReplayRecords records;
  private final WorkflowEditing editing;
  private final IdentityService identity;
  private final IncidentService incidents;
  private final RoutingService routing;
  private final EngineService engine;
  private final ApplicationEventPublisher events;
  private final TransactionTemplate tx;
  private final Clock clock;

  TestReplays(
      WorkflowRecords workflows,
      TestReplayRecords records,
      WorkflowEditing editing,
      IdentityService identity,
      IncidentService incidents,
      RoutingService routing,
      EngineService engine,
      ApplicationEventPublisher events,
      PlatformTransactionManager transactionManager,
      Clock clock) {
    this.workflows = workflows;
    this.records = records;
    this.editing = editing;
    this.identity = identity;
    this.incidents = incidents;
    this.routing = routing;
    this.engine = engine;
    this.events = events;
    this.tx = new TransactionTemplate(transactionManager);
    this.clock = clock;
  }

  /** DM-R-68: the incidents that can be replayed, newest first. */
  List<TestReplayCandidate> candidates(TenantId tenantId) {
    return incidents
        .incidents(
            tenantId, EnumSet.of(IncidentState.OPEN, IncidentState.RESOLVED, IncidentState.CLOSED))
        .stream()
        .filter(incident -> hasLiveRun(tenantId, incident.id()))
        .sorted(
            Comparator.comparing(IncidentView::createdAt)
                .thenComparing(
                    IncidentView::number, Comparator.nullsFirst(Comparator.naturalOrder()))
                .reversed())
        .map(
            incident -> new TestReplayCandidate(incident.id(), incident.number(), incident.title()))
        .toList();
  }

  private boolean hasLiveRun(TenantId tenantId, UUID incidentId) {
    return engine.runs(tenantId, incidentId).stream().anyMatch(run -> run.mode() == RunMode.LIVE);
  }

  /** PM-M11-08 with DM-R-68, in one transaction that locks the workflow row. */
  UUID start(
      TenantId tenantId, UUID userId, UUID incidentId, TestReplaySubject subject, long number) {
    Workflows.require(tenantId, userId, incidentId, subject);
    if (!identity.hasPermission(tenantId, userId, Permission.RUN_TEST_REPLAY)) {
      throw new VigilError(VigilError.Code.FORBIDDEN);
    }
    return tx.execute(
        status -> {
          workflows
              .lockWorkflow(tenantId)
              .orElseThrow(() -> new VigilError(VigilError.Code.NOT_FOUND));
          WorkflowVersionView version = null;
          WorkflowDraftView draft = null;
          if (subject == TestReplaySubject.VERSION) {
            version =
                workflows
                    .versionByNumber(tenantId, number)
                    .orElseThrow(() -> new VigilError(VigilError.Code.NOT_FOUND));
          } else {
            draft =
                workflows
                    .openDraft(tenantId)
                    .filter(open -> open.revision() == number)
                    .orElseThrow(() -> new VigilError(VigilError.Code.CONFLICT));
          }
          IncidentView incident =
              incidents
                  .incident(tenantId, incidentId)
                  .orElseThrow(() -> new VigilError(VigilError.Code.NOT_FOUND));
          Instant now = Timestamps.now(clock);
          UUID id = Ids.newId();
          UUID validationId = null;
          if (draft != null) {
            validationId = Ids.newId();
            List<Validation.Violation> violations =
                Validation.of(draft.contentJson(), editing.references(tenantId));
            workflows.insertValidationResult(
                tenantId,
                validationId,
                draft.id(),
                draft.revision(),
                violations.isEmpty(),
                WorkflowPartCheck.JSON.writeValueAsString(
                    WorkflowEditing.violationMaps(violations)),
                now);
            if (!violations.isEmpty()) {
              int n = violations.size();
              return failed(
                  tenantId,
                  id,
                  incidentId,
                  null,
                  draft,
                  validationId,
                  userId,
                  "The draft has " + n + (n == 1 ? " problem." : " problems."),
                  now);
            }
          }
          if (incident.state() == IncidentState.FORMING
              || incident.state() == IncidentState.MERGED) {
            return failed(
                tenantId,
                id,
                incidentId,
                version,
                draft,
                validationId,
                userId,
                FORMING_OR_MERGED,
                now);
          }
          if (!hasLiveRun(tenantId, incidentId)) {
            return failed(
                tenantId, id, incidentId, version, draft, validationId, userId, NO_RUN, now);
          }
          EvaluationView evaluation =
              routing.evaluate(tenantId, WORKFLOWS, incidentId, RequestedBy.TEST_REPLAY);
          records.insert(
              tenantId,
              row(
                  id,
                  incidentId,
                  version,
                  draft,
                  validationId,
                  evaluation.id(),
                  userId,
                  TestReplayState.RUNNING,
                  now,
                  null,
                  null),
              now);
          UUID run =
              engine.startTestRun(
                  tenantId,
                  WORKFLOWS,
                  incidentId,
                  id,
                  version == null ? null : version.id(),
                  draft == null ? null : draft.id(),
                  draft == null ? null : draft.revision(),
                  version == null ? draft.contentJson() : version.contentJson(),
                  evaluation.result());
          records.setTestRun(tenantId, id, run, now);
          LOG.info("test replay {} of incident {} started", id, incidentId);
          return id;
        });
  }

  /** A result created {@code failed}: finished when started, announced at once. */
  private UUID failed(
      TenantId tenantId,
      UUID id,
      UUID incidentId,
      WorkflowVersionView version,
      WorkflowDraftView draft,
      UUID validationId,
      UUID userId,
      String reason,
      Instant now) {
    records.insert(
        tenantId,
        row(
            id,
            incidentId,
            version,
            draft,
            validationId,
            null,
            userId,
            TestReplayState.FAILED,
            now,
            now,
            reason),
        now);
    events.publishEvent(new TestReplayFinished(tenantId, id));
    LOG.info("test replay {} of incident {} failed at its start", id, incidentId);
    return id;
  }

  private static Row row(
      UUID id,
      UUID incidentId,
      WorkflowVersionView version,
      WorkflowDraftView draft,
      UUID validationId,
      UUID evaluationId,
      UUID userId,
      TestReplayState state,
      Instant startedAt,
      Instant finishedAt,
      String reason) {
    return new Row(
        id,
        incidentId,
        draft == null ? TestReplaySubject.VERSION : TestReplaySubject.DRAFT,
        version == null ? null : version.id(),
        draft == null ? null : draft.id(),
        draft == null ? null : draft.revision(),
        validationId,
        evaluationId,
        null,
        state,
        List.of(),
        Actor.user(userId),
        startedAt,
        finishedAt,
        reason);
  }

  /**
   * DM-SM-16: the {@code running} result of the test run's test replay ends with its path; nothing
   * when there is none (AR-Q-05). Joins the caller's transaction.
   */
  void runFinished(TenantId tenantId, UUID testReplayId, UUID runId) {
    Optional<Row> result =
        records.lock(tenantId, testReplayId).filter(r -> r.state() == TestReplayState.RUNNING);
    Optional<RunView> run = engine.run(tenantId, runId);
    if (result.isEmpty() || run.isEmpty()) {
      return;
    }
    RunView view = run.get();
    if (view.state() != RunState.FINISHED
        && view.state() != RunState.FAILED
        && view.state() != RunState.CANCELLED) {
      return;
    }
    List<PathStep> path =
        engine.stepExecutions(tenantId, runId).stream()
            .filter(step -> step.state() == StepExecutionState.COMPLETED)
            .map(
                step ->
                    new PathStep(
                        step.stepId(),
                        step.stepType(),
                        step.namedOutput(),
                        step.testNote(),
                        step.simulatedAt()))
            .toList();
    TestReplayState state;
    String reason = null;
    if (view.state() == RunState.FINISHED) {
      state = TestReplayState.COMPLETED;
    } else {
      state = TestReplayState.FAILED;
      reason =
          view.endReason() == EndReason.STEP_LIMIT_REACHED
              ? STEP_LIMIT
              : ChangeList.cut(
                  "The test run failed: "
                      + (view.endDetail() == null ? view.endReason().key() : view.endDetail())
                      + ".");
    }
    if (records.finish(tenantId, testReplayId, state, path, reason, Timestamps.now(clock))) {
      events.publishEvent(new TestReplayFinished(tenantId, testReplayId));
      LOG.info("test replay {} ended: {}", testReplayId, state.key());
    }
  }

  /** The result with its incident's number, its subject's number and its path's labels. */
  Optional<TestReplayView> result(TenantId tenantId, UUID testReplayId) {
    Workflows.require(tenantId, testReplayId);
    return records
        .result(tenantId, testReplayId)
        .map(
            row -> {
              RunContentLabels labels =
                  row.testRunId() == null
                      ? RunContentLabels.NONE
                      : engine
                          .run(tenantId, row.testRunId())
                          .map(run -> RunContentLabels.of(run.contentJson()))
                          .orElse(RunContentLabels.NONE);
              return new TestReplayView(
                  row.id(),
                  row.sourceIncidentId(),
                  incidents
                      .incident(tenantId, row.sourceIncidentId())
                      .map(IncidentView::number)
                      .orElse(null),
                  row.subjectKind(),
                  row.versionId(),
                  row.versionId() == null
                      ? null
                      : workflows
                          .version(tenantId, row.versionId())
                          .map(WorkflowVersionView::number)
                          .orElse(null),
                  row.draftId(),
                  row.draftRevision(),
                  row.validationResultId(),
                  row.routingEvaluationId(),
                  row.testRunId(),
                  row.state(),
                  row.path().stream()
                      .map(
                          step ->
                              new TestReplayStep(
                                  step.stepId(),
                                  step.stepType(),
                                  step.namedOutput(),
                                  step.note(),
                                  step.simulatedAt(),
                                  labels.label(step.stepId())))
                      .toList(),
                  row.startedBy(),
                  row.startedAt(),
                  row.finishedAt(),
                  row.failureReason());
            });
  }

  /** The labels of a run's content by step id. */
  private record RunContentLabels(Map<String, String> labels) {

    static final RunContentLabels NONE = new RunContentLabels(Map.of());

    static RunContentLabels of(String contentJson) {
      Map<String, String> labels = new HashMap<>();
      for (JsonNode step : WorkflowPartCheck.JSON.readTree(contentJson).path("steps")) {
        JsonNode id = step.get("step_id");
        JsonNode label = step.get("label");
        if (id != null && id.isString() && label != null && label.isString()) {
          labels.putIfAbsent(id.stringValue(), label.stringValue());
        }
      }
      return new RunContentLabels(labels);
    }

    String label(String stepId) {
      return labels.get(stepId);
    }
  }
}
