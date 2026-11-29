package vigil.workflows;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import vigil.shared.StepCall.StepType;
import vigil.workflows.api.ParameterDisplay;
import vigil.workflows.api.RequiredWhen;
import vigil.workflows.api.StepOutput;
import vigil.workflows.api.StepParameter;
import vigil.workflows.api.StepParameterType;
import vigil.workflows.api.StepTypeDefinition;
import vigil.workflows.api.StepTypeDisplay;
import vigil.workflows.api.ValueText;

/** The step type catalogue (DM-E-44, DM Section 9, PM-M11-02; P-41 spec Section 6.4). */
final class StepCatalogue {

  private static final long DAY = 86_400;

  private static final List<StepTypeDefinition> ALL =
      List.of(
          type(
              StepType.TRIGGER,
              List.of(enumeration("event", true, null, "incident_created_or_reopened")),
              output("next", "next")),
          type(
              StepType.CONDITION,
              List.of(
                  new StepParameter(
                      "branches",
                      StepParameterType.CONDITION_BRANCHES,
                      true,
                      null,
                      List.of(),
                      null,
                      null,
                      1)),
              output("otherwise", "otherwise")),
          type(
              StepType.DIAGNOSTIC,
              List.of(
                  keys("diagnostics", StepParameterType.KEY_LIST, true, null, 1),
                  enumeration("target", true, null, "hypothesis_component")),
              output("done", "done"),
              output("failed", "failed")),
          type(
              StepType.AI_TASK,
              List.of(enumeration("task", true, null, "SL-T-1", "SL-T-2", "SL-T-3")),
              output("done", "done"),
              output("unavailable", "unavailable")),
          type(
              StepType.APPROVAL,
              List.of(
                  keys("eligible_teams", StepParameterType.KEY_SET, true, null, 1),
                  duration("expiry", true, null, 60)),
              output("approved", "approved"),
              output("rejected", "rejected"),
              output("expired", "expired")),
          type(
              StepType.ACTION,
              List.of(),
              output("succeeded", "succeeded"),
              output("failed", "failed")),
          type(
              StepType.RECOVERY_CHECK,
              List.of(duration("max_wait", true, null, 60)),
              output("recovered", "recovered"),
              output("not_recovered", "not recovered")),
          type(
              StepType.ESCALATION,
              List.of(
                  enumeration("mode", true, null, "wait_for_acknowledgement", "escalate_now"),
                  duration(
                      "timer", false, new RequiredWhen("mode", "wait_for_acknowledgement"), 30)),
              output("next", "next")),
          type(
              StepType.NOTIFICATION,
              List.of(
                  new StepParameter(
                      "recipients",
                      StepParameterType.ENUM_SET,
                      true,
                      null,
                      List.of("owner_team", "informed_parties", "named_teams"),
                      null,
                      null,
                      1),
                  keys(
                      "named_teams",
                      StepParameterType.KEY_SET,
                      false,
                      new RequiredWhen("recipients", "named_teams"),
                      0)),
              output("sent", "sent"),
              output("failed", "failed")),
          type(
              StepType.TICKET,
              List.of(enumeration("operation", true, null, "create", "resolve")),
              output("done", "done"),
              output("failed", "failed")),
          type(
              StepType.WAIT,
              List.of(
                  enumeration("mode", true, null, "duration", "until_event"),
                  duration("duration", false, new RequiredWhen("mode", "duration"), 1),
                  enumeration(
                      "event",
                      false,
                      new RequiredWhen("mode", "until_event"),
                      "incident_acknowledged"),
                  duration("timeout", false, new RequiredWhen("mode", "until_event"), 1)),
              output("event_received", "event received"),
              output("timed_out", "timed out")));

  /** The step type display names (DC-TX-05), in catalogue order. */
  private static final Map<StepType, String> TYPE_NAMES =
      new EnumMap<>(
          Map.ofEntries(
              Map.entry(StepType.TRIGGER, "Trigger"),
              Map.entry(StepType.CONDITION, "Condition"),
              Map.entry(StepType.DIAGNOSTIC, "Diagnostic"),
              Map.entry(StepType.AI_TASK, "AI task"),
              Map.entry(StepType.APPROVAL, "Approval"),
              Map.entry(StepType.ACTION, "Action"),
              Map.entry(StepType.RECOVERY_CHECK, "Recovery check"),
              Map.entry(StepType.ESCALATION, "Escalation"),
              Map.entry(StepType.NOTIFICATION, "Notification"),
              Map.entry(StepType.TICKET, "Ticket"),
              Map.entry(StepType.WAIT, "Wait")));

  /** The parameter display names (DC-TX-05); the same name has the same display name. */
  private static final Map<String, String> PARAMETER_NAMES =
      Map.ofEntries(
          Map.entry("event", "Event"),
          Map.entry("branches", "Branches"),
          Map.entry("diagnostics", "Diagnostics"),
          Map.entry("target", "Target"),
          Map.entry("task", "Task"),
          Map.entry("eligible_teams", "Eligible teams"),
          Map.entry("expiry", "Expiry"),
          Map.entry("max_wait", "Maximum wait"),
          Map.entry("mode", "Mode"),
          Map.entry("timer", "Timer"),
          Map.entry("recipients", "Recipients"),
          Map.entry("named_teams", "Named teams"),
          Map.entry("operation", "Operation"),
          Map.entry("duration", "Duration"),
          Map.entry("timeout", "Timeout"));

