package vigil.engine.api;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import vigil.routing.api.RoutingResult;
import vigil.shared.Actor;
import vigil.shared.TenantId;

/** Workflow runs (PM-M12). Every read filters by the tenant; every list is unmodifiable. */
public interface EngineService {

  /**
   * DM-SM07-T1: starts a live run of the incident's episode on its own copy of {@code contentJson},
   * from vigil-workflows only (DM-E50-R1); empty when the episode already has a live run. With
   * {@code reopen}, every unfinished live run of the incident is cancelled first in the same
   * transaction (DM-R-22); without it, an unfinished live run of the incident is an {@code
   * IllegalStateException}.
   */
  Optional<UUID> startLiveRun(
      TenantId tenantId,
      Actor actor,
      UUID incidentId,
      long episode,
      UUID workflowVersionId,
      String contentJson,
      boolean reopen);

  /**
   * DM-SM07-T1 (test, PM-M11-08): starts a test-mode run of the test replay on its own copy of
   * {@code contentJson}, for the version or the draft revision, with the dry-run result; from
   * vigil-workflows only ({@code IllegalArgumentException} otherwise), in the caller's transaction.
   * The simulated clock starts at the source incident's {@code stable_at} (DM-R-47).
   */
  UUID startTestRun(
      TenantId tenantId,
      Actor actor,
      UUID incidentId,
      UUID testReplayId,
      UUID workflowVersionId,
      UUID draftId,
      Long draftRevision,
      String contentJson,
      RoutingResult routingResult);

  Optional<RunView> run(TenantId tenantId, UUID runId);

  /** The incident's runs, by ascending {@code started_at}, then id. */
  List<RunView> runs(TenantId tenantId, UUID incidentId);

  /** The run's step executions, by ascending {@code started_at}, then id. */
  List<StepExecutionView> stepExecutions(TenantId tenantId, UUID runId);

  /**
   * The stage of each given incident that has one: the step type of the latest {@code running} or
   * {@code waiting} step execution of its latest live run, mapped to a stage (DC-TX-01 "Stage").
   */
  Map<UUID, Stage> stages(TenantId tenantId, Collection<UUID> incidentIds);

  /** The run's {@code pending} durable timers, by {@code due_at}, then id. */
  List<TimerView> pendingTimers(TenantId tenantId, UUID runId);

  /** Whether the incident's episode has a live run in any state. */
  boolean hasLiveRun(TenantId tenantId, UUID incidentId, long episode);
}
