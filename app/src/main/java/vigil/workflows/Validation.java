package vigil.workflows;

import java.util.ArrayDeque;
import java.util.ArrayList;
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
import vigil.workflows.ConditionFields.Field;
import vigil.workflows.api.StepParameter;
import vigil.workflows.api.StepTypeDefinition;

/**
 * The validation of a workflow content against the rules of DM-E48-R1 with the messages of DC-TX-07
 * (P-35 spec Section 6.4): a pure function of the content and the references. Violations come in
 * rule order, then step order, then output or parameter order.
 */
final class Validation {

  static final String ONE_TRIGGER = "one_trigger";
  static final String REACHABLE = "reachable_from_trigger";
  static final String UNCONNECTED = "no_unconnected_step";
  static final String BRANCH_CONNECTED = "condition_branch_connected";
  static final String ACTION_GUARDED = "action_guarded";
  static final String CYCLE_HAS_WAIT = "cycle_has_wait";
  static final String PARAMETER_VALID = "parameter_valid";

  private static final String OTHERWISE = "otherwise";
  private static final String NEEDED = "a value is needed";
  private static final String AT_LEAST_ONE = "at least one is needed";

  /** A violation (DM-E-48 {@code violations}); {@code stepId} and {@code output} may be null. */
  record Violation(String rule, String stepId, String output, String message) {}

  /** A step of the content: its id, type (null when not a catalogue type) and JSON. */
  private record Step(String id, StepTypeDefinition type, JsonNode node) {

    boolean is(StepType stepType) {
      return type != null && type.type() == stepType;
    }
  }

  private final References references;
  private final List<Step> steps = new ArrayList<>();
  private final Map<String, Step> byId = new LinkedHashMap<>();