  /** The display texts of the allowed values (DC-TX-05, DC-TX-01 "AI task"). */
  private static final Map<String, String> VALUE_TEXTS =
      Map.ofEntries(
          Map.entry("incident_created_or_reopened", "Incident created or reopened"),
          Map.entry("hypothesis_component", "Hypothesis component's server"),
          Map.entry("SL-T-1", "Incident investigation"),
          Map.entry("SL-T-2", "Incident summary"),
          Map.entry("SL-T-3", "Similar-incident search"),
          Map.entry("wait_for_acknowledgement", "Wait for acknowledgement"),
          Map.entry("escalate_now", "Escalate now"),
          Map.entry("owner_team", "Owner team"),
          Map.entry("informed_parties", "Informed teams"),
          Map.entry("named_teams", "Named teams"),
          Map.entry("create", "Create"),
          Map.entry("resolve", "Resolve"),
          Map.entry("duration", "For a duration"),
          Map.entry("until_event", "Until an event"),
          Map.entry("incident_acknowledged", "Incident acknowledged"));

  /** The Condition field display names (DC-TX-06, complete list). */
  private static final Map<String, String> FIELD_NAMES =
      Map.ofEntries(
          Map.entry("severity", "Severity"),
          Map.entry("owner_team", "Owner team"),
          Map.entry("informed_teams", "Informed teams"),
          Map.entry("hypothesis_component", "Hypothesis component"),
          Map.entry("hypothesis_component_kind", "Hypothesis component kind"),
          Map.entry("hypothesis_criticality", "Hypothesis criticality"),
          Map.entry("affected_services", "Affected services"),
          Map.entry("affected_service_count", "Number of affected services"),
          Map.entry("highest_service_criticality", "Highest service criticality"),
          Map.entry("alert_count", "Number of alerts"),
          Map.entry("alert_types", "Alert types"),
          Map.entry("alert_sources", "Alert sources"),
          Map.entry("acknowledged", "Acknowledged"),
          Map.entry("escalation_level", "Escalation level"),
          Map.entry("ai_investigation_available", "AI investigation available"),
          Map.entry("reopen_count", "Times reopened"));

  private static final List<StepTypeDisplay> DISPLAY =
      ALL.stream()
          .map(
              definition ->
                  new StepTypeDisplay(
                      definition.type(),
                      displayName(definition.type()),
                      definition.parameters().stream()
                          .map(
                              parameter ->
                                  new ParameterDisplay(
                                      parameter.name(),
                                      parameterName(parameter.name()),
                                      parameter.allowedValues().stream()
                                          .map(value -> new ValueText(value, valueText(value)))
                                          .toList()))
                          .toList()))
          .toList();

  private StepCatalogue() {}

  /** The display names of every step type, in catalogue order (DC-TX-05). */
  static List<StepTypeDisplay> display() {
    return DISPLAY;
  }

  static String displayName(StepType type) {
    return TYPE_NAMES.get(type);
  }

  /** The display name of a catalogue parameter name. */
  static String parameterName(String name) {
    return PARAMETER_NAMES.get(name);
  }

  /** The display text of an allowed value; the value itself when it has none. */
  static String valueText(String value) {
    return VALUE_TEXTS.getOrDefault(value, value);
  }

  /** The display name of a Condition field (DC-TX-06). */
  static String fieldName(String field) {
    return FIELD_NAMES.get(field);
  }

  static List<StepTypeDefinition> all() {
    return ALL;
  }

  /** The step type with this key ({@code trigger}, …); empty for any other value. */
  static Optional<StepTypeDefinition> ofKey(String key) {
    return ALL.stream().filter(definition -> definition.type().key().equals(key)).findFirst();
  }

  private static StepTypeDefinition type(
      StepType type, List<StepParameter> parameters, StepOutput... outputs) {
    return new StepTypeDefinition(type, parameters, List.of(outputs));
  }

  private static StepOutput output(String key, String displayText) {
    return new StepOutput(key, displayText);
  }

  private static StepParameter enumeration(
      String name, boolean required, RequiredWhen requiredWhen, String... allowed) {
    return new StepParameter(
        name, StepParameterType.ENUM, required, requiredWhen, List.of(allowed), null, null, 0);
  }

  private static StepParameter keys(
      String name,
      StepParameterType type,
      boolean required,
      RequiredWhen requiredWhen,
      int minItems) {
    return new StepParameter(name, type, required, requiredWhen, List.of(), null, null, minItems);
  }

  private static StepParameter duration(
      String name, boolean required, RequiredWhen requiredWhen, long min) {
    return new StepParameter(
        name, StepParameterType.DURATION, required, requiredWhen, List.of(), min, DAY, 0);
  }
}
