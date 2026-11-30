package vigil.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vigil.engine.api.StepExecutionState;
import vigil.engine.api.StepExecutionView;
import vigil.incidents.api.AffectedServiceCopy;
import vigil.incidents.api.AiStatus;
import vigil.incidents.api.HypothesisCopy;
import vigil.incidents.api.IncidentState;
import vigil.incidents.api.IncidentView;
import vigil.incidents.api.Severity;
import vigil.knowledge.api.SearchOutcome;
import vigil.knowledge.api.SimilarityResultView;
import vigil.routing.api.EscalationLevel;
import vigil.routing.api.RoutingResult;
import vigil.shared.Completed.ResultRef;
import vigil.shared.Ids;
import vigil.shared.StepCall.StepType;

/** The test-mode steps of P-36 spec Section 6.3 item 4, computed without a database. */
class TestModeStepsTest {

  private static final Instant STABLE = Instant.parse("2026-11-30T10:00:00Z");
  private static final RoutingResult ROUTING =
      new RoutingResult(Severity.P1, "db-ops", List.of("customer-care", "vas-service-owners"));
  private static final Map<String, String> TEAMS =
      Map.of(
          "customer-care", "Customer Care",
          "db-ops", "Database Operations",
          "noc-l1", "NOC L1",
          "vas-service-owners", "VAS Service Owners",
          "noc-shift-lead", "NOC Shift Lead",
          "noc-management", "NOC Management");

  /** One step of every kind the tests use; the Action step reaches a Recovery check. */
  private static final RunContent CONTENT =
      RunContent.parse(
          """
          {"steps": [
            {"step_id": "trigger", "type": "trigger", "label": "T", "parameters": {}},
            {"step_id": "cond", "type": "condition", "label": "C", "parameters": {"branches": [
              {"label": "p1", "comparisons": [{"field": "severity", "operator": "equals", "value": "P1"}]}]}},
            {"step_id": "cond-ack", "type": "condition", "label": "C", "parameters": {"branches": [
              {"label": "acked", "comparisons": [{"field": "acknowledged", "operator": "is", "value": true}]}]}},
            {"step_id": "cond-level", "type": "condition", "label": "C", "parameters": {"branches": [
              {"label": "level1", "comparisons": [{"field": "escalation_level", "operator": "equals", "value": 1}]}]}},
            {"step_id": "cond-team", "type": "condition", "label": "C", "parameters": {"branches": [
              {"label": "cc", "comparisons": [{"field": "informed_teams", "operator": "contains", "value": "customer-care"},
                                               {"field": "owner_team", "operator": "equals", "value": "db-ops"}]}]}},
            {"step_id": "diag", "type": "diagnostic", "label": "D", "parameters": {}},
            {"step_id": "ai1", "type": "ai_task", "label": "A", "parameters": {"task": "SL-T-1"}},
            {"step_id": "ai2", "type": "ai_task", "label": "A", "parameters": {"task": "SL-T-2"}},
            {"step_id": "ai3", "type": "ai_task", "label": "A", "parameters": {"task": "SL-T-3"}},
            {"step_id": "approve", "type": "approval", "label": "P", "parameters": {"eligible_teams": ["db-ops"], "expiry": 900}},
            {"step_id": "approve-2", "type": "approval", "label": "P", "parameters": {"eligible_teams": ["db-ops", "noc-l1"], "expiry": 900}},
            {"step_id": "action", "type": "action", "label": "X", "parameters": {}},
            {"step_id": "recover", "type": "recovery_check", "label": "R", "parameters": {"max_wait": 300}},
            {"step_id": "esc-now", "type": "escalation", "label": "E", "parameters": {"mode": "escalate_now"}},
            {"step_id": "esc-wait", "type": "escalation", "label": "E", "parameters": {"mode": "wait_for_acknowledgement", "timer": 120}},
            {"step_id": "notify", "type": "notification", "label": "N", "parameters": {"recipients": ["owner_team", "informed_parties", "named_teams"], "named_teams": ["noc-l1"]}},
            {"step_id": "ticket", "type": "ticket", "label": "K", "parameters": {"operation": "create"}},
            {"step_id": "wait-d", "type": "wait", "label": "W", "parameters": {"mode": "duration", "duration": 3600}},
            {"step_id": "wait-e", "type": "wait", "label": "W", "parameters": {"mode": "until_event", "timeout": 600}}
          ],
          "connections": [
            {"from_step_id": "action", "from_output": "succeeded", "to_step_id": "recover"},
            {"from_step_id": "action", "from_output": "failed", "to_step_id": "recover"}
          ]}
          """);

