package vigil.engine;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import vigil.engine.EngineRecords.RunRow;
import vigil.engine.EngineRecords.StepRow;
import vigil.engine.api.EndReason;
import vigil.engine.api.EngineService;
import vigil.engine.api.RunMode;
import vigil.engine.api.RunStarted;
import vigil.engine.api.RunState;
import vigil.engine.api.RunView;
import vigil.engine.api.Stage;
import vigil.engine.api.StepExecutionState;
import vigil.engine.api.StepExecutionView;
import vigil.engine.api.TimerView;
import vigil.incidents.api.IncidentService;
import vigil.incidents.api.IncidentView;
import vigil.incidents.api.Severity;
import vigil.routing.api.RoutingResult;
import vigil.shared.Actor;
import vigil.shared.Ids;
import vigil.shared.Key;
import vigil.shared.StepCall.StepType;
import vigil.shared.TenantId;
import vigil.shared.Timestamps;

/** The requests to vigil-engine (PM-M12; P-17 spec Section 6.5). */
@Service
class Engine implements EngineService {

  private static final Logger LOG = LoggerFactory.getLogger(Engine.class);
  private static final Actor WORKFLOWS = Actor.module("vigil-workflows");
  static final String NEXT = "next";

  private final EngineRecords records;
  private final Runs runs;
  private final HandOffs handOffs;
  private final ApplicationEventPublisher publisher;
  private final IncidentService incidents;
  private final Clock clock;

  Engine(
      EngineRecords records,
      Runs runs,
      HandOffs handOffs,
      ApplicationEventPublisher publisher,
      IncidentService incidents,
      Clock clock) {
    this.records = records;
    this.runs = runs;
    this.handOffs = handOffs;
    this.publisher = publisher;
    this.incidents = incidents;
    this.clock = clock;
  }

  @Override
  @Transactional(propagation = Propagation.REQUIRED)
  public Optional<UUID> startLiveRun(
      TenantId tenantId,
      Actor actor,
      UUID incidentId,
      long episode,
      UUID workflowVersionId,
      String contentJson,
      boolean reopen) {
    require(tenantId, actor, incidentId, workflowVersionId, contentJson);
    if (!actor.equals(WORKFLOWS)) {
      throw new IllegalArgumentException("a live run is started only by vigil-workflows");
    }
    if (episode < 1) {
      throw new IllegalArgumentException("the episode is at least 1");
    }
    RunContent content = RunContent.parse(contentJson);
    List<RunContent.Step> triggers = content.triggers();
    if (triggers.size() != 1) {
      throw new IllegalArgumentException("the content has not exactly one trigger step");
    }
    if (records.hasLiveRun(tenantId, incidentId, episode)) {
      return Optional.empty();
    }
    Instant now = Timestamps.now(clock);
    if (reopen) {
      runs.cancelIncidentRuns(tenantId, incidentId, EndReason.INCIDENT_REOPENED, now);
    } else if (!records.lockUnfinishedLiveRuns(tenantId, incidentId).isEmpty()) {
      throw new IllegalStateException("the incident has an unfinished live run");
    }
    RunContent.Step trigger = triggers.getFirst();
    RunRow run = new RunRow();
    run.tenantId = tenantId;
    run.id = Ids.newId();
    run.incidentId = incidentId;
    run.mode = RunMode.LIVE;
    run.episode = episode;
    run.workflowVersionId = workflowVersionId;
    run.content = contentJson;
    run.state = RunState.RUNNING;
    run.startedAt = now;
    StepRow step = new StepRow();
    step.id = Ids.newId();
    step.runId = run.id;
    step.stepId = new Key(trigger.stepId()).value();
    step.stepType = trigger.type();
    step.visit = 1;
    step.state = StepExecutionState.COMPLETED;
    step.startedAt = now;
    step.finishedAt = now;
    step.namedOutput = NEXT;
    step.evaluationCount = 1;
    run.currentStepExecutionId = step.id;
    run.nextStepId = content.target(step.stepId, NEXT).orElse(null);
    records.insertRun(run, now);
    records.insertStep(tenantId, step, now);
    publisher.publishEvent(new RunStarted(tenantId, run.id, incidentId, RunMode.LIVE, null));
    LOG.info("workflow run {} started for incident {} (episode {})", run.id, incidentId, episode);
    runs.stepChanged(run, step);
    if (run.nextStepId == null) {
      runs.end(run, RunState.FINISHED, EndReason.PATH_ENDED, null, now);
    } else {
      handOffs.afterCommit(tenantId, run.id);
    }
    return Optional.of(run.id);
  }

