package vigil.workflows;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vigil.shared.StepCall.StepType;
import vigil.workflows.api.ParameterDisplay;
import vigil.workflows.api.RequiredWhen;
import vigil.workflows.api.StepOutput;
import vigil.workflows.api.StepParameter;
import vigil.workflows.api.StepParameterType;
import vigil.workflows.api.StepTypeDefinition;
import vigil.workflows.api.StepTypeDisplay;

class StepCatalogueTest {

  /** The table of P-41 spec Section 6.4, written out. */
  private static final List<StepTypeDefinition> EXPECTED =
      List.of(
          new StepTypeDefinition(
              StepType.TRIGGER,
              List.of(
                  parameter(
                      "event",
                      StepParameterType.ENUM,
                      true,
                      null,
                      List.of("incident_created_or_reopened"),
                      null,
                      null,
                      0)),
              List.of(new StepOutput("next", "next"))),
          new StepTypeDefinition(
              StepType.CONDITION,
              List.of(
                  parameter(
                      "branches",
                      StepParameterType.CONDITION_BRANCHES,
                      true,
                      null,
                      List.of(),
                      null,
                      null,
                      1)),
              List.of(new StepOutput("otherwise", "otherwise"))),
          new StepTypeDefinition(
              StepType.DIAGNOSTIC,
              List.of(
                  parameter(
                      "diagnostics",
                      StepParameterType.KEY_LIST,
                      true,
                      null,
                      List.of(),
                      null,
                      null,
                      1),
                  parameter(
                      "target",
                      StepParameterType.ENUM,
                      true,
                      null,
                      List.of("hypothesis_component"),
                      null,
                      null,
                      0)),
              List.of(new StepOutput("done", "done"), new StepOutput("failed", "failed"))),
          new StepTypeDefinition(
              StepType.AI_TASK,
              List.of(
                  parameter(
                      "task",
                      StepParameterType.ENUM,
                      true,
                      null,
                      List.of("SL-T-1", "SL-T-2", "SL-T-3"),
                      null,
                      null,
                      0)),
              List.of(
                  new StepOutput("done", "done"), new StepOutput("unavailable", "unavailable"))),
          new StepTypeDefinition(
              StepType.APPROVAL,
              List.of(
                  parameter(
                      "eligible_teams",
                      StepParameterType.KEY_SET,
                      true,
                      null,
                      List.of(),
                      null,
                      null,
                      1),
                  parameter(
                      "expiry",
                      StepParameterType.DURATION,
                      true,
                      null,
                      List.of(),
                      60L,
                      86_400L,
                      0)),
              List.of(
                  new StepOutput("approved", "approved"),
                  new StepOutput("rejected", "rejected"),
                  new StepOutput("expired", "expired"))),
          new StepTypeDefinition(
              StepType.ACTION,
              List.of(),
              List.of(
                  new StepOutput("succeeded", "succeeded"), new StepOutput("failed", "failed"))),
          new StepTypeDefinition(
              StepType.RECOVERY_CHECK,
              List.of(
                  parameter(
                      "max_wait",
                      StepParameterType.DURATION,
                      true,
                      null,
                      List.of(),
                      60L,
                      86_400L,
                      0)),
              List.of(
                  new StepOutput("recovered", "recovered"),
                  new StepOutput("not_recovered", "not recovered"))),
          new StepTypeDefinition(
              StepType.ESCALATION,
              List.of(
                  parameter(
                      "mode",
                      StepParameterType.ENUM,
                      true,
                      null,
                      List.of("wait_for_acknowledgement", "escalate_now"),
                      null,
                      null,
                      0),
                  parameter(
                      "timer",
                      StepParameterType.DURATION,
                      false,
                      new RequiredWhen("mode", "wait_for_acknowledgement"),
                      List.of(),
                      30L,
                      86_400L,
                      0)),
              List.of(new StepOutput("next", "next"))),
          new StepTypeDefinition(
              StepType.NOTIFICATION,
              List.of(
                  parameter(
                      "recipients",
                      StepParameterType.ENUM_SET,
                      true,
                      null,
                      List.of("owner_team", "informed_parties", "named_teams"),
                      null,
                      null,
                      1),
                  parameter(
                      "named_teams",
                      StepParameterType.KEY_SET,
                      false,
                      new RequiredWhen("recipients", "named_teams"),
                      List.of(),
                      null,
                      null,
                      0)),
              List.of(new StepOutput("sent", "sent"), new StepOutput("failed", "failed"))),
          new StepTypeDefinition(
              StepType.TICKET,
              List.of(
                  parameter(
                      "operation",
                      StepParameterType.ENUM,
                      true,
                      null,
                      List.of("create", "resolve"),
                      null,
                      null,
                      0)),
              List.of(new StepOutput("done", "done"), new StepOutput("failed", "failed"))),
          new StepTypeDefinition(
              StepType.WAIT,
              List.of(
                  parameter(
                      "mode",
                      StepParameterType.ENUM,
                      true,
                      null,
                      List.of("duration", "until_event"),
                      null,
                      null,
                      0),
                  parameter(
                      "duration",
                      StepParameterType.DURATION,
                      false,
                      new RequiredWhen("mode", "duration"),
                      List.of(),
                      1L,
                      86_400L,
                      0),
                  parameter(
                      "event",
                      StepParameterType.ENUM,
                      false,
                      new RequiredWhen("mode", "until_event"),
                      List.of("incident_acknowledged"),
                      null,
                      null,
                      0),
                  parameter(
                      "timeout",
                      StepParameterType.DURATION,
                      false,
                      new RequiredWhen("mode", "until_event"),
                      List.of(),
                      1L,
                      86_400L,
                      0)),
              List.of(
                  new StepOutput("event_received", "event received"),
                  new StepOutput("timed_out", "timed out"))));

