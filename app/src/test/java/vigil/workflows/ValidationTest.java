package vigil.workflows;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vigil.workflows.Validation.Violation;

class ValidationTest {

  private static final String APPROVAL = "{\"eligible_teams\":[\"db-ops\"],\"expiry\":900}";
  private static final String RECOVERY = "{\"max_wait\":300}";
  private static final String WAIT = "{\"mode\":\"duration\",\"duration\":60}";
  private static final String CONDITION =
      "{\"branches\":[{\"label\":\"p1\",\"comparisons\":[{\"field\":\"severity\","
          + "\"operator\":\"equals\",\"value\":\"P1\"}]}]}";

  private static List<Violation> validate(TestContent content) {
    return Validation.of(content.json(), TestContent.demoReferences());
  }

  private static List<Violation> validate(String json) {
    return Validation.of(json, TestContent.demoReferences());
  }

  @Test
  @DisplayName("DM-E48-R1 version 1 and version 2 of the demo data are valid")
  void demoVersions() {
    assertThat(validate(DemoContents.JSON.writeValueAsString(DemoContents.version1()))).isEmpty();
    assertThat(validate(DemoContents.JSON.writeValueAsString(DemoContents.version2()))).isEmpty();
  }

  @Test
  @DisplayName("DM-E48-R1 one_trigger with none and with two")
  void oneTrigger() {
    String message = "A workflow needs exactly one Trigger step.";
    assertThat(validate(new TestContent()))
        .containsExactly(new Violation("one_trigger", null, null, message));
    TestContent two =
        new TestContent().trigger("t1").trigger("t2").ticket("k").connect("t1", "next", "k");
    two.connect("t2", "next", "k");
    assertThat(validate(two))
        .containsExactly(
            new Violation("one_trigger", "t1", null, message),
            new Violation("one_trigger", "t2", null, message));
  }

  @Test
  @DisplayName("DM-E48-R1 reachable_from_trigger")
  void reachable() {
    TestContent content =
        new TestContent()
            .trigger("t")
            .ticket("k")
            .connect("t", "next", "k")
            .step("w", "wait", WAIT)
            .connect("w", "timed_out", "w");
    assertThat(validate(content))
        .containsExactly(
            new Violation(
                "reachable_from_trigger",
                "w",
                null,
                "This step cannot be reached from the Trigger."));
  }

  @Test
  @DisplayName("DM-E48-R1 no_unconnected_step")
  void unconnected() {
    assertThat(validate(new TestContent().trigger("t")))
        .containsExactly(
            new Violation(
                "no_unconnected_step", "t", null, "This step has no incoming connection."));
  }

  @Test
  @DisplayName("DM-E48-R1 condition_branch_connected on a branch and on otherwise")
  void branchConnected() {
    TestContent otherwise =
        new TestContent()
            .trigger("t")
            .step("c", "condition", CONDITION)
            .ticket("k")
            .connect("t", "next", "c")
            .connect("c", "p1", "k");
    assertThat(validate(otherwise))
        .containsExactly(
            new Violation(
                "condition_branch_connected",
                "c",
                "otherwise",
                "Output 'otherwise' is not connected."));
    TestContent branch =
        new TestContent()
            .trigger("t")
            .step("c", "condition", CONDITION)
            .ticket("k")
            .connect("t", "next", "c")
            .connect("c", "otherwise", "k");
    assertThat(validate(branch))
        .containsExactly(
            new Violation(
                "condition_branch_connected", "c", "p1", "Output 'p1' is not connected."));
    TestContent named =
        new TestContent()
            .trigger("t")
            .step(
                "c",
                "condition",
                "{\"branches\":[{\"label\":\"otherwise\",\"comparisons\":[{\"field\":"
                    + "\"severity\",\"operator\":\"equals\",\"value\":\"P1\"}]}]}")
            .connect("t", "next", "c");
    assertThat(validate(named))
        .containsExactly(
            new Violation(
                "condition_branch_connected",
                "c",
                "otherwise",
                "Output 'otherwise' is not connected."),
            new Violation(
                "parameter_valid",
                "c",
                null,
                "Branches: branch names must be different and must not be 'otherwise'"));
  }

  private static final String GUARDED =
      "An Action step needs an Approval step before it on every path, and a Recovery check step"
          + " after each of its outputs.";

  @Test
  @DisplayName("DM-E48-R1 action_guarded without an Approval before")
  void actionWithoutApproval() {
    TestContent content =
        new TestContent()
            .trigger("t")
            .step("a", "action", "{}")
            .step("r", "recovery_check", RECOVERY)
            .connect("t", "next", "a")
            .connect("a", "succeeded", "r")
            .connect("a", "failed", "r");
    assertThat(validate(content))
        .containsExactly(new Violation("action_guarded", "a", null, GUARDED));
  }

  @Test
  @DisplayName("DM-E48-R1 action_guarded with an output that ends without a Recovery check")
  void actionOutputEnds() {
    TestContent content =
        new TestContent()
            .trigger("t")
            .step("ap", "approval", APPROVAL)
            .step("a", "action", "{}")
            .step("r", "recovery_check", RECOVERY)
            .connect("t", "next", "ap")
            .connect("ap", "approved", "a")
            .connect("a", "succeeded", "r");
    assertThat(validate(content))
        .containsExactly(new Violation("action_guarded", "a", null, GUARDED));
    TestContent loop =
        new TestContent()
            .trigger("t")
            .step("ap", "approval", APPROVAL)
            .step("a", "action", "{}")
            .step("r", "recovery_check", RECOVERY)
            .step("w", "wait", WAIT)
            .connect("t", "next", "ap")
            .connect("ap", "approved", "a")
            .connect("a", "succeeded", "r")
            .connect("a", "failed", "w")
            .connect("w", "timed_out", "ap")
            .connect("w", "event_received", "r");
    assertThat(validate(loop)).containsExactly(new Violation("action_guarded", "a", null, GUARDED));
  }

