package vigil.workflows;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import vigil.shared.Actor;
import vigil.shared.TenantId;
import vigil.shared.VigilError;
import vigil.workflows.api.DraftState;
import vigil.workflows.api.OpenedDraft;
import vigil.workflows.api.WorkflowDraftView;
import vigil.workflows.api.WorkflowService;
import vigil.workflows.api.WorkflowVersionPublished;
import vigil.workflows.api.WorkflowVersionView;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DraftIT {

  private DemoWorkflowFixture fixture;
  private WorkflowService workflows;
  private TenantId tenant;
  private UUID admin;

  @BeforeAll
  void start() {
    fixture = new DemoWorkflowFixture("draft.test");
    workflows = fixture.workflows;
    tenant = fixture.tenant();
    admin = fixture.userId(tenant, "admin");
  }

  @AfterAll
  void stop() {
    fixture.close();
  }

  private static JsonNode tree(String json) {
    return DemoContents.JSON.readTree(json);
  }

  @Test
  @DisplayName(
      "DM-SM-06 opening starts a draft from the active version, revision 1, and opens it again")
  void open() {
    TenantId fresh = fixture.tenant();
    UUID user = fixture.userId(fresh, "admin");
    assertThat(workflows.draft(fresh)).isEmpty();
    WorkflowVersionView active = workflows.activeVersion(fresh).orElseThrow();
    OpenedDraft opened = workflows.openDraft(fresh, user);
    assertThat(opened.created()).isTrue();
    WorkflowDraftView draft = opened.draft();
    assertThat(draft.revision()).isEqualTo(1);
    assertThat(draft.state()).isEqualTo(DraftState.OPEN);
    assertThat(draft.baseVersionId()).isEqualTo(active.id());
    assertThat(draft.workflowId()).isEqualTo(active.workflowId());
    assertThat(tree(draft.contentJson())).isEqualTo(tree(active.contentJson()));
    assertThat(draft.createdBy()).isEqualTo(Actor.user(user));
    assertThat(draft.updatedBy()).isEqualTo(Actor.user(user));
    assertThat(draft.publishedVersionId()).isNull();
    OpenedDraft again = workflows.openDraft(fresh, user);
    assertThat(again.created()).isFalse();
    assertThat(again.draft()).isEqualTo(draft);
    assertThat(workflows.draft(fresh)).contains(draft);
  }

  @Test
  @DisplayName("DM-E46-R1 one open draft per workflow")
  void oneOpenDraft() throws Exception {
    TenantId fresh = fixture.tenant();
    UUID user = fixture.userId(fresh, "admin");
    CountDownLatch go = new CountDownLatch(1);
    List<CompletableFuture<OpenedDraft>> opens = new ArrayList<>();
    for (int i = 0; i < 2; i++) {
      opens.add(
          CompletableFuture.supplyAsync(
              () -> {
                try {
                  go.await();
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                  throw new IllegalStateException(e);
                }
                return workflows.openDraft(fresh, user);
              }));
    }
    go.countDown();
    OpenedDraft first = opens.get(0).get();
    OpenedDraft second = opens.get(1).get();
    assertThat(first.draft().id()).isEqualTo(second.draft().id());
    assertThat(List.of(first.created(), second.created())).containsExactlyInAnyOrder(true, false);
    assertThat(
            fixture
                .postgres
                .sql("SELECT count(*) FROM workflows.workflow_draft WHERE tenant_id = :t")
                .param("t", fresh.value())
                .query(Long.class)
                .single())
        .isEqualTo(1);
  }

  @Test
  @DisplayName("SL-WE-07 a save makes the next revision and leaves the active version unchanged")
  void save() {
    WorkflowVersionView active = workflows.activeVersion(tenant).orElseThrow();
    WorkflowDraftView draft = workflows.openDraft(tenant, admin).draft();
    ObjectNode content = DemoContents.version2();
    ObjectNode approve = DemoContents.step(content, "s-approve");
    ((ObjectNode) approve.get("parameters")).putNull("expiry");
    ObjectNode condition = DemoContents.step(content, "s-severity");
    ((ObjectNode) condition.get("parameters").get("branches").get(0).get("comparisons").get(0))
        .put("operator", "in");
    long revision = workflows.saveDraft(tenant, admin, draft.revision(), json(content));
    assertThat(revision).isEqualTo(draft.revision() + 1);
    WorkflowDraftView saved = workflows.draft(tenant).orElseThrow();
    assertThat(saved.revision()).isEqualTo(revision);
    assertThat(saved.updatedBy()).isEqualTo(Actor.user(admin));
    ObjectNode stored = DemoContents.version2();
    ((ObjectNode) DemoContents.step(stored, "s-approve").get("parameters")).remove("expiry");
    ObjectNode comparison =
        (ObjectNode)
            DemoContents.step(stored, "s-severity")
                .get("parameters")
                .get("branches")
                .get(0)
                .get("comparisons")
                .get(0);
    comparison.put("operator", "in");
    comparison.putArray("value").add("P1");
    assertThat(tree(saved.contentJson())).isEqualTo(stored);
    assertThat(workflows.activeVersion(tenant)).contains(active);
    assertThat(workflows.versions(tenant)).containsExactly(active);
    long next = workflows.saveDraft(tenant, admin, revision, json(DemoContents.version1()));
    assertThat(next).isEqualTo(revision + 1);
    assertThat(tree(workflows.draft(tenant).orElseThrow().contentJson()))
        .isEqualTo(DemoContents.version1());
  }

  @Test
  @DisplayName("DM-E-46 a save with an old revision is refused")
  void oldRevision() {
    TenantId fresh = fixture.tenant();
    UUID user = fixture.userId(fresh, "admin");
    String content = json(DemoContents.version1());
    assertThatThrownBy(() -> workflows.saveDraft(fresh, user, 1, content))
        .isInstanceOfSatisfying(
            VigilError.class, e -> assertThat(e.code()).isEqualTo(VigilError.Code.CONFLICT));
    workflows.openDraft(fresh, user);
    assertThat(workflows.saveDraft(fresh, user, 1, content)).isEqualTo(2);
    for (long old : List.of(1L, 3L)) {
      assertThatThrownBy(() -> workflows.saveDraft(fresh, user, old, content))
          .isInstanceOfSatisfying(
              VigilError.class, e -> assertThat(e.code()).isEqualTo(VigilError.Code.CONFLICT));
    }
    assertThat(workflows.draft(fresh).orElseThrow().revision()).isEqualTo(2);
  }

  /** A content of a Trigger, a Ticket and a third step {@code x} to change. */
  private static ObjectNode small(String xType, String xParameters) {
    return new TestContent()
        .trigger("t")
        .ticket("k")
        .step("x", xType, xParameters)
        .connect("t", "next", "k")
        .node();
  }

  private List<String> problems(String content) {
    long revision = workflows.openDraft(tenant, admin).draft().revision();
    try {
      workflows.saveDraft(tenant, admin, revision, content);
    } catch (VigilError e) {
      assertThat(e.code()).isEqualTo(VigilError.Code.BAD_REQUEST);
      @SuppressWarnings("unchecked")
      List<String> problems = (List<String>) e.details().get("problems");
      assertThat(workflows.draft(tenant).orElseThrow().revision()).isEqualTo(revision);
      return problems;
    }
    throw new AssertionError("the save was not refused: " + content);
  }

  private List<String> problems(Consumer<ObjectNode> change) {
    ObjectNode content = small("ticket", "{\"operation\":\"create\"}");
    change.accept(content);
    return problems(json(content));
  }

  private List<String> stepProblems(String type, String parameters) {
    return problems(json(small(type, parameters)));
  }

  private static ObjectNode x(ObjectNode content) {
    return (ObjectNode) content.get("steps").get(2);
  }

  private static String branches(String comparison) {
    return "{\"branches\":[{\"label\":\"p1\",\"comparisons\":[" + comparison + "]}]}";
  }

  @Test
  @DisplayName("DM-V-05 a save refuses content the editor cannot send")
  void malformed() {
    assertThat(problems("[]")).containsExactly("content: not an object");
    assertThat(problems("{\"steps\":")).containsExactly("content: not an object");
    assertThat(
            problems(
                c -> {
                  c.remove("steps");
                  c.putArray("connections");
                }))
        .containsExactly("steps: not a list");
    assertThat(problems(c -> c.put("connections", "x"))).containsExactly("connections: not a list");
    assertThat(problems(c -> ((ArrayNode) c.get("steps")).set(2, tree("\"x\""))))
        .containsExactly("steps[2]: not an object");
    assertThat(problems(c -> x(c).put("step_id", "a b")))
        .containsExactly("steps[2].step_id: not a key");
    assertThat(problems(c -> x(c).put("step_id", "k")))
        .containsExactly("steps[2].step_id: used more than once");
    assertThat(problems(c -> x(c).put("type", "script")))
        .containsExactly("steps[2].type: not a step type");
    assertThat(problems(c -> x(c).put("label", "")))
        .containsExactly("steps[2].label: must be 1 to 60 characters");
    assertThat(problems(c -> x(c).put("label", "x".repeat(61))))
        .containsExactly("steps[2].label: must be 1 to 60 characters");
    assertThat(problems(c -> ((ObjectNode) x(c).get("position")).put("x", 1.5)))
        .containsExactly("steps[2].position: x and y must be integers");
    assertThat(problems(c -> x(c).put("parameters", "x")))
        .containsExactly("steps[2].parameters: not an object");
    assertThat(stepProblems("ticket", "{\"operation\":\"close\",\"foo\":1}"))
        .containsExactly(
            "steps[2].parameters.foo: not a parameter of ticket",
            "steps[2].parameters.operation: one of create, resolve");
    assertThat(stepProblems("approval", "{\"eligible_teams\":\"db-ops\",\"expiry\":\"900\"}"))
        .containsExactly(
            "steps[2].parameters.eligible_teams: not a list",
            "steps[2].parameters.expiry: not an integer");
    assertThat(stepProblems("approval", "{\"eligible_teams\":[\"db-ops\",\"db-ops\",\"a b\"]}"))
        .containsExactly(
            "steps[2].parameters.eligible_teams[1]: used more than once",
            "steps[2].parameters.eligible_teams[2]: not a key");
    assertThat(stepProblems("approval", "{\"expiry_s\":900}"))
        .containsExactly("steps[2].parameters.expiry_s: not a parameter of approval");
    assertThat(stepProblems("notification", "{\"recipients\":[\"everyone\"]}"))
        .containsExactly(
            "steps[2].parameters.recipients[0]: one of owner_team, informed_parties, named_teams");
    assertThat(stepProblems("condition", "{\"branches\":{}}"))
        .containsExactly("steps[2].parameters.branches: not a list");
    assertThat(stepProblems("condition", "{\"branches\":[1,{\"label\":5}]}"))
        .containsExactly(
            "steps[2].parameters.branches[0]: not an object",
            "steps[2].parameters.branches[1].label: not a key",
            "steps[2].parameters.branches[1].comparisons: not a list");
    assertThat(
            stepProblems(
                "condition",
                "{\"branches\":[{\"label\":\"Critical service!\",\"comparisons\":[]}]}"))
        .containsExactly("steps[2].parameters.branches[0].label: not a key");
    String at = "steps[2].parameters.branches[0].comparisons[0]";
    assertThat(stepProblems("condition", branches("1"))).containsExactly(at + ": not an object");
    assertThat(stepProblems("condition", branches("{\"field\":\"colour\",\"operator\":\"is\"}")))
        .containsExactly(at + ".field: not a condition field");
    assertThat(
            stepProblems(
                "condition",
                branches("{\"field\":\"severity\",\"operator\":\"contains\",\"value\":\"P1\"}")))
        .containsExactly(at + ".operator: not an operator of severity");
    assertThat(
            stepProblems(
                "condition",
                branches("{\"field\":\"severity\",\"operator\":\"equals\",\"value\":[\"P1\"]}")))
        .containsExactly(at + ".value: one value");
    assertThat(
            stepProblems(
                "condition",
                branches("{\"field\":\"severity\",\"operator\":\"in\",\"value\":[\"P1\",5]}")))
        .containsExactly(at + ".value: not a text");
    assertThat(
            stepProblems(
                "condition",
                branches("{\"field\":\"alert_count\",\"operator\":\"equals\",\"value\":\"5\"}")))
        .containsExactly(at + ".value: not an integer");
    assertThat(
            stepProblems(
                "condition",
                branches("{\"field\":\"acknowledged\",\"operator\":\"is\",\"value\":\"yes\"}")))
        .containsExactly(at + ".value: true or false");
    assertThat(problems(c -> ((ArrayNode) c.get("connections")).add("x")))
        .containsExactly("connections[1]: not an object");
    assertThat(
            problems(
                c ->
                    ((ArrayNode) c.get("connections"))
                        .addObject()
                        .put("from_step_id", "nope")
                        .put("from_output", "next")
                        .put("to_step_id", "gone")))
        .containsExactly(
            "connections[1].from_step_id: not a step", "connections[1].to_step_id: not a step");
    assertThat(
            problems(
                c ->
                    ((ArrayNode) c.get("connections"))
                        .addObject()
                        .put("from_step_id", "k")
                        .put("from_output", "approved")
                        .put("to_step_id", "x")))
        .containsExactly("connections[1].from_output: not an output of k");
    assertThat(
            problems(
                c ->
                    ((ArrayNode) c.get("connections"))
                        .addObject()
                        .put("from_step_id", "t")
                        .put("from_output", "next")
                        .put("to_step_id", "x")))
        .containsExactly("connections[1]: a second connection from t next");
    long revision = workflows.openDraft(tenant, admin).draft().revision();
    String unfinished = json(small("approval", "{\"eligible_teams\":[],\"expiry\":null}"));
    assertThat(workflows.saveDraft(tenant, admin, revision, unfinished)).isEqualTo(revision + 1);
  }

  @Test
  @DisplayName("DM-C-07 opening and saving write no audit event and publish no event")
  void noAuditNoEvent() {
    TenantId fresh = fixture.tenant();
    UUID user = fixture.userId(fresh, "admin");
    long audit = fixture.auditEvents(fresh);
    long publications = fixture.publications(WorkflowVersionPublished.class.getName(), "");
    long ofTenant =
        fixture
            .postgres
            .sql("SELECT count(*) FROM platform.event_publication WHERE serialized_event LIKE :t")
            .param("t", "%" + fresh.value() + "%")
            .query(Long.class)
            .single();
    WorkflowDraftView draft = workflows.openDraft(fresh, user).draft();
    workflows.openDraft(fresh, user);
    workflows.saveDraft(fresh, user, draft.revision(), json(DemoContents.version2()));
    assertThat(fixture.auditEvents(fresh)).isEqualTo(audit);
    assertThat(fixture.publications(WorkflowVersionPublished.class.getName(), ""))
        .isEqualTo(publications);
    assertThat(
            fixture
                .postgres
                .sql(
                    "SELECT count(*) FROM platform.event_publication WHERE serialized_event"
                        + " LIKE :t")
                .param("t", "%" + fresh.value() + "%")
                .query(Long.class)
                .single())
        .isEqualTo(ofTenant);
  }

  @Test
  @DisplayName("PM-M11-03 users without edit_workflow cannot open or save")
  void permission() {
    TenantId fresh = fixture.tenant();
    String content = json(DemoContents.version2());
    for (String username : List.of("presenter", "noc-l1", "dbops-lead")) {
      UUID user = fixture.userId(fresh, username);
      assertThatThrownBy(() -> workflows.openDraft(fresh, user))
          .isInstanceOfSatisfying(
              VigilError.class, e -> assertThat(e.code()).isEqualTo(VigilError.Code.FORBIDDEN));
      assertThatThrownBy(() -> workflows.saveDraft(fresh, user, 1, content))
          .isInstanceOfSatisfying(
              VigilError.class, e -> assertThat(e.code()).isEqualTo(VigilError.Code.FORBIDDEN));
    }
    assertThat(workflows.draft(fresh)).isEmpty();
    UUID admin = fixture.userId(fresh, "admin");
    workflows.openDraft(fresh, admin);
    UUID presenter = fixture.userId(fresh, "presenter");
    assertThatThrownBy(() -> workflows.saveDraft(fresh, presenter, 1, content))
        .isInstanceOf(VigilError.class);
    assertThat(workflows.draft(fresh).orElseThrow().revision()).isEqualTo(1);
  }

  private static String json(JsonNode node) {
    return DemoContents.JSON.writeValueAsString(node);
  }
}