  /** The stored-results content: the live run's AI tasks by step id. */
  private static final RunContent LIVE =
      RunContent.parse(
          """
          {"steps": [
            {"step_id": "s-investigate", "type": "ai_task", "parameters": {"task": "SL-T-1"}},
            {"step_id": "s-summarise", "type": "ai_task", "parameters": {"task": "SL-T-2"}},
            {"step_id": "s-similar", "type": "ai_task", "parameters": {"task": "SL-T-3"}}
          ], "connections": []}
          """);

  /** The reads of DM-R-48, set per test. */
  private static final class Reads implements TestModeSteps.Reads {
    SearchOutcome outcome = SearchOutcome.MATCH;
    String fixAction = "purge-archived-txlogs";
    boolean active = true;
    String target = "lab-db-01";
    boolean searched = true;

    @Override
    public Optional<SimilarityResultView> latestSearchResult() {
      if (!searched) {
        return Optional.empty();
      }
      return Optional.of(
          new SimilarityResultView(
              Ids.newId(),
              Ids.newId(),
              Ids.newId(),
              "text",
              "local",
              outcome,
              "PI-1001",
              BigDecimal.ONE,
              5L,
              fixAction,
              BigDecimal.ONE,
              STABLE));
    }

    @Override
    public boolean actionActive(String actionKey) {
      return active && "purge-archived-txlogs".equals(actionKey);
    }

    @Override
    public Optional<String> target(String componentKey) {
      return Optional.ofNullable(target);
    }

    @Override
    public List<EscalationLevel> escalationLevels() {
      return List.of(
          new EscalationLevel(2, List.of("noc-management")),
          new EscalationLevel(1, List.of("noc-shift-lead")));
    }

    @Override
    public Optional<String> teamName(String teamKey) {
      return Optional.ofNullable(TEAMS.get(teamKey));
    }
  }

  private static IncidentView incident(Instant acknowledgedAt, String hypothesis) {
    return new IncidentView(
        Ids.newId(),
        1,
        1L,
        "Storm",
        IncidentState.RESOLVED,
        STABLE,
        STABLE,
        STABLE,
        STABLE,
        126,
        List.of("disk_full"),
        List.of("zabbix"),
        hypothesis,
        hypothesis == null
            ? null
            : new HypothesisCopy(1, hypothesis, "Subscriber DB server", "server", "critical"),
        null,
        List.of(
            new AffectedServiceCopy(
                "svc-balance-check", "Balance check", "critical", List.of("srv-db-01"))),
        Severity.P2,
        "noc-l1",
        List.of(),
        null,
        true,
        2,
        acknowledgedAt,
        acknowledgedAt == null ? null : Ids.newId(),
        AiStatus.AVAILABLE,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        0,
        STABLE,
        STABLE);
  }

  private static StepExecutionView execution(
      StepType type,
      String stepId,
      Instant start,
      Instant end,
      String output,
      String stepState,
      String refusal) {
    return new StepExecutionView(
        Ids.newId(),
        UUID.randomUUID(),
        stepId,
        type,
        1,
        StepExecutionState.COMPLETED,
        start,
        end,
        output,
        new ResultRef("vigil-test", "Result", Ids.newId()),
        null,
        null,
        stepState,
        1,
        refusal,
        null,
        0,
        null);
  }

