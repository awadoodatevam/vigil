package vigil.workflows;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import vigil.shared.StepCall.StepType;
import vigil.workflows.ConditionFields.Field;
import vigil.workflows.api.StepParameter;
import vigil.workflows.api.StepParameterType;
import vigil.workflows.api.StepTypeDefinition;

/**
 * The content check of a draft save (P-35 spec Section 6.3 items 4 and 5): only the shape the
 * editor always sends, in {@link WorkflowPartCheck}'s problem form; missing values, references and
 * graph rules are the validation's. A content without problems is answered in its stored form.
 */
final class DraftContent {

  private static final Pattern KEY = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");

  /** The problems in the order found, or the stored content. */
  record Result(List<String> problems, String contentJson) {}

  private final Set<String> problems = new LinkedHashSet<>();

  private DraftContent() {}

  static Result check(String contentJson) {
    return new DraftContent().run(contentJson);
  }

  private Result run(String contentJson) {
    JsonNode content = parse(contentJson);
    if (content == null || !content.isObject()) {
      return new Result(List.of("content: not an object"), null);
    }
    JsonNode steps = content.get("steps");
    JsonNode connections = content.get("connections");
    Map<String, JsonNode> stepsById = new LinkedHashMap<>();
    if (steps == null || !steps.isArray()) {
      problems.add("steps: not a list");
    } else {
      for (int i = 0; i < steps.size(); i++) {
        step(steps.get(i), "steps[" + i + "]", stepsById);
      }
    }
    if (connections == null || !connections.isArray()) {
      problems.add("connections: not a list");
    } else {
      Set<List<String>> pairs = new HashSet<>();
      for (int j = 0; j < connections.size(); j++) {
        connection(connections.get(j), "connections[" + j + "]", stepsById, pairs);
      }
    }
    return problems.isEmpty()
        ? new Result(List.of(), stored(steps, connections))
        : new Result(List.copyOf(problems), null);
  }

  private void step(JsonNode step, String at, Map<String, JsonNode> stepsById) {
    if (!step.isObject()) {
      problems.add(at + ": not an object");
      return;
    }
    JsonNode stepId = step.get("step_id");
    boolean key = isKey(stepId);
    if (!key) {
      problems.add(at + ".step_id: not a key");
    } else if (stepsById.containsKey(stepId.stringValue())) {
      problems.add(at + ".step_id: used more than once");
    }
    StepTypeDefinition type = type(step);
    if (type == null) {
      problems.add(at + ".type: not a step type");
    }
    JsonNode label = step.get("label");
    if (label == null || !label.isString() || !length(label.stringValue(), 60)) {
      problems.add(at + ".label: must be 1 to 60 characters");
    }
    JsonNode position = step.get("position");
    if (position == null
        || !position.isObject()
        || !isInteger(position.get("x"))
        || !isInteger(position.get("y"))) {
      problems.add(at + ".position: x and y must be integers");
    }
    JsonNode parameters = step.get("parameters");
    if (parameters == null || !parameters.isObject()) {
      problems.add(at + ".parameters: not an object");
    } else if (type != null) {
      parameters(type, parameters, at + ".parameters");
    }
    if (key) {
      stepsById.putIfAbsent(stepId.stringValue(), step);
    }
  }

  private void parameters(StepTypeDefinition type, JsonNode parameters, String at) {
    for (Map.Entry<String, JsonNode> property : parameters.properties()) {
      StepParameter parameter = parameter(type, property.getKey());
      String parameterAt = at + "." + property.getKey();
      if (parameter == null) {
        problems.add(parameterAt + ": not a parameter of " + type.type().key());
      } else if (!property.getValue().isNull()) {
        value(parameter, property.getValue(), parameterAt);
      }
    }
  }

  private void value(StepParameter parameter, JsonNode value, String at) {
    switch (parameter.type()) {
      case ENUM -> {
        if (!isAllowed(value, parameter.allowedValues())) {
          problems.add(at + ": one of " + String.join(", ", parameter.allowedValues()));
        }
      }
      case ENUM_SET, KEY_LIST, KEY_SET -> list(parameter, value, at);
      case DURATION -> {
        if (!value.isIntegralNumber() || !value.canConvertToLong()) {
          problems.add(at + ": not an integer");
        }
      }
      case CONDITION_BRANCHES -> branches(value, at);
    }
  }

