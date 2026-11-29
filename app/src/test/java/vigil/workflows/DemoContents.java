package vigil.workflows;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * The demo workflow contents of {@code docs/31-demo-data/06-workflow.yaml} in their stored form
 * (DM-V-05): version 1, and version 1 with {@code draft_changes_for_version_2} applied in order,
 * Durations named without {@code _s} (DD-R-07 (2)).
 */
public final class DemoContents {

  public static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Path WORKFLOW = Path.of("../docs/31-demo-data/06-workflow.yaml");

  private DemoContents() {}

  private static JsonNode file() {
    try {
      return YAMLMapper.builder()
          .build()
          .readTree(Files.readString(WORKFLOW, StandardCharsets.UTF_8));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Version 1 as the seed import stores it. */
  public static ObjectNode version1() {
    WorkflowPartCheck.Result result =
        WorkflowPartCheck.check(JSON.writeValueAsString(file().get("workflow")));
    return (ObjectNode) JSON.readTree(result.contentJson());
  }

  /** Version 1 with the draft changes applied. */
  public static ObjectNode version2() {
    return apply(version1());
  }

  /** {@code draft_changes_for_version_2} applied to a copy of {@code content}. */
  public static ObjectNode apply(ObjectNode content) {
    ObjectNode copy = content.deepCopy();
    ArrayNode steps = (ArrayNode) copy.get("steps");
    ArrayNode connections = (ArrayNode) copy.get("connections");
    for (JsonNode change : file().get("draft_changes_for_version_2")) {
      switch (change.get("change").stringValue()) {
        case "add_step" -> steps.add(withoutSuffix((ObjectNode) change.get("step").deepCopy()));
        case "remove_connection" -> {
          for (int i = 0; i < connections.size(); i++) {
            if (connections.get(i).equals(change.get("connection"))) {
              connections.remove(i);
              break;
            }
          }
        }
        case "add_connection" -> connections.add(change.get("connection").deepCopy());
        case "set_parameter" -> {
          for (JsonNode step : steps) {
            if (step.get("step_id").stringValue().equals(change.get("step_id").stringValue())) {
              ((ObjectNode) step.get("parameters"))
                  .set(name(change.get("parameter").stringValue()), change.get("after"));
            }
          }
        }
        default -> throw new IllegalStateException("unknown change " + change);
      }
    }
    return copy;
  }

  private static ObjectNode withoutSuffix(ObjectNode step) {
    ObjectNode parameters = (ObjectNode) step.get("parameters");
    ObjectNode renamed = JSON.createObjectNode();
    for (Map.Entry<String, JsonNode> property : parameters.properties()) {
      renamed.set(name(property.getKey()), property.getValue());
    }
    step.set("parameters", renamed);
    return step;
  }

  private static String name(String parameter) {
    return parameter.endsWith("_s") ? parameter.substring(0, parameter.length() - 2) : parameter;
  }

  /** The step of the content with this id. */
  public static ObjectNode step(ObjectNode content, String stepId) {
    for (JsonNode step : content.get("steps")) {
      if (step.get("step_id").stringValue().equals(stepId)) {
        return (ObjectNode) step;
      }
    }
    throw new IllegalArgumentException(stepId);
  }
}