  /** A context at {@code now} with the earlier test steps and the stored live steps. */
  private static TestModeSteps.Context context(
      Instant now,
      IncidentView incident,
      List<StepExecutionView> earlier,
      List<StepExecutionView> stored,
      Reads reads) {
    return new TestModeSteps.Context(
        CONTENT, now, STABLE, incident, ROUTING, earlier, stored, LIVE, reads);
  }

  private static TestModeSteps.Outcome step(String stepId, TestModeSteps.Context context) {
    return TestModeSteps.step(CONTENT.step(stepId).orElseThrow(), context);
  }

  private static TestModeSteps.Outcome step(String stepId) {
    return step(
        stepId, context(STABLE, incident(null, "srv-db-01"), List.of(), List.of(), new Reads()));
  }

  /** The stored executions of a storm run, each lasting {@code i + 1} s, in order. */
  private static List<StepExecutionView> storedRun() {
    List<StepExecutionView> stored = new ArrayList<>();
    String[][] steps = {
      {"diagnostic", "s-diagnose", "done"},
      {"ai_task", "s-investigate", "done"},
      {"ai_task", "s-summarise", "unavailable"},
      {"ai_task", "s-similar", "done"},
      {"action", "s-action", "succeeded"},
      {"recovery_check", "s-recover", "recovered"},
      {"diagnostic", "s-diagnose", "failed"}
    };
    for (int i = 0; i < steps.length; i++) {
      Instant start = STABLE.plusSeconds(100L * i);
      stored.add(
          execution(
              RunContent.type(steps[i][0]),
              steps[i][1],
              start,
              start.plusSeconds(i + 1),
              steps[i][2],
              null,
              null));
    }
    return stored;
  }

  private static StepExecutionView approval(String stepState) {
    return execution(StepType.APPROVAL, "approve", STABLE, STABLE, "approved", stepState, null);
  }