  @Override
  @Transactional(propagation = Propagation.REQUIRED)
  public UUID startTestRun(
      TenantId tenantId,
      Actor actor,
      UUID incidentId,
      UUID testReplayId,
      UUID workflowVersionId,
      UUID draftId,
      Long draftRevision,
      String contentJson,
      RoutingResult routingResult) {
    require(tenantId, actor, incidentId, testReplayId, contentJson, routingResult);
    if (!actor.equals(WORKFLOWS)) {
      throw new IllegalArgumentException("a test run is started only by vigil-workflows");
    }
    if ((workflowVersionId == null) == (draftId == null)
        || (draftId == null) != (draftRevision == null)) {
      throw new IllegalArgumentException("a test run needs either a version or a draft revision");
    }
    RunContent content = RunContent.parse(contentJson);
    List<RunContent.Step> triggers = content.triggers();
    if (triggers.size() != 1) {
      throw new IllegalArgumentException("the content has not exactly one trigger step");
    }
    Instant clockStart =
        incidents
            .incident(tenantId, incidentId)
            .map(IncidentView::stableAt)
            .orElseThrow(() -> new IllegalArgumentException("the incident has no stable_at"));
    Instant now = Timestamps.now(clock);
    RunContent.Step trigger = triggers.getFirst();
    RunRow run = new RunRow();
    run.tenantId = tenantId;
    run.id = Ids.newId();
    run.incidentId = incidentId;
    run.mode = RunMode.TEST;
    run.workflowVersionId = workflowVersionId;
    run.draftId = draftId;
    run.draftRevision = draftRevision;
    run.testReplayId = testReplayId;
    run.content = contentJson;
    run.state = RunState.RUNNING;
    run.startedAt = now;
    run.simulatedNow = clockStart.truncatedTo(ChronoUnit.MILLIS);
    run.routingResult = routingJson(routingResult);
    StepRow step = new StepRow();
    step.id = Ids.newId();
    step.runId = run.id;
    step.stepId = new Key(trigger.stepId()).value();
    step.stepType = trigger.type();
    step.visit = 1;
    step.state = StepExecutionState.COMPLETED;
    step.startedAt = now;
    step.finishedAt = now;
    step.namedOutput = NEXT;
    step.evaluationCount = 1;
    step.simulatedAt = run.simulatedNow;
    run.currentStepExecutionId = step.id;
    run.nextStepId = content.target(step.stepId, NEXT).orElse(null);
    records.insertRun(run, now);
    records.insertStep(tenantId, step, now);
    publisher.publishEvent(
        new RunStarted(tenantId, run.id, incidentId, RunMode.TEST, testReplayId));
    LOG.info("test run {} started for test replay {}", run.id, testReplayId);
    runs.stepChanged(run, step);
    if (run.nextStepId == null) {
      runs.end(run, RunState.FINISHED, EndReason.PATH_ENDED, null, now);
    } else {
      handOffs.afterCommit(tenantId, run.id);
    }
    return run.id;
  }

  /** DM-V-09 as stored in {@code routing_result}. */
  static String routingJson(RoutingResult result) {
    ObjectNode node = RunContent.JSON.createObjectNode();
    node.put("severity", result.severity() == null ? null : result.severity().key());
    node.put("owner_team_key", result.ownerTeamKey());
    ArrayNode informed = node.putArray("informed_team_keys");
    new TreeSet<>(result.informedTeamKeys()).forEach(informed::add);
    return RunContent.JSON.writeValueAsString(node);
  }

  /** The stored {@code routing_result}. */
  static RoutingResult routingResult(String json) {
    JsonNode node = RunContent.JSON.readTree(json == null ? "{}" : json);
    List<String> informed = new ArrayList<>();
    node.path("informed_team_keys").forEach(key -> informed.add(key.asString()));
    return new RoutingResult(
        Severity.fromKey(node.path("severity").asString(null)).orElse(null),
        node.path("owner_team_key").asString(null),
        List.copyOf(informed));
  }

  @Override
  public Optional<RunView> run(TenantId tenantId, UUID runId) {
    require(tenantId, runId);
    return records.run(tenantId, runId).map(RunRow::view);
  }

  @Override
  public List<RunView> runs(TenantId tenantId, UUID incidentId) {
    require(tenantId, incidentId);
    return records.runsOfIncident(tenantId, incidentId).stream().map(RunRow::view).toList();
  }

  @Override
  public List<StepExecutionView> stepExecutions(TenantId tenantId, UUID runId) {
    require(tenantId, runId);
    return records.steps(tenantId, runId).stream().map(StepRow::view).toList();
  }

  @Override
  public Map<UUID, Stage> stages(TenantId tenantId, Collection<UUID> incidentIds) {
    require(tenantId, incidentIds);
    if (incidentIds.stream().anyMatch(Objects::isNull)) {
      throw new IllegalArgumentException("an incident id is missing");
    }
    if (incidentIds.isEmpty()) {
      return Map.of();
    }
    Map<UUID, Stage> stages = new HashMap<>();
    records
        .currentStepTypes(tenantId, incidentIds)
        .forEach(
            (incidentId, stepType) -> {
              Stage stage = stage(stepType);
              if (stage != null) {
                stages.put(incidentId, stage);
              }
            });
    return Map.copyOf(stages);
  }

  /** DC-TX-01 "Stage": the stage of a running or waiting step's type, or {@code null}. */
  private static Stage stage(StepType stepType) {
    return switch (stepType) {
      case DIAGNOSTIC, AI_TASK -> Stage.INVESTIGATION;
      case APPROVAL, ACTION -> Stage.RESPONSE;
      case RECOVERY_CHECK -> Stage.RECOVERY;
      default -> null;
    };
  }

  @Override
  public List<TimerView> pendingTimers(TenantId tenantId, UUID runId) {
    require(tenantId, runId);
    return List.copyOf(records.pendingTimers(tenantId, runId));
  }

  @Override
  public boolean hasLiveRun(TenantId tenantId, UUID incidentId, long episode) {
    require(tenantId, incidentId);
    return records.hasLiveRun(tenantId, incidentId, episode);
  }

  private static void require(Object... arguments) {
    for (Object argument : arguments) {
      if (Objects.isNull(argument)) {
        throw new IllegalArgumentException("a required argument is missing");
      }
    }
  }
}
