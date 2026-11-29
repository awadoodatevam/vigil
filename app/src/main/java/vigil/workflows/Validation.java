package vigil.workflows;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import tools.jackson.databind.JsonNode;
import vigil.shared.StepCall.StepType;
import vigil.workflows.WorkflowPartCheck.Field;
import vigil.workflows.api.StepParameter;
import vigil.workflows.api.StepTypeDefinition;

/**
 * The validation of a stored workflow content against DM-E48-R1 with the messages of DC-TX-07 (P-35
 * spec Section 6.4): a pure function of the content and the references. Violations come in rule
 * order, then step order, then output or parameter order.
 */
final class Validation {

  /** A violation (DM-E-48 {@code violations}); {@code stepId} and {@code output} may be null. */
  record Violation(String rule, String stepId, String output, String message) {}

  private record Step(String id, StepTypeDefinition type, JsonNode node) {

    boolean is(StepType stepType) {
      return type != null && type.type() == stepType;
    }
  }

  private final References references;
  private final Map<String, Step> steps = new LinkedHashMap<>();

  /** Per step, its outgoing connections (output to step id) and the steps connected to it. */
  private final Map<String, Map<String, String>> outgoing = new HashMap<>();

  private final Map<String, Set<String>> incoming = new HashMap<>();
  private final List<Violation> violations = new ArrayList<>();

  private Validation(References references) {
    this.references = references;
  }

  static List<Violation> of(String contentJson, References references) {
    return new Validation(references).run(WorkflowPartCheck.JSON.readTree(contentJson));
  }

  private List<Violation> run(JsonNode content) {
    for (JsonNode node : content.get("steps")) {
      String id = node.get("step_id").stringValue();
      steps.putIfAbsent(id, new Step(id, WorkflowPartCheck.type(node), node));
      outgoing.put(id, new LinkedHashMap<>());
      incoming.put(id, new LinkedHashSet<>());
    }
    for (JsonNode connection : content.get("connections")) {
      String from = connection.get("from_step_id").stringValue();
      String to = connection.get("to_step_id").stringValue();
      outgoing.get(from).putIfAbsent(connection.get("from_output").stringValue(), to);
      incoming.get(to).add(from);
    }
    List<String> triggers = ids(step -> step.is(StepType.TRIGGER));
    String trigger = "A workflow needs exactly one Trigger step.";
    if (triggers.isEmpty()) {
      add("one_trigger", null, null, trigger);
    } else if (triggers.size() > 1) {
      triggers.forEach(id -> add("one_trigger", id, null, trigger));
    }
    Set<String> reached = reach(triggers, step -> true);
    for (String id : ids(step -> !triggers.isEmpty() && !reached.contains(step.id()))) {
      add("reachable_from_trigger", id, null, "This step cannot be reached from the Trigger.");
    }
    for (Step step : steps.values()) {
      boolean none = incoming.get(step.id()).isEmpty();
      if (none && (!step.is(StepType.TRIGGER) || outgoing.get(step.id()).isEmpty())) {
        add("no_unconnected_step", step.id(), null, "This step has no incoming connection.");
      }
    }
    for (String id : ids(step -> step.is(StepType.CONDITION))) {
      for (String output : WorkflowPartCheck.outputs(steps.get(id).node())) {
        if (!outgoing.get(id).containsKey(output)) {
          add(
              "condition_branch_connected",
              id,
              output,
              "Output '" + output + "' is not connected.");
        }
      }
    }
    Set<String> unguarded = reach(triggers, step -> !step.is(StepType.APPROVAL));
    for (String id : ids(step -> step.is(StepType.ACTION))) {
      if (unguarded.contains(id) || !recovered(id)) {
        add(
            "action_guarded",
            id,
            null,
            "An Action step needs an Approval step before it on every path, and a Recovery check"
                + " step after each of its outputs.");
      }
    }
    Predicate<Step> noWait = step -> !step.is(StepType.WAIT);
    for (String id : ids(noWait)) {
      List<String> next =
          outgoing.get(id).values().stream().filter(n -> noWait.test(steps.get(n))).toList();
      if (reach(next, noWait).contains(id)) {
        add("cycle_has_wait", id, null, "This loop has no Wait step.");
      }
    }
    steps.values().forEach(this::parameters);
    return List.copyOf(violations);
  }

  private void add(String rule, String stepId, String output, String message) {
    violations.add(new Violation(rule, stepId, output, message));
  }

  private List<String> ids(Predicate<Step> test) {
    return steps.values().stream().filter(test).map(Step::id).toList();
  }

  /** The steps reached from {@code starts} (included), entering only steps {@code pass} accepts. */
  private Set<String> reach(Collection<String> starts, Predicate<Step> pass) {
    Set<String> reached = new LinkedHashSet<>(starts);
    Deque<String> queue = new ArrayDeque<>(starts);
    while (!queue.isEmpty()) {
      for (String next : outgoing.get(queue.poll()).values()) {
        if (pass.test(steps.get(next)) && reached.add(next)) {
          queue.add(next);
        }
      }
    }
    return reached;
  }

  /**
   * Whether every run leaving the Action step passes a Recovery check step before it ends or
   * returns to a step it may already have passed (the Action step or a step that reaches it).
   */
  private boolean recovered(String action) {
    Set<String> before = new HashSet<>(Set.of(action));
    Deque<String> queue = new ArrayDeque<>(incoming.get(action));
    while (!queue.isEmpty()) {
      String id = queue.poll();
      if (before.add(id)) {
        queue.addAll(incoming.get(id));
      }
    }
    return recovered(action, before, new HashSet<>(), true);
  }