  @Test
  @DisplayName("DM-R-49 each step type's output in test mode")
  void outputs() {
    assertThat(step("trigger").namedOutput()).isEqualTo("next");
    assertThat(step("cond").namedOutput()).isEqualTo("p1");
    assertThat(step("ticket").namedOutput()).isEqualTo("done");
    assertThat(step("notify").namedOutput()).isEqualTo("sent");
    // Without stored results.
    assertThat(step("diag").namedOutput()).isEqualTo("failed");
    assertThat(step("ai1").namedOutput()).isEqualTo("unavailable");
    assertThat(step("ai2").namedOutput()).isEqualTo("done");
    assertThat(step("ai3").namedOutput()).isEqualTo("unavailable");
    assertThat(step("recover").namedOutput()).isEqualTo("not_recovered");
    // With stored results: the first unused of the type (and task), its output and reference.
    List<StepExecutionView> stored = storedRun();
    Reads reads = new Reads();
    IncidentView incident = incident(null, "srv-db-01");
    TestModeSteps.Outcome diag = step("diag", context(STABLE, incident, List.of(), stored, reads));
    assertThat(diag.namedOutput()).isEqualTo("done");
    assertThat(diag.resultRef()).isEqualTo(stored.get(0).resultRef());
    assertThat(diag.stepState())
        .isEqualTo("{\"stored_step_execution_id\":\"" + stored.get(0).id() + "\"}");
    StepExecutionView used =
        execution(StepType.DIAGNOSTIC, "diag", STABLE, STABLE, "done", diag.stepState(), null);
    assertThat(step("diag", context(STABLE, incident, List.of(used), stored, reads)).namedOutput())
        .isEqualTo("failed");
    assertThat(step("ai2", context(STABLE, incident, List.of(), stored, reads)).namedOutput())
        .isEqualTo("unavailable");
    assertThat(step("ai3", context(STABLE, incident, List.of(), stored, reads)).stepState())
        .contains(stored.get(3).id().toString());
    assertThat(step("recover", context(STABLE, incident, List.of(), stored, reads)).namedOutput())
        .isEqualTo("recovered");
    // Approval: with and without a simulated proposal, which the first one keeps.
    TestModeSteps.Outcome first = step("approve");
    assertThat(first.namedOutput()).isEqualTo("approved");
    assertThat(first.stepState()).isEqualTo("{\"simulated_proposal\":true}");
    Reads noMatch = new Reads();
    noMatch.outcome = SearchOutcome.NO_MATCH;
    TestModeSteps.Outcome rejected =
        step("approve", context(STABLE, incident, List.of(), List.of(), noMatch));
    assertThat(rejected.namedOutput()).isEqualTo("rejected");
    assertThat(rejected.stepState()).isEqualTo("{\"simulated_proposal\":false}");
    assertThat(
            step(
                    "approve-2",
                    context(
                        STABLE,
                        incident,
                        List.of(approval("{\"simulated_proposal\":false}")),
                        List.of(),
                        new Reads()))
                .namedOutput())
        .isEqualTo("rejected");
    // DM-R-29's other no-proposal cases.
    for (Reads none : noProposalReads()) {
      assertThat(
              TestModeSteps.simulatedProposal(
                  context(STABLE, incident, List.of(), List.of(), none)))
          .isFalse();
    }
    assertThat(
            TestModeSteps.simulatedProposal(
                context(STABLE, incident(null, null), List.of(), List.of(), new Reads())))
        .isFalse();
    // Action: refused without a proposal or approval; the stored result after an approval.
    TestModeSteps.Outcome noProposal = step("action");
    assertThat(noProposal.namedOutput()).isEqualTo("failed");
    assertThat(noProposal.refusalReason()).isEqualTo(ActionGuard.NO_PROPOSAL);
    List<StepExecutionView> approved = List.of(approval("{\"simulated_proposal\":true}"));
    TestModeSteps.Outcome action =
        step("action", context(STABLE, incident, approved, stored, reads));
    assertThat(action.namedOutput()).isEqualTo("succeeded");
    assertThat(action.refusalReason()).isNull();
    assertThat(step("action", context(STABLE, incident, approved, List.of(), reads)).namedOutput())
        .isEqualTo("failed");
    // A second Action after the first ran needs a new approval.
    List<StepExecutionView> ran = new ArrayList<>(approved);
    ran.add(
        execution(
            StepType.ACTION,
            "action",
            STABLE.plusSeconds(1),
            STABLE.plusSeconds(2),
            "succeeded",
            null,
            null));
    assertThat(step("action", context(STABLE, incident, ran, stored, reads)).refusalReason())
        .isEqualTo(ActionGuard.NO_APPROVAL);
    // Escalation and Wait.
    assertThat(step("esc-now").namedOutput()).isEqualTo("next");
    assertThat(step("esc-now").stepState()).isEqualTo("{\"simulated_level\":1}");
    assertThat(step("esc-wait").namedOutput()).isEqualTo("next");
    assertThat(step("esc-wait").stepState()).isEqualTo("{\"simulated_level\":2}");
    assertThat(step("wait-d").namedOutput()).isEqualTo("timed_out");
    assertThat(step("wait-e").namedOutput()).isEqualTo("timed_out");
    IncidentView acknowledged = incident(STABLE.plusSeconds(200), "srv-db-01");
    assertThat(
            step("wait-e", context(STABLE, acknowledged, List.of(), List.of(), reads))
                .namedOutput())
        .isEqualTo("event_received");
  }

  private static List<Reads> noProposalReads() {
    Reads none = new Reads();
    none.searched = false;
    Reads noFix = new Reads();
    noFix.fixAction = null;
    Reads inactive = new Reads();
    inactive.active = false;
    Reads noTarget = new Reads();
    noTarget.target = null;
    return List.of(none, noFix, inactive, noTarget);
  }