  @Test
  @DisplayName("DM-E48-R1 cycle_has_wait with a cycle without and with a Wait step")
  void cycleHasWait() {
    TestContent without =
        new TestContent()
            .trigger("t")
            .ticket("k1")
            .ticket("k2")
            .connect("t", "next", "k1")
            .connect("k1", "done", "k2")
            .connect("k2", "done", "k1");
    String message = "This loop has no Wait step.";
    assertThat(validate(without))
        .containsExactly(
            new Violation("cycle_has_wait", "k1", null, message),
            new Violation("cycle_has_wait", "k2", null, message));
    TestContent with =
        new TestContent()
            .trigger("t")
            .ticket("k1")
            .step("w", "wait", WAIT)
            .connect("t", "next", "k1")
            .connect("k1", "done", "w")
            .connect("w", "timed_out", "k1");
    assertThat(validate(with)).isEmpty();
  }

  @Test
  @DisplayName("DC-TX-07 every parameter_valid problem text")
  void parameterProblems() {
    References references =
        TestContent.references(
            Map.of("old-team", new References.Named("Old Team", false)),
            Map.of("old_check", new References.Named("Old check", false)));
    TestContent content =
        new TestContent()
            .step("s1", "approval", "{\"expiry\":30}")
            .step("s2", "approval", "{\"eligible_teams\":[],\"expiry\":86401}")
            .step("s3", "approval", "{\"eligible_teams\":[\"old-team\",\"ghost\"],\"expiry\":60}")
            .step(
                "s4",
                "diagnostic",
                "{\"diagnostics\":[\"old_check\",\"disk_usage\"],\"target\":\"hypothesis_component\"}")
            .step(
                "s5",
                "condition",
                "{\"branches\":[{\"label\":\"a\",\"comparisons\":[]},{\"label\":\"a\","
                    + "\"comparisons\":[{\"field\":\"severity\",\"operator\":\"in\","
                    + "\"value\":[\"P1\",\"P9\",\"P9\"]},{\"field\":\"owner_team\","
                    + "\"operator\":\"equals\",\"value\":null},{\"field\":\"alert_count\","
                    + "\"operator\":\"greater_than\",\"value\":-1},{\"field\":\"affected_services\","
                    + "\"operator\":\"contains\",\"value\":\"svc-gone\"}]}]}")
            .step("s6", "notification", "{\"recipients\":[\"named_teams\"]}")
            .step("s7", "escalation", "{\"mode\":\"wait_for_acknowledgement\",\"timer\":\"\"}");
    List<String> messages =
        Validation.of(content.json(), references).stream()
            .filter(violation -> violation.rule().equals("parameter_valid"))
            .map(violation -> violation.stepId() + " " + violation.message())
            .toList();
    assertThat(messages)
        .containsExactly(
            "s1 Eligible teams: a value is needed",
            "s1 Expiry: must be from 60 to 86,400",
            "s2 Eligible teams: at least one is needed",
            "s2 Expiry: must be from 60 to 86,400",
            "s3 Eligible teams: 'Old Team' is not an active team",
            "s3 Eligible teams: 'ghost' is not an active team",
            "s4 Diagnostics: 'Old check' is not an active diagnostic",
            "s5 Branches: branch names must be different and must not be 'otherwise'",
            "s5 Branches: at least one is needed",
            "s5 Branches: 'P9' is not a valid value for Severity",
            "s5 Branches: 'none' is not a valid value for Owner team",
            "s5 Branches: '-1' is not a valid value for Number of alerts",
            "s5 Branches: 'svc-gone' is not a valid value for Affected services",
            "s6 Named teams: a value is needed",
            "s7 Timer: a value is needed");
  }

  @Test
  @DisplayName("DM-E48-R1 violations come in rule, step and parameter order")
  void order() {
    TestContent content =
        new TestContent()
            .step("x", "approval", "{\"expiry\":10}")
            .step("a", "action", "{}")
            .ticket("k1")
            .ticket("k2")
            .connect("a", "succeeded", "k1")
            .connect("k1", "done", "k2")
            .connect("k2", "done", "k1");
    assertThat(validate(content).stream().map(v -> v.rule() + " " + v.stepId()).toList())
        .containsExactly(
            "one_trigger null",
            "no_unconnected_step x",
            "no_unconnected_step a",
            "action_guarded a",
            "cycle_has_wait k1",
            "cycle_has_wait k2",
            "parameter_valid x",
            "parameter_valid x");
    assertThat(validate(content).getLast().message())
        .isEqualTo("Expiry: must be from 60 to 86,400");
  }

  @Test
  @DisplayName("SL-WE-08 each violation names the step it concerns, and the Condition output")
  void violationsNameTheirStep() {
    TestContent content =
        new TestContent()
            .trigger("t")
            .step("c", "condition", CONDITION)
            .step("x", "approval", "{\"eligible_teams\":[\"db-ops\"]}")
            .connect("t", "next", "c")
            .connect("c", "p1", "x");
    assertThat(validate(content))
        .containsExactly(
            new Violation(
                "condition_branch_connected",
                "c",
                "otherwise",
                "Output 'otherwise' is not connected."),
            new Violation("parameter_valid", "x", null, "Expiry: a value is needed"));
  }
}