  private void list(StepParameter parameter, JsonNode value, String at) {
    if (!value.isArray()) {
      problems.add(at + ": not a list");
      return;
    }
    List<JsonNode> seen = new ArrayList<>();
    for (int k = 0; k < value.size(); k++) {
      JsonNode element = value.get(k);
      String elementAt = at + "[" + k + "]";
      if (parameter.type() == StepParameterType.ENUM_SET
          && !isAllowed(element, parameter.allowedValues())) {
        problems.add(elementAt + ": one of " + String.join(", ", parameter.allowedValues()));
      } else if (parameter.type() != StepParameterType.ENUM_SET && !isKey(element)) {
        problems.add(elementAt + ": not a key");
      } else if (seen.contains(element)) {
        problems.add(elementAt + ": used more than once");
      }
      seen.add(element);
    }
  }

  private void branches(JsonNode value, String at) {
    if (!value.isArray()) {
      problems.add(at + ": not a list");
      return;
    }
    for (int k = 0; k < value.size(); k++) {
      JsonNode branch = value.get(k);
      String branchAt = at + "[" + k + "]";
      if (!branch.isObject()) {
        problems.add(branchAt + ": not an object");
        continue;
      }
      JsonNode label = branch.get("label");
      if (label == null || !label.isString()) {
        problems.add(branchAt + ".label: not a text");
      }
      JsonNode comparisons = branch.get("comparisons");
      if (comparisons == null || !comparisons.isArray()) {
        problems.add(branchAt + ".comparisons: not a list");
        continue;
      }
      for (int m = 0; m < comparisons.size(); m++) {
        comparison(comparisons.get(m), branchAt + ".comparisons[" + m + "]");
      }
    }
  }

  private void comparison(JsonNode comparison, String at) {
    if (!comparison.isObject()) {
      problems.add(at + ": not an object");
      return;
    }
    JsonNode fieldName = comparison.get("field");
    Field field =
        fieldName != null && fieldName.isString()
            ? ConditionFields.FIELDS.get(fieldName.stringValue())
            : null;
    if (field == null) {
      problems.add(at + ".field: not a condition field");
      return;
    }
    JsonNode operator = comparison.get("operator");
    if (operator == null
        || !operator.isString()
        || !field.type().operators.contains(operator.stringValue())) {
      problems.add(at + ".operator: not an operator of " + fieldName.stringValue());
      return;
    }
    JsonNode value = comparison.get("value");
    if (value == null || value.isNull()) {
      return;
    }
    boolean listed = ConditionFields.LISTED.contains(operator.stringValue());
    if (!listed && value.isArray()) {
      problems.add(at + ".value: one value");
      return;
    }
    for (JsonNode single : values(value)) {
      String problem = form(field, single);
      if (problem != null) {
        problems.add(at + ".value: " + problem);
      }
    }
  }

  /** The problem of one comparison value not of its field's JSON form, or {@code null}. */
  private static String form(Field field, JsonNode value) {
    return switch (field.type().form) {
      case VALUE, KEY -> value.isString() ? null : "not a text";
      case INTEGER ->
          value.isIntegralNumber() && value.canConvertToLong() ? null : "not an integer";
      case BOOLEAN -> value.isBoolean() ? null : "true or false";
    };
  }

  private void connection(
      JsonNode connection, String at, Map<String, JsonNode> stepsById, Set<List<String>> pairs) {
    if (!connection.isObject()) {
      problems.add(at + ": not an object");
      return;
    }
    JsonNode from = connection.get("from_step_id");
    JsonNode source = from != null && from.isString() ? stepsById.get(from.stringValue()) : null;
    if (source == null) {
      problems.add(at + ".from_step_id: not a step");
    }
    JsonNode to = connection.get("to_step_id");
    if (to == null || !to.isString() || !stepsById.containsKey(to.stringValue())) {
      problems.add(at + ".to_step_id: not a step");
    }
    JsonNode output = connection.get("from_output");
    if (source != null
        && type(source) != null
        && (output == null
            || !output.isString()
            || !outputs(source).contains(output.stringValue()))) {
      problems.add(at + ".from_output: not an output of " + from.stringValue());
    }
    if (from != null
        && from.isString()
        && output != null
        && output.isString()
        && !pairs.add(List.of(from.stringValue(), output.stringValue()))) {
      problems.add(
          at + ": a second connection from " + from.stringValue() + " " + output.stringValue());
    }
  }

  /**
   * The named outputs of a step of a catalogue type; a Condition's branch labels, then otherwise.
   */
  static List<String> outputs(JsonNode step) {
    StepTypeDefinition type = type(step);
    List<String> outputs = new ArrayList<>();
    if (type == null) {
      return outputs;
    }
    if (type.type() == StepType.CONDITION) {
      for (String label : branchLabels(step)) {
        if (!outputs.contains(label)) {
          outputs.add(label);
        }
      }
    }
    type.outputs().forEach(output -> outputs.add(output.key()));
    return outputs;
  }