  /** Outgoing connections per step: output to target step id, in content order. */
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
    read(content);
    List<Step> triggers = steps.stream().filter(step -> step.is(StepType.TRIGGER)).toList();
    oneTrigger(triggers);
    reachable(triggers);
    unconnected();
    branchesConnected();
    actionGuarded(triggers);
    cycleHasWait();
    parameters();
    return List.copyOf(violations);
  }

  private void read(JsonNode content) {
    JsonNode stepNodes = content.get("steps");
    if (stepNodes != null && stepNodes.isArray()) {
      for (JsonNode node : stepNodes) {
        JsonNode id = node.get("step_id");
        if (id != null && id.isString() && !byId.containsKey(id.stringValue())) {
          Step step = new Step(id.stringValue(), DraftContent.type(node), node);
          steps.add(step);
          byId.put(step.id(), step);
          outgoing.put(step.id(), new LinkedHashMap<>());
          incoming.put(step.id(), new LinkedHashSet<>());
        }
      }
    }
    JsonNode connections = content.get("connections");
    if (connections != null && connections.isArray()) {
      for (JsonNode connection : connections) {
        String from = text(connection.get("from_step_id"));
        String output = text(connection.get("from_output"));
        String to = text(connection.get("to_step_id"));
        if (from != null
            && output != null
            && to != null
            && byId.containsKey(from)
            && byId.containsKey(to)) {
          outgoing.get(from).putIfAbsent(output, to);
          incoming.get(to).add(from);
        }
      }
    }
  }

  private void add(String rule, String stepId, String output, String message) {
    violations.add(new Violation(rule, stepId, output, message));
  }

  private void oneTrigger(List<Step> triggers) {
    String message = "A workflow needs exactly one Trigger step.";
    if (triggers.isEmpty()) {
      add(ONE_TRIGGER, null, null, message);
    } else if (triggers.size() > 1) {
      triggers.forEach(trigger -> add(ONE_TRIGGER, trigger.id(), null, message));
    }
  }

  private void reachable(List<Step> triggers) {
    if (triggers.isEmpty()) {
      return;
    }
    Set<String> reached = reach(triggers.stream().map(Step::id).toList(), step -> true);
    for (Step step : steps) {
      if (!reached.contains(step.id())) {
        add(REACHABLE, step.id(), null, "This step cannot be reached from the Trigger.");
      }
    }
  }

  private void unconnected() {
    for (Step step : steps) {
      boolean noIncoming = incoming.get(step.id()).isEmpty();
      boolean noConnection = noIncoming && outgoing.get(step.id()).isEmpty();
      if ((noIncoming && !step.is(StepType.TRIGGER)) || noConnection) {
        add(UNCONNECTED, step.id(), null, "This step has no incoming connection.");
      }
    }
  }

  private void branchesConnected() {
    for (Step step : steps) {
      if (!step.is(StepType.CONDITION)) {
        continue;
      }
      for (String output : DraftContent.outputs(step.node())) {
        if (!outgoing.get(step.id()).containsKey(output)) {
          add(BRANCH_CONNECTED, step.id(), output, "Output '" + output + "' is not connected.");
        }
      }
    }
  }

  private void actionGuarded(List<Step> triggers) {
    Set<String> unguarded =
        reach(triggers.stream().map(Step::id).toList(), step -> !step.is(StepType.APPROVAL));
    for (Step step : steps) {
      if (!step.is(StepType.ACTION)) {
        continue;
      }
      if (unguarded.contains(step.id()) || !recovered(step)) {
        add(
            ACTION_GUARDED,
            step.id(),
            null,
            "An Action step needs an Approval step before it on every path, and a Recovery check"
                + " step after each of its outputs.");
      }
    }
  }

  /**
   * Whether every run leaving the Action step passes a Recovery check step before it ends or
   * returns to a step it may already have passed (the Action step, a step that reaches it, or a
   * step of the same run after it).
   */
  private boolean recovered(Step action) {
    Set<String> before = ancestors(action.id());
    before.add(action.id());
    Map<String, Boolean> done = new HashMap<>();
    for (String output : DraftContent.outputs(action.node())) {
      String next = outgoing.get(action.id()).get(output);
      if (next == null || !recovered(next, before, new HashSet<>(), done)) {
        return false;
      }
    }
    return true;
  }

  private boolean recovered(
      String id, Set<String> before, Set<String> path, Map<String, Boolean> done) {
    Step step = byId.get(id);
    if (step.is(StepType.RECOVERY_CHECK)) {
      return true;
    }
    if (before.contains(id) || path.contains(id)) {
      return false;
    }
    Boolean known = done.get(id);
    if (known != null) {
      return known;
    }
    path.add(id);
    List<String> outputs = DraftContent.outputs(step.node());
    boolean result = !outputs.isEmpty();
    for (String output : outputs) {
      String next = outgoing.get(id).get(output);
      if (next == null || !recovered(next, before, path, done)) {
        result = false;
        break;
      }
    }
    path.remove(id);
    done.put(id, result);
    return result;
  }

  /** Every step from which a path leads to the step (the step itself not included). */
  private Set<String> ancestors(String stepId) {
    Set<String> found = new HashSet<>();
    Deque<String> queue = new ArrayDeque<>(incoming.get(stepId));
    while (!queue.isEmpty()) {
      String id = queue.poll();
      if (found.add(id)) {
        queue.addAll(incoming.get(id));
      }
    }
    found.remove(stepId);
    return found;
  }

  /**
   * The steps reached from {@code starts} (included) along connections, entering only steps that
   * {@code pass} accepts beyond the starts.
   */
  private Set<String> reach(List<String> starts, Predicate<Step> pass) {
    Set<String> reached = new LinkedHashSet<>(starts);
    Deque<String> queue = new ArrayDeque<>(starts);
    while (!queue.isEmpty()) {
      for (String next : outgoing.get(queue.poll()).values()) {
        if (pass.test(byId.get(next)) && reached.add(next)) {
          queue.add(next);
        }
      }
    }
    return reached;
  }

  /** Every step on a cycle of the graph without its Wait steps (Tarjan's algorithm). */
  private void cycleHasWait() {
    Set<String> onCycle = new HashSet<>();
    Map<String, Integer> index = new HashMap<>();
    Map<String, Integer> low = new HashMap<>();
    Deque<String> stack = new ArrayDeque<>();
    Set<String> onStack = new HashSet<>();
    int[] counter = {0};
    for (Step step : steps) {
      if (!step.is(StepType.WAIT) && !index.containsKey(step.id())) {
        strongConnect(step.id(), index, low, stack, onStack, counter, onCycle);
      }
    }
    for (Step step : steps) {
      if (onCycle.contains(step.id())) {
        add(CYCLE_HAS_WAIT, step.id(), null, "This loop has no Wait step.");
      }
    }
  }

  private void strongConnect(
      String id,
      Map<String, Integer> index,
      Map<String, Integer> low,
      Deque<String> stack,
      Set<String> onStack,
      int[] counter,
      Set<String> onCycle) {
    index.put(id, counter[0]);
    low.put(id, counter[0]);
    counter[0]++;
    stack.push(id);
    onStack.add(id);
    for (String next : outgoing.get(id).values()) {
      if (byId.get(next).is(StepType.WAIT)) {
        continue;
      }
      if (next.equals(id)) {
        onCycle.add(id);
      }
      if (!index.containsKey(next)) {
        strongConnect(next, index, low, stack, onStack, counter, onCycle);
        low.put(id, Math.min(low.get(id), low.get(next)));
      } else if (onStack.contains(next)) {
        low.put(id, Math.min(low.get(id), index.get(next)));
      }
    }
    if (low.get(id).equals(index.get(id))) {
      List<String> component = new ArrayList<>();
      String member;
      do {
        member = stack.pop();
        onStack.remove(member);
        component.add(member);
      } while (!member.equals(id));
      if (component.size() > 1) {
        onCycle.addAll(component);
      }
    }
  }

  private void parameters() {
    for (Step step : steps) {
      if (step.type() == null) {
        continue;
      }
      JsonNode parameters = step.node().get("parameters");
      for (StepParameter parameter : step.type().parameters()) {
        JsonNode value =
            parameters == null || parameters.get(parameter.name()) == null
                ? null
                : parameters.get(parameter.name());
        if (value != null && value.isNull()) {
          value = null;
        }
        String name = StepCatalogue.parameterName(parameter.name());
        for (String problem : problems(step, parameter, value)) {
          add(PARAMETER_VALID, step.id(), null, name + ": " + problem);
        }
      }
    }
  }

  private List<String> problems(Step step, StepParameter parameter, JsonNode value) {
    List<String> problems = new ArrayList<>();
    boolean required = parameter.required() || requiredWhen(step, parameter);
    if (value == null || (value.isString() && value.stringValue().isEmpty())) {
      if (required) {
        problems.add(NEEDED);
      }
      return problems;
    }
    if (value.isArray() && value.isEmpty()) {
      if (parameter.minItems() >= 1) {
        problems.add(AT_LEAST_ONE);
      } else if (required) {
        problems.add(NEEDED);
      }
      return problems;
    }
    switch (parameter.type()) {
      case DURATION -> {
        if (value.isIntegralNumber()
            && (!value.canConvertToLong()
                || value.longValue() < parameter.min()
                || value.longValue() > parameter.max())) {
          problems.add(
              "must be from " + grouped(parameter.min()) + " to " + grouped(parameter.max()));
        }
      }
      case KEY_SET, KEY_LIST -> {
        boolean diagnostics = parameter.name().equals("diagnostics");
        for (JsonNode element : value) {
          String key = element.stringValue();
          if (diagnostics && !references.activeDiagnostic(key)) {
            problems.add("'" + references.diagnosticName(key) + "' is not an active diagnostic");
          } else if (!diagnostics && !references.activeTeam(key)) {
            problems.add("'" + references.teamName(key) + "' is not an active team");
          }
        }
      }
      case CONDITION_BRANCHES -> branches(value, problems);
      case ENUM, ENUM_SET -> {
        // The shape is checked on save; the allowed values are part of the shape.
      }
    }
    return problems;
  }

  private void branches(JsonNode branches, List<String> problems) {
    Set<String> labels = new HashSet<>();
    boolean labelProblem = false;
    for (JsonNode branch : branches) {
      JsonNode label = branch.get("label");
      String text = label == null || !label.isString() ? "" : label.stringValue();
      if (text.equals(OTHERWISE) || !labels.add(text)) {
        labelProblem = true;
      }
    }
    if (labelProblem) {
      problems.add("branch names must be different and must not be 'otherwise'");
    }
    for (JsonNode branch : branches) {
      JsonNode comparisons = branch.get("comparisons");
      if (comparisons == null || comparisons.isEmpty()) {
        problems.add(AT_LEAST_ONE);
        continue;
      }
      for (JsonNode comparison : comparisons) {
        comparison(comparison, problems);
      }
    }
  }

  private void comparison(JsonNode comparison, List<String> problems) {
    Field field = ConditionFields.FIELDS.get(comparison.get("field").stringValue());
    JsonNode value = comparison.get("value");
    String suffix = "' is not a valid value for " + field.displayName();
    if (value == null || value.isNull() || (value.isArray() && value.isEmpty())) {
      problems.add("'none" + suffix);
      return;
    }
    Set<String> named = new LinkedHashSet<>();
    List<JsonNode> values = new ArrayList<>();
    if (value.isArray()) {
      value.forEach(values::add);
    } else {
      values.add(value);
    }
    for (JsonNode single : values) {
      if (!valid(field, single)) {
        named.add(single.isString() ? single.stringValue() : single.toString());
      }
    }
    named.forEach(text -> problems.add("'" + text + suffix));
  }

  private boolean valid(Field field, JsonNode value) {
    return switch (field.type().form) {
      case VALUE -> value.isString() && field.values().contains(value.stringValue());
      case INTEGER ->
          value.isIntegralNumber() && value.canConvertToLong() && value.longValue() >= 0;
      case BOOLEAN -> value.isBoolean();
      case KEY -> {
        if (!DraftContent.isKey(value)) {
          yield false;
        }
        String key = value.stringValue();
        yield switch (field.reference()) {
          case TEAM -> references.activeTeam(key);
          case COMPONENT -> references.componentKeys().contains(key);
          case SERVICE -> references.serviceKeys().contains(key);
          case ALERT_TYPE -> references.alertTypes().contains(key);
          case NONE -> true;
        };
      }
    };
  }

  private static boolean requiredWhen(Step step, StepParameter parameter) {
    if (parameter.requiredWhen() == null) {
      return false;
    }
    JsonNode parameters = step.node().get("parameters");
    JsonNode other =
        parameters == null ? null : parameters.get(parameter.requiredWhen().parameter());
    if (other == null) {
      return false;
    }
    String wanted = parameter.requiredWhen().value();
    if (other.isArray()) {
      for (JsonNode element : other) {
        if (element.isString() && element.stringValue().equals(wanted)) {
          return true;
        }
      }
      return false;
    }
    return other.isString() && other.stringValue().equals(wanted);
  }

  /** A whole number with its thousands grouped by commas (Example: 86,400). */
  static String grouped(long number) {
    return String.format(Locale.ROOT, "%,d", number);
  }

  private static String text(JsonNode node) {
    return node != null && node.isString() ? node.stringValue() : null;
  }
}