  private static StepParameter parameter(
      String name,
      StepParameterType type,
      boolean required,
      RequiredWhen requiredWhen,
      List<String> allowedValues,
      Long min,
      Long max,
      int minItems) {
    return new StepParameter(name, type, required, requiredWhen, allowedValues, min, max, minItems);
  }

  @Test
  @DisplayName("DM-E-44 the step type catalogue is the table of DM Section 9")
  void catalogue() {
    assertThat(StepCatalogue.all()).isEqualTo(EXPECTED);
  }

  @Test
  @DisplayName("PM-M11-02 the step types in order, with their parameters and named outputs")
  void stepTypes() {
    List<StepTypeDefinition> all = StepCatalogue.all();
    assertThat(all.stream().map(StepTypeDefinition::type).toList())
        .containsExactly(StepType.values());
    for (int i = 0; i < EXPECTED.size(); i++) {
      StepTypeDefinition expected = EXPECTED.get(i);
      StepTypeDefinition actual = all.get(i);
      assertThat(actual.parameters()).as(expected.type().key()).isEqualTo(expected.parameters());
      assertThat(actual.outputs()).as(expected.type().key()).isEqualTo(expected.outputs());
    }
    assertThat(new Workflows(null).stepTypes()).isSameAs(all);
  }

  @Test
  @DisplayName(
      "DC-TX-05 the display names of step types, parameters, allowed values and Condition fields")
  void displayNames() {
    List<String> lines = new java.util.ArrayList<>();
    for (StepTypeDisplay type : StepCatalogue.display()) {
      lines.add(type.type().key() + " " + type.displayName());
      for (ParameterDisplay parameter : type.parameters()) {
        lines.add("  " + parameter.name() + " " + parameter.displayName());
        parameter
            .allowedValues()
            .forEach(value -> lines.add("    " + value.value() + " " + value.displayText()));
      }
    }
    assertThat(lines)
        .containsExactly(
            "trigger Trigger",
            "  event Event",
            "    incident_created_or_reopened Incident created or reopened",
            "condition Condition",
            "  branches Branches",
            "diagnostic Diagnostic",
            "  diagnostics Diagnostics",
            "  target Target",
            "    hypothesis_component Hypothesis component's server",
            "ai_task AI task",
            "  task Task",
            "    SL-T-1 Incident investigation",
            "    SL-T-2 Incident summary",
            "    SL-T-3 Similar-incident search",
            "approval Approval",
            "  eligible_teams Eligible teams",
            "  expiry Expiry",
            "action Action",
            "recovery_check Recovery check",
            "  max_wait Maximum wait",
            "escalation Escalation",
            "  mode Mode",
            "    wait_for_acknowledgement Wait for acknowledgement",
            "    escalate_now Escalate now",
            "  timer Timer",
            "notification Notification",
            "  recipients Recipients",
            "    owner_team Owner team",
            "    informed_parties Informed teams",
            "    named_teams Named teams",
            "  named_teams Named teams",
            "ticket Ticket",
            "  operation Operation",
            "    create Create",
            "    resolve Resolve",
            "wait Wait",
            "  mode Mode",
            "    duration For a duration",
            "    until_event Until an event",
            "  duration Duration",
            "  event Event",
            "    incident_acknowledged Incident acknowledged",
            "  timeout Timeout");
    assertThat(new Workflows(null).stepTypeDisplays()).isSameAs(StepCatalogue.display());
    assertThat(WorkflowPartCheck.FIELDS.keySet()).hasSize(16);
    assertThat(
            List.of(
                    "severity",
                    "owner_team",
                    "informed_teams",
                    "hypothesis_component",
                    "hypothesis_component_kind",
                    "hypothesis_criticality",
                    "affected_services",
                    "affected_service_count",
                    "highest_service_criticality",
                    "alert_count",
                    "alert_types",
                    "alert_sources",
                    "acknowledged",
                    "escalation_level",
                    "ai_investigation_available",
                    "reopen_count")
                .stream()
                .map(field -> field + " " + StepCatalogue.fieldName(field))
                .toList())
        .containsExactly(
            "severity Severity",
            "owner_team Owner team",
            "informed_teams Informed teams",
            "hypothesis_component Hypothesis component",
            "hypothesis_component_kind Hypothesis component kind",
            "hypothesis_criticality Hypothesis criticality",
            "affected_services Affected services",
            "affected_service_count Number of affected services",
            "highest_service_criticality Highest service criticality",
            "alert_count Number of alerts",
            "alert_types Alert types",
            "alert_sources Alert sources",
            "acknowledged Acknowledged",
            "escalation_level Escalation level",
            "ai_investigation_available AI investigation available",
            "reopen_count Times reopened");
  }
}