  @Test
  @DisplayName("DC-TX-09 every test replay note")
  void notes() {
    IncidentView incident = incident(null, "srv-db-01");
    Reads reads = new Reads();
    List<StepExecutionView> stored = storedRun();
    // Trigger, Condition: no note.
    assertThat(step("trigger").note()).isNull();
    assertThat(step("cond").note()).isNull();
    // Stored results and none.
    assertThat(step("diag", context(STABLE, incident, List.of(), stored, reads)).note())
        .isEqualTo("Stored result of the original run.");
    assertThat(step("diag").note()).isEqualTo("No stored result.");
    // Approval.
    Reads noMatch = new Reads();
    noMatch.outcome = SearchOutcome.NO_MATCH;
    assertThat(step("approve", context(STABLE, incident, List.of(), List.of(), noMatch)).note())
        .isEqualTo("No action would be proposed.");
    assertThat(step("approve").note())
        .isEqualTo("Simulated approval. Eligible: Database Operations.");
    assertThat(
            step(
                    "approve-2",
                    context(
                        STABLE,
                        incident,
                        List.of(approval("{\"simulated_proposal\":true}")),
                        List.of(),
                        reads))
                .note())
        .isEqualTo(
            "Simulated approval. Eligible: Database Operations, NOC L1. The approver must differ"
                + " from the approvers of earlier Approval steps.");
    // Action refused by the guard.
    assertThat(step("action").note()).isEqualTo("Refused: no action proposal in this run.");
    // Escalation.
    assertThat(
            step(
                    "esc-wait",
                    context(
                        STABLE.plusSeconds(10),
                        incident(STABLE.plusSeconds(5), "c"),
                        List.of(),
                        List.of(),
                        reads))
                .note())
        .isEqualTo("Already acknowledged; no escalation.");
    assertThat(step("esc-wait").note())
        .isEqualTo(
            "Simulated escalation to level 1: NOC Shift Lead (not acknowledged within 120 s)."
                + " Simulated escalation to level 2: NOC Management (not acknowledged within"
                + " 120 s).");
    assertThat(
            step(
                    "esc-wait",
                    context(
                        STABLE,
                        incident(STABLE.plusMillis(200_900), "c"),
                        List.of(),
                        List.of(),
                        reads))
                .note())
        .isEqualTo(
            "Simulated escalation to level 1: NOC Shift Lead (not acknowledged within 120 s)."
                + " Acknowledged at +3:20.");
    assertThat(step("esc-now").note())
        .isEqualTo("Simulated escalation to level 1: NOC Shift Lead.");
    // Notification: the demo note.
    assertThat(step("notify").note())
        .isEqualTo(
            "Simulated: would notify Customer Care, Database Operations, NOC L1, VAS Service"
                + " Owners.");
    // Ticket.
    assertThat(step("ticket").note()).isEqualTo("Simulated: no ticket change.");
    // Wait: the three notes.
    assertThat(step("wait-d").note()).isEqualTo("Simulated wait of 3,600 s.");
    assertThat(
            step(
                    "wait-e",
                    context(
                        STABLE, incident(STABLE.plusSeconds(75), "c"), List.of(), List.of(), reads))
                .note())
        .isEqualTo("Acknowledged at +1:15.");
    assertThat(step("wait-e").note()).isEqualTo("Timed out after 600 s.");
    // Team names in key order; a team without a record by its key; cut to 300 characters.
    assertThat(
            TestModeSteps.teamNames(
                List.of("zz-unknown", "db-ops"),
                context(STABLE, incident, List.of(), List.of(), reads)))
        .isEqualTo("Database Operations, zz-unknown");
    assertThat(TestModeSteps.cut("x".repeat(400))).hasSize(300);
  }