  /** The text labels of a Condition step's branches, in order (repeats kept). */
  static List<String> branchLabels(JsonNode step) {
    List<String> labels = new ArrayList<>();
    JsonNode parameters = step.get("parameters");
    JsonNode branches = parameters == null ? null : parameters.get("branches");
    if (branches != null && branches.isArray()) {
      for (JsonNode branch : branches) {
        JsonNode label = branch.isObject() ? branch.get("label") : null;
        if (label != null && label.isString()) {
          labels.add(label.stringValue());
        }
      }
    }
    return labels;
  }

  /** The catalogue type of a step object, or {@code null}. */
  static StepTypeDefinition type(JsonNode step) {
    JsonNode type = step.get("type");
    return type != null && type.isString()
        ? StepCatalogue.ofKey(type.stringValue()).orElse(null)
        : null;
  }

  private static String stored(JsonNode steps, JsonNode connections) {
    ObjectNode content = WorkflowPartCheck.JSON.createObjectNode();
    ArrayNode storedSteps = content.putArray("steps");
    for (JsonNode step : steps) {
      ObjectNode stored = storedSteps.addObject();
      stored.set("step_id", step.get("step_id"));
      stored.set("type", step.get("type"));
      stored.set("label", step.get("label"));
      ObjectNode position = stored.putObject("position");
      position.set("x", step.get("position").get("x"));
      position.set("y", step.get("position").get("y"));
      ObjectNode parameters = stored.putObject("parameters");
      for (Map.Entry<String, JsonNode> property : step.get("parameters").properties()) {
        if (property.getValue().isNull()) {
          continue;
        }
        parameters.set(
            property.getKey(),
            property.getKey().equals("branches")
                ? storedBranches(property.getValue())
                : property.getValue());
      }
    }
    ArrayNode storedConnections = content.putArray("connections");
    for (JsonNode connection : connections) {
      ObjectNode stored = storedConnections.addObject();
      stored.set("from_step_id", connection.get("from_step_id"));
      stored.set("from_output", connection.get("from_output"));
      stored.set("to_step_id", connection.get("to_step_id"));
    }
    return WorkflowPartCheck.JSON.writeValueAsString(content);
  }

  private static ArrayNode storedBranches(JsonNode branches) {
    ArrayNode stored = WorkflowPartCheck.JSON.createArrayNode();
    for (JsonNode branch : branches) {
      ObjectNode storedBranch = stored.addObject();
      storedBranch.set("label", branch.get("label"));
      ArrayNode comparisons = storedBranch.putArray("comparisons");
      for (JsonNode comparison : branch.get("comparisons")) {
        ObjectNode storedComparison = comparisons.addObject();
        storedComparison.set("field", comparison.get("field"));
        storedComparison.set("operator", comparison.get("operator"));
        JsonNode value = comparison.get("value");
        if (value == null || value.isNull()) {
          storedComparison.putNull("value");
        } else if (ConditionFields.LISTED.contains(comparison.get("operator").stringValue())
            && !value.isArray()) {
          storedComparison.putArray("value").add(value);
        } else {
          storedComparison.set("value", value);
        }
      }
    }
    return stored;
  }

  private static StepParameter parameter(StepTypeDefinition type, String name) {
    for (StepParameter parameter : type.parameters()) {
      if (parameter.name().equals(name)) {
        return parameter;
      }
    }
    return null;
  }

  private static List<JsonNode> values(JsonNode value) {
    List<JsonNode> values = new ArrayList<>();
    if (value.isArray()) {
      value.forEach(values::add);
    } else {
      values.add(value);
    }
    return values;
  }

  private static JsonNode parse(String json) {
    if (json == null) {
      return null;
    }
    try {
      return WorkflowPartCheck.JSON.readTree(json);
    } catch (JacksonException e) {
      return null;
    }
  }

  static boolean isKey(JsonNode node) {
    return node != null && node.isString() && KEY.matcher(node.stringValue()).matches();
  }

  private static boolean isInteger(JsonNode node) {
    return node != null && node.isIntegralNumber() && node.canConvertToInt();
  }

  private static boolean isAllowed(JsonNode node, List<String> allowed) {
    return node.isString() && allowed.contains(node.stringValue());
  }

  private static boolean length(String text, int max) {
    int length = text.codePointCount(0, text.length());
    return length >= 1 && length <= max;
  }
}