  private boolean recovered(String id, Set<String> before, Set<String> path, boolean first) {
    Step step = steps.get(id);
    if (step.is(StepType.RECOVERY_CHECK)) {
      return true;
    }
    if ((!first && before.contains(id)) || !path.add(id)) {
      return false;
    }
    List<String> outputs = WorkflowPartCheck.outputs(step.node());
    boolean result = !outputs.isEmpty();
    for (String output : outputs) {
      String next = outgoing.get(id).get(output);
      result = result && next != null && recovered(next, before, path, false);
    }
    path.remove(id);
    return result;
  }

  private void parameters(Step step) {
    if (step.type() == null) {
      return;
    }
    JsonNode parameters = step.node().get("parameters");
    for (StepParameter parameter : step.type().parameters()) {
      String name = StepCatalogue.parameterName(parameter.name()) + ": ";
      for (String problem : problems(parameters, parameter, parameters.get(parameter.name()))) {
        add("parameter_valid", step.id(), null, name + problem);
      }
    }
  }

  private List<String> problems(JsonNode parameters, StepParameter parameter, JsonNode value) {
    List<String> problems = new ArrayList<>();
    boolean emptyList = value != null && value.isArray() && value.isEmpty();
    if (value == null
        || value.isNull()
        || emptyList
        || (value.isString() && value.stringValue().isEmpty())) {
      if (emptyList && parameter.minItems() > 0) {
        problems.add("at least one is needed");
      } else if (parameter.required() || requiredWhen(parameters, parameter)) {
        problems.add("a value is needed");
      }
      return problems;
    }
    switch (parameter.type()) {
      case DURATION -> {
        if (value.longValue() < parameter.min() || value.longValue() > parameter.max()) {
          problems.add(
              "must be from " + grouped(parameter.min()) + " to " + grouped(parameter.max()));
        }
      }
      case KEY_LIST -> {
        for (JsonNode key : value) {
          if (!references.activeDiagnostic(key.stringValue())) {
            problems.add(
                "'"
                    + references.diagnosticName(key.stringValue())
                    + "' is not an active diagnostic");
          }
        }
      }
      case KEY_SET -> {
        for (JsonNode key : value) {
          if (!references.activeTeam(key.stringValue())) {
            problems.add("'" + references.teamName(key.stringValue()) + "' is not an active team");
          }
        }
      }
      case CONDITION_BRANCHES -> branches(value, problems);
      case ENUM, ENUM_SET -> {
        // The allowed values are part of the shape that a save checks.
      }
    }
    return problems;
  }

  private void branches(JsonNode branches, List<String> problems) {
    Set<String> labels = new HashSet<>();
    boolean unique = true;
    for (JsonNode branch : branches) {
      String label = branch.get("label").stringValue();
      unique = unique && !label.equals("otherwise") && labels.add(label);
    }
    if (!unique) {
      problems.add("branch names must be different and must not be 'otherwise'");
    }
    for (JsonNode branch : branches) {
      if (branch.get("comparisons").isEmpty()) {
        problems.add("at least one is needed");
      }
      for (JsonNode comparison : branch.get("comparisons")) {
        String field = comparison.get("field").stringValue();
        String text = "' is not a valid value for " + StepCatalogue.fieldName(field);
        JsonNode value = comparison.get("value");
        if (value == null || value.isNull() || (value.isArray() && value.isEmpty())) {
          problems.add("'none" + text);
          continue;
        }
        Set<String> invalid = new LinkedHashSet<>();
        for (JsonNode single : value.isArray() ? value.valueStream().toList() : List.of(value)) {
          if (!valid(field, WorkflowPartCheck.FIELDS.get(field), single)) {
            invalid.add(single.isString() ? single.stringValue() : single.toString());
          }
        }
        invalid.forEach(single -> problems.add("'" + single + text));
      }
    }
  }

  /** Whether a comparison value of the field's JSON form is valid now (P-35 Section 6.4 item 7). */
  private boolean valid(String name, Field field, JsonNode value) {
    String text = value.isString() ? value.stringValue() : null;
    return switch (field.type().form) {
      case VALUE -> field.values().contains(text);
      case INTEGER -> value.canConvertToLong() && value.longValue() >= 0;
      case BOOLEAN -> true;
      case KEY ->
          WorkflowPartCheck.isKey(value)
              && switch (name) {
                case "owner_team", "informed_teams" -> references.activeTeam(text);
                case "hypothesis_component" -> references.componentKeys().contains(text);
                case "affected_services" -> references.serviceKeys().contains(text);
                case "alert_types" -> references.alertTypes().contains(text);
                default -> true;
              };
    };
  }

  private static boolean requiredWhen(JsonNode parameters, StepParameter parameter) {
    if (parameter.requiredWhen() == null) {
      return false;
    }
    JsonNode other = parameters.get(parameter.requiredWhen().parameter());
    String wanted = parameter.requiredWhen().value();
    return other != null
        && (other.isArray()
            ? other.valueStream().anyMatch(e -> e.isString() && wanted.equals(e.stringValue()))
            : other.isString() && wanted.equals(other.stringValue()));
  }

  /** A whole number with its thousands grouped by commas (Example: 86,400). */
  static String grouped(long number) {
    return String.format(Locale.ROOT, "%,d", number);
  }
}
