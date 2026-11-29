package vigil.workflows;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;
import vigil.workflows.ChangeList.Change;

class ChangeListTest {

  private static List<Change> changes(String previous, String next) {
    return ChangeList.of(previous, next, TestContent.demoReferences());
  }

  private static String json(ObjectNode node) {
    return DemoContents.JSON.writeValueAsString(node);
  }

  @Test
  @DisplayName("DC-TX-08 added, changed and removed lines in DC-A-14's order")
  void order() {
    String v1 = json(DemoContents.version1());
    String v2 = json(DemoContents.version2());
    assertThat(changes(v1, v2))
        .containsExactly(
            new Change("s-approve-2", "added", "Added 'DB Ops second approval'"),
            new Change(
                "s-wait-ack",
                "changed",
                "Changed 'Wait for acknowledgement' (timer 600 s → 120 s)"),
            new Change("s-approve", "changed", "Changed 'DB Ops approval' (outgoing connections)"));
    assertThat(changes(v2, v1))
        .containsExactly(
            new Change(
                "s-wait-ack",
                "changed",
                "Changed 'Wait for acknowledgement' (timer 120 s → 600 s)"),
            new Change("s-approve", "changed", "Changed 'DB Ops approval' (outgoing connections)"),
            new Change("s-approve-2", "removed", "Removed 'DB Ops second approval'"));
    String previous = new TestContent().trigger("t").ticket("a").ticket("b").ticket("c").json();
    String next = new TestContent().ticket("d").trigger("t").ticket("b").ticket("e").json();
    assertThat(changes(previous, next).stream().map(c -> c.change() + " " + c.stepId()).toList())
        .containsExactly("added d", "added e", "removed a", "removed c");
    assertThat(changes(v1, v1)).isEmpty();
  }

  @Test
  @DisplayName("DC-TX-08 the parts of a changed step in order")
  void parts() {
    TestContent before =
        new TestContent()
            .step("s1", "approval", "{\"eligible_teams\":[\"noc-l1\",\"db-ops\"],\"expiry\":900}")
            .step(
                "s2",
                "diagnostic",
                "{\"diagnostics\":[\"disk_usage\"],\"target\":\"hypothesis_component\"}")
            .step("s3", "notification", "{\"recipients\":[\"named_teams\",\"owner_team\"]}")
            .step("s4", "condition", "{\"branches\":[{\"label\":\"a\",\"comparisons\":[]}]}")
            .step("s5", "escalation", "{\"mode\":\"escalate_now\"}")
            .ticket("s6")
            .connect("s6", "done", "s1");
    TestContent after =
        new TestContent()
            .step(
                "s1",
                "approval",
                "{\"eligible_teams\":[\"customer-care\",\"gone\"],\"expiry\":86400}")
            .step(
                "s2",
                "diagnostic",
                "{\"diagnostics\":[\"disk_growth\",\"disk_usage\"],\"target\":\"hypothesis_component\"}")
            .step("s3", "notification", "{\"recipients\":[\"informed_parties\"]}")
            .step(
                "s4",
                "condition",
                "{\"branches\":[{\"label\":\"a\",\"comparisons\":[]},{\"label\":\"b\","
                    + "\"comparisons\":[]}]}")
            .step("s5", "escalation", "{\"mode\":\"wait_for_acknowledgement\",\"timer\":120}")
            .step("s6", "wait", "{\"mode\":\"duration\",\"duration\":60}")
            .connect("s6", "timed_out", "s1");
    ((ObjectNode) after.node().get("steps").get(0)).put("label", "Renamed");
    assertThat(changes(before.json(), after.json()).stream().map(Change::details).toList())
        .containsExactly(
            "Changed 'Renamed' (label 'Step s1' → 'Renamed', eligible teams Database Operations,"
                + " NOC L1 → Customer Care, gone, expiry 900 s → 86,400 s)",
            "Changed 'Step s2' (diagnostics Disk usage → Disk growth, Disk usage)",
            "Changed 'Step s3' (recipients Owner team, Named teams → Informed teams)",
            "Changed 'Step s4' (branches 1 branch and otherwise → 2 branches and otherwise)",
            "Changed 'Step s5' (mode Escalate now → Wait for acknowledgement, timer none → 120 s)",
            "Changed 'Step s6' (type Ticket → Wait, mode none → For a duration, duration none → 60"
                + " s, operation Create → none, outgoing connections)");
  }

  @Test
  @DisplayName("DM-E-47 a position change alone is not listed")
  void position() {
    ObjectNode v1 = DemoContents.version1();
    ObjectNode moved = v1.deepCopy();
    ((ObjectNode) DemoContents.step(moved, "s-approve").get("position")).put("x", 5).put("y", 7);
    assertThat(changes(json(v1), json(moved))).isEmpty();
    ObjectNode reordered = v1.deepCopy();
    ((tools.jackson.databind.node.ArrayNode) reordered.get("connections"))
        .insert(0, reordered.get("connections").get(5));
    ((tools.jackson.databind.node.ArrayNode) reordered.get("connections")).remove(6);
    assertThat(changes(json(v1), json(reordered))).isEmpty();
  }

  @Test
  @DisplayName("DC-TX-08 details are cut to 300 characters")
  void cut() {
    String label = "x".repeat(60);
    TestContent before = new TestContent();
    TestContent after = new TestContent();
    StringBuilder teams = new StringBuilder();
    Map<String, References.Named> named = new java.util.HashMap<>();
    for (int i = 0; i < 12; i++) {
      String key = "team-" + i;
      named.put(key, new References.Named("A team with a long name number " + i, true));
      teams.append(i == 0 ? "" : ",").append('"').append(key).append('"');
    }
    before.step("s", "approval", "{\"eligible_teams\":[\"db-ops\"],\"expiry\":900}");
    after.step("s", "approval", "{\"eligible_teams\":[" + teams + "],\"expiry\":900}");
    ((ObjectNode) after.node().get("steps").get(0)).put("label", label);
    List<Change> changes =
        ChangeList.of(before.json(), after.json(), TestContent.references(named, Map.of()));
    String details = changes.getFirst().details();
    assertThat(details.codePointCount(0, details.length())).isEqualTo(300);
    assertThat(details).startsWith("Changed '" + label + "' (label 'Step s' → '" + label + "'");
  }

  @Test
  @DisplayName("DC-A-14 a step added at the end of steps is listed before the changed steps")
  void addedFirst() {
    String previous = new TestContent().trigger("t").ticket("k").json();
    TestContent next = new TestContent().trigger("t").ticket("k").ticket("n");
    ((ObjectNode) next.node().get("steps").get(1)).put("label", "Renamed");
    assertThat(changes(previous, next.json()).stream().map(Change::details).toList())
        .containsExactly("Added 'Step n'", "Changed 'Renamed' (label 'Step k' → 'Renamed')");
  }
}
