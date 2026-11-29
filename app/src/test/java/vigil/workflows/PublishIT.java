package vigil.workflows;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;
import vigil.engine.EngineFixture;
import vigil.shared.Actor;
import vigil.shared.TenantId;
import vigil.shared.VigilError;
import vigil.workflows.api.DraftState;
import vigil.workflows.api.VersionOrigin;
import vigil.workflows.api.WorkflowDraftView;
import vigil.workflows.api.WorkflowService;
import vigil.workflows.api.WorkflowVersionPublished;
import vigil.workflows.api.WorkflowVersionView;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PublishIT {

  private static final String ADDED = "Added 'DB Ops second approval'";
  private static final String TIMER = "Changed 'Wait for acknowledgement' (timer 600 s → 120 s)";
  private static final String CONNECTIONS = "Changed 'DB Ops approval' (outgoing connections)";

  private DemoWorkflowFixture fixture;
  private WorkflowService workflows;
  private TenantId tenant;
  private UUID admin;
  private WorkflowVersionView version1;
  private WorkflowVersionView version2;
  private WorkflowDraftView draft;

  @BeforeAll
  void start() {
    fixture = new DemoWorkflowFixture("publish.test");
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

  private static String json(JsonNode node) {
    return DemoContents.JSON.writeValueAsString(node);
  }

  private static List<String> details(WorkflowVersionView version) {
    return tree(version.changeListJson())
        .valueStream()
        .map(line -> line.get("details").stringValue())
        .toList();
  }

  private List<Map<String, Object>> validations(TenantId tenantId, UUID draftId) {
    return fixture
        .postgres
        .sql(
            "SELECT draft_revision, valid, violations::text AS violations"
                + " FROM workflows.validation_result WHERE tenant_id = :t AND draft_id = :d"
                + " ORDER BY validated_at, draft_revision")
        .param("t", tenantId.value())
        .param("d", draftId)
        .query()
        .listOfRows();
  }

  private Map<String, Object> lastAudit(TenantId tenantId) {
    return fixture
        .postgres
        .sql(
            "SELECT actor_kind, actor_user_id, event_type, subject_type, subject_id, summary,"
                + " details::text AS details FROM audit.audit_event WHERE tenant_id = :t"
                + " ORDER BY sequence DESC LIMIT 1")
        .param("t", tenantId.value())
        .query()
        .singleRow();
  }

  /** Opens a draft, applies the draft changes to its content and saves it; the saved draft. */
  private WorkflowDraftView draftWithChanges(TenantId tenantId, UUID user) {
    WorkflowDraftView open = workflows.openDraft(tenantId, user).draft();
    ObjectNode changed = DemoContents.apply((ObjectNode) tree(open.contentJson()));
    workflows.saveDraft(tenantId, user, open.revision(), json(changed));
    return workflows.draft(tenantId).orElseThrow();
  }

  private static void assertCode(Runnable call, VigilError.Code code) {
    assertThatThrownBy(call::run)
        .isInstanceOfSatisfying(VigilError.class, e -> assertThat(e.code()).isEqualTo(code));
  }

  @Test
  @Order(1)
  @DisplayName("DD-K-07 version 2 from the draft changes through the product")
  void version2() {
    version1 = workflows.activeVersion(tenant).orElseThrow();
    assertThat(version1.number()).isEqualTo(1);
    assertThat(tree(version1.contentJson())).isEqualTo(DemoContents.version1());
    draft = draftWithChanges(tenant, admin);
    assertThat(draft.revision()).isEqualTo(2);
    version2 = workflows.publishDraft(tenant, admin, draft.revision());
    assertThat(version2.number()).isEqualTo(2);
    assertThat(version2.origin()).isEqualTo(VersionOrigin.DRAFT);
    assertThat(version2.originRef()).isEqualTo(draft.id());
    assertThat(version2.publishedBy()).isEqualTo(Actor.user(admin));
    assertThat(tree(version2.contentJson())).isEqualTo(DemoContents.version2());
    assertThat(details(version2)).containsExactly(ADDED, TIMER, CONNECTIONS);
    assertThat(
            tree(version2.changeListJson())
                .valueStream()
                .map(
                    line ->
                        line.get("step_id").stringValue() + " " + line.get("change").stringValue())
                .toList())
        .containsExactly("s-approve-2 added", "s-wait-ack changed", "s-approve changed");
    assertThat(workflows.activeVersion(tenant).orElseThrow().id()).isEqualTo(version2.id());
    Map<String, Object> published = draftRow(tenant, draft.id());
    assertThat(published.get("state")).isEqualTo("published");
    assertThat(published.get("published_version_id")).isEqualTo(version2.id());
    assertThat(workflows.draft(tenant)).isEmpty();
    assertThat(validations(tenant, draft.id()))
        .containsExactly(Map.of("draft_revision", 2L, "valid", true, "violations", "[]"));
    assertThat(workflows.versions(tenant).stream().map(WorkflowVersionView::number).toList())
        .containsExactly(2L, 1L);
  }

  private Map<String, Object> draftRow(TenantId tenantId, UUID draftId) {
    return fixture
        .postgres
        .sql(
            "SELECT state, published_version_id FROM workflows.workflow_draft"
                + " WHERE tenant_id = :t AND id = :id")
        .param("t", tenantId.value())
        .param("id", draftId)
        .query()
        .singleRow();
  }

  @Test
  @Order(2)
  @DisplayName("DC-TX-10 the publish is audited")
  void audited() {
    Map<String, Object> audit = lastAudit(tenant);
    assertThat(audit.get("event_type")).isEqualTo("configuration_changed");
    assertThat(audit.get("actor_kind")).isEqualTo("user");
    assertThat(audit.get("actor_user_id")).isEqualTo(admin);
    assertThat(audit.get("subject_type")).isEqualTo("WorkflowVersion");
    assertThat(audit.get("subject_id")).isEqualTo(version2.id());
    assertThat(audit.get("summary")).isEqualTo("Workflow version 2 published from a draft.");
    assertThat(tree((String) audit.get("details")))
        .isEqualTo(
            tree(
                "{\"area\":\"workflows\",\"before\":{\"name\":\"Incident handling\","
                    + "\"active_version_id\":\""
                    + version1.id()
                    + "\",\"active_version_number\":1},\"after\":{\"name\":\"Incident handling\","
                    + "\"active_version_id\":\""
                    + version2.id()
                    + "\",\"active_version_number\":2}}"));
  }

  @Test
  @Order(3)
  @DisplayName("AR-E-12 a publish announces the new version once")
  void announced() {
    EngineFixture.await(
        () ->
            fixture.publications(WorkflowVersionPublished.class.getName(), version2.id().toString())
                == 1);
    assertThat(
            fixture.publications(
                WorkflowVersionPublished.class.getName(), tenant.value().toString()))
        .isEqualTo(1);
  }

  @Test
  @Order(4)
  @DisplayName("SL-B-03 rollback from 2 to 1 creates version 3")
  void rollback() {
    long audits = fixture.auditEvents(tenant);
    WorkflowVersionView version3 = workflows.rollback(tenant, admin, 1);
    assertThat(version3.number()).isEqualTo(3);
    assertThat(version3.origin()).isEqualTo(VersionOrigin.ROLLBACK);
    assertThat(version3.originRef()).isEqualTo(version1.id());
    assertThat(tree(version3.contentJson())).isEqualTo(tree(version1.contentJson()));
    assertThat(details(version3))
        .containsExactly(
            "Changed 'Wait for acknowledgement' (timer 120 s → 600 s)",
            CONNECTIONS,
            "Removed 'DB Ops second approval'");
    assertThat(workflows.activeVersion(tenant).orElseThrow().id()).isEqualTo(version3.id());
    assertThat(fixture.auditEvents(tenant)).isEqualTo(audits + 1);
    Map<String, Object> audit = lastAudit(tenant);
    assertThat(audit.get("summary"))
        .isEqualTo("Workflow version 3 published (rollback to version 1).");
    assertThat(audit.get("subject_id")).isEqualTo(version3.id());
    JsonNode details = tree((String) audit.get("details"));
    assertThat(details.get("before").get("active_version_number").longValue()).isEqualTo(2);
    assertThat(details.get("after").get("active_version_number").longValue()).isEqualTo(3);
    EngineFixture.await(
        () ->
            fixture.publications(WorkflowVersionPublished.class.getName(), version3.id().toString())
                == 1);
    assertThat(workflows.versions(tenant).stream().map(WorkflowVersionView::number).toList())
        .containsExactly(3L, 2L, 1L);
  }

  @Test
  @Order(5)
  @DisplayName(
      "PM-M11-06 a rollback to the active version is refused and an unknown version is not found")
  void rollbackRefused() {
    long active = workflows.activeVersion(tenant).orElseThrow().number();
    assertCode(() -> workflows.rollback(tenant, admin, active), VigilError.Code.CONFLICT);
    assertCode(() -> workflows.rollback(tenant, admin, 99), VigilError.Code.NOT_FOUND);
    assertThat(workflows.activeVersion(tenant).orElseThrow().number()).isEqualTo(active);
    assertThat(workflows.versions(tenant)).hasSize((int) active);
  }

  @Test
  @Order(6)
  @DisplayName("PM-M11-04 a draft with violations is not published")
  void violations() {
    TenantId fresh = fixture.tenant();
    UUID user = fixture.userId(fresh, "admin");
    WorkflowDraftView open = workflows.openDraft(fresh, user).draft();
    ObjectNode content = (ObjectNode) tree(open.contentJson());
    ((ObjectNode) DemoContents.step(content, "s-approve").get("parameters"))
        .put("expiry", 30)
        .putArray("eligible_teams");
    workflows.saveDraft(fresh, user, open.revision(), json(content));
    long audits = fixture.auditEvents(fresh);
    assertThatThrownBy(() -> workflows.publishDraft(fresh, user, 2))
        .isInstanceOfSatisfying(
            VigilError.class,
            e -> {
              assertThat(e.code()).isEqualTo(VigilError.Code.INVALID);
              assertThat(e.message()).isEqualTo("The draft has 2 problems. Fix them to publish.");
              assertThat(tree(DemoContents.JSON.writeValueAsString(e.details().get("violations"))))
                  .isEqualTo(
                      tree(
                          "[{\"rule\":\"parameter_valid\",\"step_id\":\"s-approve\",\"output\":null,"
                              + "\"message\":\"Eligible teams: at least one is needed\"},"
                              + "{\"rule\":\"parameter_valid\",\"step_id\":\"s-approve\","
                              + "\"output\":null,\"message\":\"Expiry: must be from 60 to"
                              + " 86,400\"}]"));
            });
    assertThat(workflows.versions(fresh)).hasSize(1);
    assertThat(workflows.draft(fresh).orElseThrow().state()).isEqualTo(DraftState.OPEN);
    assertThat(fixture.auditEvents(fresh)).isEqualTo(audits);
    List<Map<String, Object>> results = validations(fresh, open.id());
    assertThat(results).hasSize(1);
    assertThat(results.getFirst().get("valid")).isEqualTo(false);
    assertThat(results.getFirst().get("draft_revision")).isEqualTo(2L);
    assertThat(tree((String) results.getFirst().get("violations"))).hasSize(2);
    ((ObjectNode) DemoContents.step(content, "s-approve").get("parameters")).put("expiry", 900);
    workflows.saveDraft(fresh, user, 2, json(content));
    assertThatThrownBy(() -> workflows.publishDraft(fresh, user, 3))
        .isInstanceOfSatisfying(
            VigilError.class,
            e ->
                assertThat(e.message()).isEqualTo("The draft has 1 problem. Fix them to publish."));
  }

  @Test
  @Order(7)
  @DisplayName("DM-R-68 the publish validates the current revision")
  void currentRevision() throws Exception {
    TenantId fresh = fixture.tenant();
    UUID user = fixture.userId(fresh, "admin");
    WorkflowDraftView saved = draftWithChanges(fresh, user);
    assertCode(() -> workflows.publishDraft(fresh, user, 1), VigilError.Code.CONFLICT);
    DataSource app = fixture.app.database().appDataSource();
    JdbcClient db = JdbcClient.create(app);
    TransactionTemplate holder = new TransactionTemplate(new DataSourceTransactionManager(app));
    CountDownLatch locked = new CountDownLatch(1);
    CompletableFuture<Void> save =
        CompletableFuture.runAsync(
            () ->
                holder.executeWithoutResult(
                    status -> {
                      db.sql("SELECT id FROM workflows.workflow WHERE tenant_id = :t FOR UPDATE")
                          .param("t", fresh.value())
                          .query(UUID.class)
                          .single();
                      locked.countDown();
                      EngineFixture.await(() -> validations(fresh, saved.id()).size() == 1);
                      db.sql(
                              "UPDATE workflows.workflow_draft SET revision = revision + 1"
                                  + " WHERE tenant_id = :t AND id = :id")
                          .param("t", fresh.value())
                          .param("id", saved.id())
                          .update();
                    }));
    assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
    CompletableFuture<WorkflowVersionView> publish =
        CompletableFuture.supplyAsync(() -> workflows.publishDraft(fresh, user, saved.revision()));
    save.get(30, TimeUnit.SECONDS);
    assertThatThrownBy(() -> publish.get(30, TimeUnit.SECONDS))
        .isInstanceOf(ExecutionException.class)
        .cause()
        .isInstanceOfSatisfying(
            VigilError.class, e -> assertThat(e.code()).isEqualTo(VigilError.Code.CONFLICT));
    assertThat(validations(fresh, saved.id()))
        .containsExactly(Map.of("draft_revision", 2L, "valid", true, "violations", "[]"));
    assertThat(workflows.versions(fresh)).hasSize(1);
    assertThat(workflows.draft(fresh).orElseThrow().revision()).isEqualTo(3);
    assertThat(workflows.publishDraft(fresh, user, 3).number()).isEqualTo(2);
    assertThat(validations(fresh, saved.id())).hasSize(2);
  }

  @Test
  @Order(8)
  @DisplayName(
      "DM-SM-06 a rollback leaves an open draft as it is, and its later publish compares with the active version")
  void rollbackWithOpenDraft() {
    TenantId fresh = fixture.tenant();
    UUID user = fixture.userId(fresh, "admin");
    WorkflowDraftView first = draftWithChanges(fresh, user);
    workflows.publishDraft(fresh, user, first.revision());
    WorkflowDraftView second = workflows.openDraft(fresh, user).draft();
    ObjectNode content = (ObjectNode) tree(second.contentJson());
    ((ObjectNode) DemoContents.step(content, "s-wait-ack").get("parameters")).put("timer", 300);
    workflows.saveDraft(fresh, user, second.revision(), json(content));
    WorkflowDraftView before = workflows.draft(fresh).orElseThrow();
    WorkflowVersionView version3 = workflows.rollback(fresh, user, 1);
    assertThat(version3.number()).isEqualTo(3);
    assertThat(workflows.draft(fresh)).contains(before);
    WorkflowVersionView version4 = workflows.publishDraft(fresh, user, before.revision());
    assertThat(version4.number()).isEqualTo(4);
    assertThat(tree(version4.contentJson())).isEqualTo(content);
    assertThat(details(version4))
        .containsExactly(
            ADDED, "Changed 'Wait for acknowledgement' (timer 600 s → 300 s)", CONNECTIONS);
  }

  @Test
  @Order(9)
  @DisplayName("PM-M11-05 users without publish_workflow cannot publish or roll back")
  void permission() {
    TenantId fresh = fixture.tenant();
    WorkflowDraftView open = draftWithChanges(fresh, fixture.userId(fresh, "admin"));
    for (String username : List.of("presenter", "noc-l1", "dbops-engineer", "dbops-lead")) {
      UUID user = fixture.userId(fresh, username);
      assertCode(
          () -> workflows.publishDraft(fresh, user, open.revision()), VigilError.Code.FORBIDDEN);
      assertCode(() -> workflows.rollback(fresh, user, 1), VigilError.Code.FORBIDDEN);
    }
    assertThat(workflows.versions(fresh)).hasSize(1);
    assertThat(validations(fresh, open.id())).isEmpty();
    assertThat(workflows.draft(fresh).orElseThrow().state()).isEqualTo(DraftState.OPEN);
  }

  @Test
  @Order(10)
  @DisplayName(
      "SL-WE-09 the version history holds who published each version, when, and its changes")
  void history() {
    List<WorkflowVersionView> versions = workflows.versions(tenant);
    assertThat(versions.stream().map(WorkflowVersionView::origin).toList())
        .containsExactly(VersionOrigin.ROLLBACK, VersionOrigin.DRAFT, VersionOrigin.SEED);
    assertThat(versions.get(0).publishedBy()).isEqualTo(Actor.user(admin));
    assertThat(versions.get(1).publishedBy()).isEqualTo(Actor.user(admin));
    assertThat(versions.get(2).publishedBy()).isEqualTo(Actor.module("vigil-setup"));
    assertThat(versions.get(0).publishedAt()).isAfterOrEqualTo(versions.get(1).publishedAt());
    assertThat(details(versions.get(1))).containsExactly(ADDED, TIMER, CONNECTIONS);
    assertThat(details(versions.get(2))).isEmpty();
  }

  @Test
  @Order(11)
  @DisplayName("DM-E-48 every validation the service runs is stored with its draft revision")
  void validationsStored() {
    TenantId fresh = fixture.tenant();
    UUID user = fixture.userId(fresh, "admin");
    WorkflowDraftView open = workflows.openDraft(fresh, user).draft();
    ObjectNode content = (ObjectNode) tree(open.contentJson());
    ((ObjectNode) DemoContents.step(content, "s-approve").get("parameters")).remove("expiry");
    workflows.saveDraft(fresh, user, 1, json(content));
    for (int i = 0; i < 2; i++) {
      assertCode(() -> workflows.publishDraft(fresh, user, 2), VigilError.Code.INVALID);
    }
    workflows.saveDraft(fresh, user, 2, open.contentJson());
    workflows.publishDraft(fresh, user, 3);
    List<Map<String, Object>> results = validations(fresh, open.id());
    assertThat(results.stream().map(r -> r.get("draft_revision") + " " + r.get("valid")).toList())
        .containsExactly("2 false", "2 false", "3 true");
  }

  @Test
  @Order(12)
  @DisplayName("PM-EV-13 every published version, from a draft or a rollback, is announced")
  void everyVersionAnnounced() {
    for (WorkflowVersionView version : workflows.versions(tenant)) {
      long expected = version.origin() == VersionOrigin.SEED ? 0 : 1;
      EngineFixture.await(
          () ->
              fixture.publications(
                      WorkflowVersionPublished.class.getName(), version.id().toString())
                  == expected);
    }
  }
}
