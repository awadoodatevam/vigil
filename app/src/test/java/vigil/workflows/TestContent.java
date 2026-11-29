package vigil.workflows;

import java.util.Map;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** A small workflow content written step by step, for the validation and change list tests. */
final class TestContent {

  private final ObjectNode content = DemoContents.JSON.createObjectNode();
  private final ArrayNode steps = content.putArray("steps");
  private final ArrayNode connections = content.putArray("connections");

  /** Adds a step with the parameters given as JSON text. */
  TestContent step(String id, String type, String parametersJson) {
    ObjectNode step = steps.addObject();
    step.put("step_id", id);
    step.put("type", type);
    step.put("label", "Step " + id);
    step.putObject("position").put("x", 0).put("y", 0);
    step.set("parameters", DemoContents.JSON.readTree(parametersJson));
    return this;
  }

  TestContent trigger(String id) {
    return step(id, "trigger", "{\"event\":\"incident_created_or_reopened\"}");
  }

  TestContent ticket(String id) {
    return step(id, "ticket", "{\"operation\":\"create\"}");
  }

  TestContent connect(String from, String output, String to) {
    connections
        .addObject()
        .put("from_step_id", from)
        .put("from_output", output)
        .put("to_step_id", to);
    return this;
  }

  String json() {
    return DemoContents.JSON.writeValueAsString(content);
  }

  ObjectNode node() {
    return content;
  }

  /** The references of the demo tenant: its nine teams and three diagnostics, all active. */
  static References demoReferences() {
    return references(Map.of(), Map.of());
  }

  /** The demo references with extra teams and diagnostics. */
  static References references(
      Map<String, References.Named> extraTeams, Map<String, References.Named> extraDiagnostics) {
    Map<String, References.Named> teams = new java.util.HashMap<>(extraTeams);
    Map.of(
            "noc-l1", "NOC L1",
            "db-ops", "Database Operations",
            "it-apps", "IT Applications",
            "it-infra", "IT Infrastructure",
            "vas-ops", "VAS Operations",
            "vas-service-owners", "VAS Service Owners",
            "noc-shift-lead", "NOC Shift Lead",
            "noc-management", "NOC Management",
            "customer-care", "Customer Care")
        .forEach((key, name) -> teams.put(key, new References.Named(name, true)));
    Map<String, References.Named> diagnostics = new java.util.HashMap<>(extraDiagnostics);
    diagnostics.put("disk_usage", new References.Named("Disk usage", true));
    diagnostics.put("largest_folders", new References.Named("Largest folders", true));
    diagnostics.put("disk_growth", new References.Named("Disk growth", true));
    return new References(
        teams,
        diagnostics,
        Set.of("srv-db-01", "db-subscriber"),
        Set.of("svc-sms"),
        Set.of("disk_full", "unclassified"));
  }

  static JsonNode tree(String json) {
    return DemoContents.JSON.readTree(json);
  }
}
