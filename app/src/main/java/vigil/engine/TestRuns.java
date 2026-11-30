package vigil.engine;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import vigil.actions.api.ActionsService;
import vigil.actions.api.RegisteredActionView;
import vigil.engine.EngineRecords.RunRow;
import vigil.engine.EngineRecords.StepRow;
import vigil.engine.api.StepExecutionState;
import vigil.engine.api.StepExecutionView;
import vigil.identity.api.IdentityService;
import vigil.identity.api.TeamView;
import vigil.incidents.api.IncidentService;
import vigil.incidents.api.IncidentView;
import vigil.knowledge.api.KnowledgeService;
import vigil.knowledge.api.SimilarityResultView;
import vigil.routing.api.EscalationLevel;
import vigil.routing.api.EscalationPolicyView;
import vigil.routing.api.RoutingService;
import vigil.servicemap.api.ServiceMapService;
import vigil.shared.TenantId;

/**
 * Part (2) of a test-mode step (PM-M12-09, DM-R-48; P-36 spec Section 6.3 item 2): the context of
 * {@link TestModeSteps} from the engine's own records and the read-only requests of DM-R-48. No
 * step handler, connector, runner or AI provider is asked.
 */
@Component
class TestRuns {

  private final EngineRecords records;
  private final IncidentService incidents;
  private final KnowledgeService knowledge;
  private final ActionsService actions;
  private final ServiceMapService serviceMap;
  private final RoutingService routing;
  private final IdentityService identity;

  TestRuns(
      EngineRecords records,
      IncidentService incidents,
      KnowledgeService knowledge,
      ActionsService actions,
      ServiceMapService serviceMap,
      RoutingService routing,
      IdentityService identity) {
    this.records = records;
    this.incidents = incidents;
    this.knowledge = knowledge;
    this.actions = actions;
    this.serviceMap = serviceMap;
    this.routing = routing;
    this.identity = identity;
  }

  /** The test-mode outcome of the run's step execution. */
  TestModeSteps.Outcome compute(RunRow run, StepRow step, RunContent.Step content) {
    TenantId tenantId = run.tenantId;
    IncidentView incident = incidents.incident(tenantId, run.incidentId).orElseThrow();
    List<StepExecutionView> earlier =
        records.steps(tenantId, run.id).stream()
            .filter(row -> !row.id.equals(step.id))
            .filter(row -> row.state == StepExecutionState.COMPLETED)
            .map(StepRow::view)
            .toList();
    Optional<RunRow> first = records.firstLiveRun(tenantId, run.incidentId);
    List<StepExecutionView> stored =
        first
            .map(
                live ->
                    records.steps(tenantId, live.id).stream()
                        .filter(row -> row.state == StepExecutionState.COMPLETED)
                        .map(StepRow::view)
                        .toList())
            .orElse(List.of());
    RunContent storedContent = first.map(live -> RunContent.parse(live.content)).orElse(null);
    TestModeSteps.Context context =
        new TestModeSteps.Context(
            RunContent.parse(run.content),
            run.simulatedNow,
            incident.stableAt(),
            incident,
            Engine.routingResult(run.routingResult),
            earlier,
            stored,
            storedContent,
            new Reads(tenantId, incident.id()));
    return TestModeSteps.step(content, context);
  }

  /** The reads of DM-R-48, each made when the step needs it. */
  private final class Reads implements TestModeSteps.Reads {

    private final TenantId tenantId;
    private final UUID incidentId;
    private Map<String, String> teamNames;

    Reads(TenantId tenantId, UUID incidentId) {
      this.tenantId = tenantId;
      this.incidentId = incidentId;
    }

    @Override
    public Optional<SimilarityResultView> latestSearchResult() {
      return knowledge.latestSearchResult(tenantId, incidentId);
    }

    @Override
    public boolean actionActive(String actionKey) {
      return actions
          .registeredAction(tenantId, actionKey)
          .map(RegisteredActionView::active)
          .orElse(false);
    }

    @Override
    public Optional<String> target(String componentKey) {
      return serviceMap.target(tenantId, componentKey);
    }

    @Override
    public List<EscalationLevel> escalationLevels() {
      return routing.escalationPolicy(tenantId).map(EscalationPolicyView::levels).orElse(List.of());
    }

    @Override
    public Optional<String> teamName(String teamKey) {
      if (teamNames == null) {
        teamNames = new HashMap<>();
        for (TeamView team : identity.teams(tenantId)) {
          teamNames.put(team.teamKey().value(), team.name());
        }
      }
      return Optional.ofNullable(teamNames.get(teamKey));
    }
  }
}
