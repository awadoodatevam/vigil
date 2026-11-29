package vigil.workflows;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import vigil.workflows.api.StepParameter;
import vigil.workflows.api.StepParameterType;
import vigil.workflows.api.StepTypeDefinition;

/**
 * The change list of a new version against the previous one (DM-E-47 {@code change_list}, DC-TX-08
 * with DC-A-14; P-35 spec Section 6.5 item 1).
 */
final class ChangeList {

  private static final int MAX = 300;

  /** One line: {@code change} is {@code added}, {@code changed} or {@code removed}. */
  record Change(String stepId, String change, String details) {}

  private ChangeList() {}

  static List<Change> of(String previousJson, String nextJson, References references) {
    Map<String, JsonNode> previous = steps(previousJson);
    Map<String, JsonNode> next = steps(nextJson);
    Map<String, Set<List<String>>> previousOutgoing = outgoing(previousJson);
    Map<String, Set<List<String>>> nextOutgoing = outgoing(nextJson);
    List<Change> changes = new ArrayList<>();
    next.forEach(
        (id, step) -> {
          if (!previous.containsKey(id)) {
            changes.add(new Change(id, "added", cut("Added '" + label(step) + "'")));
          }
        });
    next.forEach(
        (id, step) -> {
          JsonNode old = previous.get(id);
          if (old == null) {
            return;
          }
          List<String> parts = parts(old, step, references);
          if (!Objects.equals(
              previousOutgoing.getOrDefault(id, Set.of()),
              nextOutgoing.getOrDefault(id, Set.of()))) {
            parts.add("outgoing connections");
          }
          if (!parts.isEmpty()) {
            changes.add(
                new Change(
                    id,
                    "changed",
                    cut("Changed '" + label(step) + "' (" + String.join(", ", parts) + ")")));
          }
        });
    previous.forEach(
        (id, step) -> {
          if (!next.containsKey(id)) {
            changes.add(new Change(id, "removed", cut("Removed '" + label(step) + "'")));
          }
        });
    return List.copyOf(changes);
  }

  /** The stored JSON of a change list. */
  static String json(List<Change> changes) {
    ArrayNode array = WorkflowPartCheck.JSON.createArrayNode();
    for (Change change : changes) {
      ObjectNode line = array.addObject();
      line.put("step_id", change.stepId());
      line.put("change", change.change());
      line.put("details", change.details());
    }
    return WorkflowPartCheck.JSON.writeValueAsString(array);
  }

  private static List<String> parts(JsonNode old, JsonNode step, References references) {
    List<String> parts = new ArrayList<>();
    StepTypeDefinition oldType = WorkflowPartCheck.type(old);
    StepTypeDefinition newType = WorkflowPartCheck.type(step);
    if (!Objects.equals(text(old.get("type")), text(step.get("type")))) {
      parts.add("type " + typeName(oldType, old) + " → " + typeName(newType, step));
    }
    if (!Objects.equals(text(old.get("label")), text(step.get("label")))) {
      parts.add("label '" + label(old) + "' → '" + label(step) + "'");
    }
    Map<String, StepParameter> parameters = new LinkedHashMap<>();
    if (newType != null) {
      newType.parameters().forEach(p -> parameters.putIfAbsent(p.name(), p));
    }
    if (oldType != null) {
      oldType.parameters().forEach(p -> parameters.putIfAbsent(p.name(), p));
    }
    for (StepParameter parameter : parameters.values()) {
      JsonNode before = value(old, parameter.name());
      JsonNode after = value(step, parameter.name());
      if (!same(parameter, before, after)) {
        parts.add(
            StepCatalogue.parameterName(parameter.name()).toLowerCase(Locale.ROOT)
                + " "
                + valueText(parameter, before, references)
                + " → "
                + valueText(parameter, after, references));
      }
    }
    return parts;
  }

  private static boolean same(StepParameter parameter, JsonNode before, JsonNode after) {
    if (before == null || after == null) {
      return before == after;
    }
    if ((parameter.type() == StepParameterType.KEY_SET
            || parameter.type() == StepParameterType.ENUM_SET)
        && before.isArray()
        && after.isArray()) {
      return elements(before).equals(elements(after));
    }
    return before.equals(after);
  }

  private static Set<JsonNode> elements(JsonNode array) {
    Set<JsonNode> elements = new HashSet<>();
    array.forEach(elements::add);
    return elements;
  }

  /** A value as the step card shows it; "none" for an absent value or an empty list. */
  private static String valueText(StepParameter parameter, JsonNode value, References references) {
    if (value == null || (value.isArray() && value.isEmpty())) {
      return "none";
    }
    return switch (parameter.type()) {
      case DURATION -> Validation.grouped(value.longValue()) + " s";
      case ENUM -> StepCatalogue.valueText(value.stringValue());
      case ENUM_SET -> {
        List<String> texts = new ArrayList<>();
        Set<String> chosen = new HashSet<>();
        value.forEach(element -> chosen.add(element.stringValue()));
        for (String allowed : parameter.allowedValues()) {
          if (chosen.contains(allowed)) {
            texts.add(StepCatalogue.valueText(allowed));
          }
        }
        yield String.join(", ", texts);
      }
      case KEY_LIST -> {
        List<String> names = new ArrayList<>();
        value.forEach(element -> names.add(references.diagnosticName(element.stringValue())));
        yield String.join(", ", names);
      }
      case KEY_SET -> {
        List<String> names = new ArrayList<>();
        value.forEach(element -> names.add(references.teamName(element.stringValue())));
        names.sort(null);
        yield String.join(", ", names);
      }
      case CONDITION_BRANCHES -> {
        int n = value.size();
        yield n + (n == 1 ? " branch" : " branches") + " and otherwise";
      }
    };
  }

  private static String typeName(StepTypeDefinition type, JsonNode step) {
    return type == null ? text(step.get("type")) : StepCatalogue.displayName(type.type());
  }

  private static JsonNode value(JsonNode step, String name) {
    JsonNode parameters = step.get("parameters");
    JsonNode value = parameters == null ? null : parameters.get(name);
    return value == null || value.isNull() ? null : value;
  }

  private static Map<String, JsonNode> steps(String contentJson) {
    Map<String, JsonNode> steps = new LinkedHashMap<>();
    JsonNode nodes = WorkflowPartCheck.JSON.readTree(contentJson).get("steps");
    if (nodes != null) {
      for (JsonNode step : nodes) {
        steps.putIfAbsent(text(step.get("step_id")), step);
      }
    }
    return steps;
  }

  /** Per step id, the set of its outgoing connections as {@code (from_output, to_step_id)}. */
  private static Map<String, Set<List<String>>> outgoing(String contentJson) {
    Map<String, Set<List<String>>> outgoing = new LinkedHashMap<>();
    JsonNode connections = WorkflowPartCheck.JSON.readTree(contentJson).get("connections");
    if (connections != null) {
      for (JsonNode connection : connections) {
        outgoing
            .computeIfAbsent(text(connection.get("from_step_id")), id -> new HashSet<>())
            .add(List.of(text(connection.get("from_output")), text(connection.get("to_step_id"))));
      }
    }
    return outgoing;
  }

  private static String label(JsonNode step) {
    return text(step.get("label"));
  }

  private static String text(JsonNode node) {
    return node == null || !node.isString() ? "" : node.stringValue();
  }

  /** Cut to 300 code points, as routing's change summary is. */
  static String cut(String text) {
    if (text.codePointCount(0, text.length()) <= MAX) {
      return text;
    }
    return text.substring(0, text.offsetByCodePoints(0, MAX));
  }
}
