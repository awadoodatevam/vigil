package vigil.api;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;
import vigil.identity.api.IdentityService;
import vigil.identity.api.Permission;
import vigil.incidents.api.IncidentService;
import vigil.incidents.api.IncidentView;
import vigil.routing.api.EvaluationView;
import vigil.routing.api.RoutingService;
import vigil.servicemap.api.ServiceMapService;
import vigil.shared.StepCall.StepType;
import vigil.shared.TenantId;
import vigil.shared.VigilError;
import vigil.shared.VigilError.Code;
import vigil.workflows.api.StepOutput;
import vigil.workflows.api.StepTypeDefinition;
import vigil.workflows.api.StepTypeDisplay;
import vigil.workflows.api.TestReplayStep;
import vigil.workflows.api.TestReplaySubject;
import vigil.workflows.api.TestReplayView;
import vigil.workflows.api.WorkflowService;

/**
 * AR-I-47 to AR-I-49: the test replay operations (P-36 spec Section 6.5); AR-I-49 with the draft's
 * violations (P-45 spec Section 6.2).
 */
@RestController
@Profile("!migrate")
class TestReplayController {

  private final WorkflowService workflows;
  private final IncidentService incidents;
  private final RoutingService routing;
  private final IdentityService identity;
  private final ServiceMapService serviceMap;

  TestReplayController(
      WorkflowService workflows,
      IncidentService incidents,
      RoutingService routing,
      IdentityService identity,
      ServiceMapService serviceMap) {
    this.workflows = workflows;
    this.incidents = incidents;
    this.routing = routing;
    this.identity = identity;
    this.serviceMap = serviceMap;
  }

  /** AR-I-47. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Candidates(List<Candidate> incidents) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Candidate(String incidentId, Long number, String title) {}

  /** AR-I-48. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Started(String testReplayId) {}

  /** AR-I-49. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Result(
      String testReplayId,
      String incidentId,
      Long incidentNumber,
      String subjectKind,
      Long versionNumber,
      Long draftRevision,
      String state,
      String failureReason,
      Routing routing,
      List<PathLine> path,
      ActorName startedBy,
      String startedAt,
      String finishedAt,
      List<Violation> violations) {}

  /** A violation of a draft replay's validation (CTX-D-107 (2)). */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Violation(String rule, String stepId, String output, String message) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Routing(
      long ruleSetRevision, String severity, TeamName ownerTeam, List<TeamName> informedTeams) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record PathLine(
      int position,
      String stepId,
      String label,
      String stepType,
      String stepTypeDisplayName,
      String namedOutput,
      String namedOutputDisplayText,
      String simulatedAt,
      Long offsetS,
      String note) {}

  @GetMapping("/api/v1/test-replays/candidates")
  @RequiresPermission(Permission.RUN_TEST_REPLAY)
  Candidates candidates(TenantId tenant) {
    return new Candidates(
        workflows.testReplayCandidates(tenant).stream()
            .map(c -> new Candidate(c.incidentId().toString(), c.number(), c.title()))
            .toList());
  }

  @PostMapping("/api/v1/test-replays")
  @RequiresPermission(Permission.RUN_TEST_REPLAY)
  ResponseEntity<Started> start(ApiCaller caller, @RequestBody(required = false) JsonNode body) {
    if (body == null || !body.isObject()) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    JsonNode incident = body.get("incident_id");
    if (incident == null
        || !incident.isString()
        || !IncidentGuard.UUID_TEXT.matcher(incident.stringValue()).matches()) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    JsonNode kind = body.get("subject_kind");
    TestReplaySubject subject =
        kind == null || !kind.isString()
            ? null
            : TestReplaySubject.fromKey(kind.stringValue()).orElse(null);
    if (subject == null) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    JsonNode number =
        body.get(subject == TestReplaySubject.VERSION ? "version_number" : "draft_revision");
    if (number == null
        || !number.isIntegralNumber()
        || !number.canConvertToLong()
        || number.longValue() < 1) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    UUID id =
        workflows.startTestReplay(
            caller.tenantId(),
            caller.user().id(),
            UUID.fromString(incident.stringValue()),
            subject,
            number.longValue());
    return ResponseEntity.status(HttpStatus.CREATED).body(new Started(id.toString()));
  }

  @GetMapping("/api/v1/test-replays/{test_replay_id}")
  @RequiresPermission(Permission.VIEW)
  Result result(TenantId tenant, @PathVariable("test_replay_id") String testReplayId) {
    if (testReplayId == null || !IncidentGuard.UUID_TEXT.matcher(testReplayId).matches()) {
      throw new VigilError(Code.NOT_FOUND);
    }
    TestReplayView view =
        workflows
            .testReplay(tenant, UUID.fromString(testReplayId))
            .orElseThrow(() -> new VigilError(Code.NOT_FOUND));
    Names names = new Names(identity, serviceMap, tenant);
    Instant clockStart =
        incidents
            .incident(tenant, view.sourceIncidentId())
            .map(IncidentView::stableAt)
            .orElse(null);
    Routing dryRun =
        view.routingEvaluationId() == null
            ? null
            : routing
                .evaluation(tenant, view.routingEvaluationId())
                .map(evaluation -> routing(evaluation, names))
                .orElse(null);
    Map<StepType, String> typeNames = new HashMap<>();
    for (StepTypeDisplay display : workflows.stepTypeDisplays()) {
      typeNames.put(display.type(), display.displayName());
    }
    Map<StepType, List<StepOutput>> outputs = new HashMap<>();
    for (StepTypeDefinition definition : workflows.stepTypes()) {
      outputs.put(definition.type(), definition.outputs());
    }
    List<TestReplayStep> path = view.path();
    List<PathLine> lines =
        IntStream.range(0, path.size())
            .mapToObj(
                i -> {
                  TestReplayStep step = path.get(i);
                  return new PathLine(
                      i + 1,
                      step.stepId(),
                      step.label(),
                      step.stepType() == null ? null : step.stepType().key(),
                      typeNames.get(step.stepType()),
                      step.namedOutput(),
                      outputs.getOrDefault(step.stepType(), List.of()).stream()
                          .filter(output -> output.key().equals(step.namedOutput()))
                          .map(StepOutput::displayText)
                          .findFirst()
                          .orElse(step.namedOutput()),
                      step.simulatedAt() == null ? null : ApiTimes.format(step.simulatedAt()),
                      step.simulatedAt() == null || clockStart == null
                          ? null
                          : Math.floorDiv(
                              Duration.between(clockStart, step.simulatedAt()).toMillis(), 1000L),
                      step.note());
                })
            .toList();
    return new Result(
        view.id().toString(),
        view.sourceIncidentId().toString(),
        view.incidentNumber(),
        view.subjectKind().key(),
        view.versionNumber(),
        view.draftRevision(),
        view.state().key(),
        view.failureReason(),
        dryRun,
        lines,
        names.actor(view.startedBy()),
        ApiTimes.format(view.startedAt()),
        view.finishedAt() == null ? null : ApiTimes.format(view.finishedAt()),
        view.violations().stream()
            .map(v -> new Violation(v.rule(), v.stepId(), v.output(), v.message()))
            .toList());
  }

  private static Routing routing(EvaluationView evaluation, Names names) {
    return new Routing(
        evaluation.ruleSetRevision(),
        evaluation.result().severity() == null ? null : evaluation.result().severity().key(),
        evaluation.result().ownerTeamKey() == null
            ? null
            : names.team(evaluation.result().ownerTeamKey()),
        names.teams(evaluation.result().informedTeamKeys()));
  }
}