  @Test
  @DisplayName(
      "DM-R-47 the simulated clock moves by stored durations, timers and waits only, never backwards")
  void clock() {
    IncidentView incident = incident(null, "srv-db-01");
    Reads reads = new Reads();
    List<StepExecutionView> stored = storedRun();
    Instant t = STABLE.plusSeconds(30);
    // Stored results: their real durations (the second Diagnostic lasted 7 s).
    assertThat(step("diag", context(t, incident, List.of(), stored, reads)).endsAt())
        .isEqualTo(t.plusSeconds(1));
    assertThat(step("recover", context(t, incident, List.of(), stored, reads)).endsAt())
        .isEqualTo(t.plusSeconds(6));
    // Every other step and a step without a stored result: 0.
    for (String id :
        List.of(
            "trigger", "cond", "diag", "ai1", "approve", "action", "notify", "ticket", "esc-now")) {
      assertThat(step(id, context(t, incident, List.of(), List.of(), reads)).endsAt())
          .as(id)
          .isEqualTo(t);
    }
    // Escalation timers: two levels of 120 s without an acknowledgement.
    assertThat(step("esc-wait", context(t, incident, List.of(), List.of(), reads)).endsAt())
        .isEqualTo(t.plusSeconds(240));
    // An acknowledgement within the second timer ends the wait at it.
    Instant ack = t.plusSeconds(200);
    assertThat(
            step("esc-wait", context(t, incident(ack, "c"), List.of(), List.of(), reads)).endsAt())
        .isEqualTo(ack);
    // Already acknowledged: no move, never backwards.
    assertThat(
            step("esc-wait", context(t, incident(STABLE, "c"), List.of(), List.of(), reads))
                .endsAt())
        .isEqualTo(t);
    assertThat(
            step("wait-e", context(t, incident(STABLE, "c"), List.of(), List.of(), reads)).endsAt())
        .isEqualTo(t);
    // Waits.
    assertThat(step("wait-d", context(t, incident, List.of(), List.of(), reads)).endsAt())
        .isEqualTo(t.plusSeconds(3600));
    assertThat(step("wait-e", context(t, incident, List.of(), List.of(), reads)).endsAt())
        .isEqualTo(t.plusSeconds(600));
    assertThat(step("wait-e", context(t, incident(ack, "c"), List.of(), List.of(), reads)).endsAt())
        .isEqualTo(ack);
    // At the last level, a wait step leaves at once without a note.
    StepExecutionView atLast =
        execution(StepType.ESCALATION, "esc-now", t, t, "next", "{\"simulated_level\":2}", null);
    TestModeSteps.Outcome none =
        step("esc-wait", context(t, incident, List.of(atLast), List.of(), reads));
    assertThat(none.endsAt()).isEqualTo(t);
    assertThat(none.note()).isNull();
    assertThat(step("esc-now", context(t, incident, List.of(atLast), List.of(), reads)).note())
        .isEqualTo("Simulated escalation to level 2: NOC Management.");
  }

  @Test
  @DisplayName(
      "DM-R-46 Condition reads the dry-run result, the simulated acknowledgement and level")
  void condition() {
    Reads reads = new Reads();
    IncidentView incident = incident(STABLE.plusSeconds(100), "srv-db-01");
    // Severity, owner team and informed teams of the dry run, not of the incident (P2, noc-l1).
    assertThat(step("cond", context(STABLE, incident, List.of(), List.of(), reads)).namedOutput())
        .isEqualTo("p1");
    assertThat(
            step("cond-team", context(STABLE, incident, List.of(), List.of(), reads)).namedOutput())
        .isEqualTo("cc");
    // Acknowledged exactly when the simulated clock reached acknowledged_at.
    assertThat(
            step("cond-ack", context(STABLE.plusSeconds(99), incident, List.of(), List.of(), reads))
                .namedOutput())
        .isEqualTo("otherwise");
    assertThat(
            step(
                    "cond-ack",
                    context(STABLE.plusSeconds(100), incident, List.of(), List.of(), reads))
                .namedOutput())
        .isEqualTo("acked");
    // The simulated level: 0 at the start (the incident's own level is 2), then the latest.
    assertThat(
            step("cond-level", context(STABLE, incident, List.of(), List.of(), reads))
                .namedOutput())
        .isEqualTo("otherwise");
    StepExecutionView escalated =
        execution(
            StepType.ESCALATION,
            "esc-now",
            STABLE,
            STABLE,
            "next",
            "{\"simulated_level\":1}",
            null);
    assertThat(
            step("cond-level", context(STABLE, incident, List.of(escalated), List.of(), reads))
                .namedOutput())
        .isEqualTo("level1");
  }
}
