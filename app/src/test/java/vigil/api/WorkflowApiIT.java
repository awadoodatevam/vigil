package vigil.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;
import vigil.identity.api.Permission;
import vigil.shared.TenantId;
import vigil.testsupport.ApiClient;
import vigil.testsupport.ApiClient.Request;
import vigil.testsupport.ApiClient.Response;
import vigil.testsupport.TestTenants;
import vigil.workflows.DemoContents;
import vigil.workflows.DemoWorkflowFixture;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class WorkflowApiIT {

  private static final String HOST = "workflow-api.test";
  private static final String EMPTY_HOST = "no-workflow.test";

  private DemoWorkflowFixture fixture;
  private ApiClient client;
  private TenantId tenant;

  @BeforeAll
  void start() {
    fixture = new DemoWorkflowFixture(HOST);
    tenant = fixture.tenant();
    client = new ApiClient(fixture.app);
  }

  @AfterAll
  void stop() {
    fixture.close();
  }

  /** A new session of the user with its CSRF header on {@code request}. */
  private Request as(String username, Request request) {
    Response login = client.login(HOST, username, fixture.password(username));
    assertThat(login.status()).isEqualTo(200);
    String csrf = login.cookieValue("vigil_csrf");
    return request
        .host(HOST)
        .cookie("vigil_session", login.cookieValue("vigil_session"))
        .cookie("vigil_csrf", csrf)
        .header("X-Vigil-CSRF", csrf);
  }

  private Response send(String username, Request request) {
    return as(username, request).send();
  }

  private static String json(JsonNode node) {
    return DemoContents.JSON.writeValueAsString(node);
  }

  private static String save(long revision, JsonNode content) {
    ObjectNode body = DemoContents.JSON.createObjectNode();
    body.put("revision", revision);
    body.set("content", content);
    return json(body);
  }

  private static void assertError(Response response, int status, String code) {
    assertThat(response.status()).as(response.text()).isEqualTo(status);
    assertThat(response.json().get("error").get("code").stringValue()).isEqualTo(code);
  }

  @Test
  @Order(1)
  @DisplayName("AR-I-41 the step type catalogue with display names")
  void stepTypes() {
    Response response = send("presenter", client.get("/api/v1/workflow/step-types"));
    assertThat(response.status()).isEqualTo(200);
    JsonNode types = response.json().get("step_types");
    assertThat(
            types
                .valueStream()
                .map(t -> t.get("type").stringValue() + " " + t.get("display_name").stringValue())
                .toList())
        .containsExactly(
            "trigger Trigger",
            "condition Condition",
            "diagnostic Diagnostic",
            "ai_task AI task",
            "approval Approval",
            "action Action",
            "recovery_check Recovery check",
            "escalation Escalation",
            "notification Notification",
            "ticket Ticket",
            "wait Wait");
    JsonNode approval = types.get(4);
    assertThat(approval.get("parameters"))
        .isEqualTo(
            DemoContents.JSON.readTree(
                "[{\"name\":\"eligible_teams\",\"display_name\":\"Eligible teams\","
                    + "\"value_type\":\"key_set\",\"required\":true,\"required_when\":null,"
                    + "\"allowed_values\":[],\"min\":null,\"max\":null,\"min_items\":1},"
                    + "{\"name\":\"expiry\",\"display_name\":\"Expiry\",\"value_type\":\"duration\","
                    + "\"required\":true,\"required_when\":null,\"allowed_values\":[],\"min\":60,"
                    + "\"max\":86400,\"min_items\":0}]"));
    assertThat(approval.get("outputs"))
        .isEqualTo(
            DemoContents.JSON.readTree(
                "[{\"key\":\"approved\",\"display_text\":\"approved\"},{\"key\":\"rejected\","
                    + "\"display_text\":\"rejected\"},{\"key\":\"expired\","
                    + "\"display_text\":\"expired\"}]"));
    JsonNode timer = types.get(7).get("parameters").get(1);
    assertThat(timer.get("display_name").stringValue()).isEqualTo("Timer");
    assertThat(timer.get("required_when"))
        .isEqualTo(
            DemoContents.JSON.readTree(
                "{\"parameter\":\"mode\",\"value\":\"wait_for_acknowledgement\"}"));
    assertThat(types.get(7).get("parameters").get(0).get("allowed_values"))
        .isEqualTo(
            DemoContents.JSON.readTree(
                "[{\"value\":\"wait_for_acknowledgement\",\"display_text\":\"Wait for"
                    + " acknowledgement\"},{\"value\":\"escalate_now\",\"display_text\":\"Escalate"
                    + " now\"}]"));
    assertThat(types.get(6).get("outputs").get(1).get("display_text").stringValue())
        .isEqualTo("not recovered");
  }

  @Test
  @Order(2)
  @DisplayName("AR-I-50 the editor's reference lists")
  void reference() {
    Response response = send("presenter", client.get("/api/v1/reference/editor"));
    assertThat(response.status()).isEqualTo(200);
    JsonNode body = response.json();
    assertThat(body.get("teams").valueStream().map(t -> t.get("name").stringValue()).toList())
        .containsExactly(
            "Customer Care",
            "Database Operations",
            "IT Applications",
            "IT Infrastructure",
            "NOC L1",
            "NOC Management",
            "NOC Shift Lead",
            "VAS Operations",
            "VAS Service Owners");
    assertThat(body.get("teams").get(1))
        .isEqualTo(
            DemoContents.JSON.readTree(
                "{\"team_key\":\"db-ops\",\"name\":\"Database Operations\"}"));
    assertThat(
            body.get("diagnostics")
                .valueStream()
                .map(d -> d.get("diagnostic_key").stringValue())
                .toList())
        .containsExactlyInAnyOrder("disk_usage", "largest_folders", "disk_growth");
    assertThat(
            body.get("escalation_levels")
                .valueStream()
                .map(
                    level ->
                        level.get("level").longValue()
                            + " "
                            + level.get("teams").get(0).get("name").stringValue())
                .toList())
        .containsExactly("1 NOC Shift Lead", "2 NOC Management");
    assertThat(body.get("services")).isNotEmpty();
    assertThat(body.get("components")).isNotEmpty();
    assertThat(
            body.get("components")
                .valueStream()
                .anyMatch(c -> c.get("component_key").stringValue().equals("srv-db-01")))
        .isTrue();
    assertThat(body.get("alert_types")).isNotEmpty();
    List<String> names =
        body.get("alert_types")
            .valueStream()
            .map(a -> a.get("display_name").stringValue())
            .toList();
    assertThat(names).isSorted();
  }

  @Test
  @Order(3)
  @DisplayName("AR-I-07 presenter reads but cannot open, save, publish or roll back")
  void presenter() {
    for (String path :
        List.of(
            "/api/v1/workflow",
            "/api/v1/workflow/step-types",
            "/api/v1/workflow/versions",
            "/api/v1/reference/editor")) {
      assertThat(send("presenter", client.get(path)).status()).as(path).isEqualTo(200);
      assertError(send("noc-l1", client.get(path)), 403, "forbidden");
    }
    String body = save(1, DemoContents.version2());
    assertError(send("presenter", client.post("/api/v1/workflow/draft")), 403, "forbidden");
    assertError(
        send("presenter", client.request("PUT", "/api/v1/workflow/draft").json(body)),
        403,
        "forbidden");
    assertError(
        send("presenter", client.post("/api/v1/workflow/draft/publish").json("{\"revision\":1}")),
        403,
        "forbidden");
    assertError(
        send("presenter", client.post("/api/v1/workflow/versions/1/rollback")), 403, "forbidden");
    assertThat(fixture.workflows.draft(tenant)).isEmpty();
  }

  @Test
  @Order(4)
  @DisplayName("AR-I-43 201 when a draft starts, 200 when it is open")
  void openDraft() {
    Response started = send("admin", client.post("/api/v1/workflow/draft"));
    assertThat(started.status()).isEqualTo(201);
    JsonNode draft = started.json();
    assertThat(draft.get("revision").longValue()).isEqualTo(1);
    assertThat(draft.get("base_version_number").longValue()).isEqualTo(1);
    assertThat(draft.get("content")).isEqualTo(DemoContents.version1());
    Response open = send("admin", client.post("/api/v1/workflow/draft"));
    assertThat(open.status()).isEqualTo(200);
    assertThat(open.json()).isEqualTo(draft);
  }

  @Test
  @Order(5)
  @DisplayName("AR-I-40 the workflow, its active version and the open draft")
  void workflow() {
    JsonNode body = send("presenter", client.get("/api/v1/workflow")).json();
    assertThat(body.get("name").stringValue()).isEqualTo("Incident handling");
    assertThat(body.get("active_version").get("number").longValue()).isEqualTo(1);
    assertThat(body.get("active_version").get("content")).isEqualTo(DemoContents.version1());
    JsonNode draft = body.get("draft");
    assertThat(draft.get("id").stringValue())
        .isEqualTo(fixture.workflows.draft(tenant).orElseThrow().id().toString());
    assertThat(draft.get("revision").longValue()).isEqualTo(1);
    assertThat(draft.get("base_version_number").longValue()).isEqualTo(1);
    TenantId other = fixture.tenant();
    assertThat(fixture.workflows.draft(other)).isEmpty();
    assertThat(
            DemoContents.JSON
                .readTree(
                    DemoContents.JSON.writeValueAsString(
                        fixture.workflows.activeVersion(other).orElseThrow().contentJson()))
                .isString())
        .isTrue();
  }

  @Test
  @Order(6)
  @DisplayName(
      "AR-I-44 a save answers the revision, 409 for an old one and 400 for a malformed content")
  void save() {
    Response saved =
        send(
            "admin",
            client.request("PUT", "/api/v1/workflow/draft").json(save(1, DemoContents.version2())));
    assertThat(saved.status()).as(saved.text()).isEqualTo(200);
    assertThat(saved.json()).isEqualTo(DemoContents.JSON.readTree("{\"revision\":2}"));
    assertError(
        send(
            "admin",
            client.request("PUT", "/api/v1/workflow/draft").json(save(1, DemoContents.version2()))),
        409,
        "conflict");
    ObjectNode malformed = DemoContents.version2();
    ((ObjectNode) malformed.get("steps").get(0)).put("label", "");
    Response bad =
        send("admin", client.request("PUT", "/api/v1/workflow/draft").json(save(2, malformed)));
    assertError(bad, 400, "bad_request");
    assertThat(bad.json().get("error").get("details").get("problems"))
        .isEqualTo(DemoContents.JSON.readTree("[\"steps[0].label: must be 1 to 60 characters\"]"));
    assertError(
        send("admin", client.request("PUT", "/api/v1/workflow/draft").json("{\"content\":{}}")),
        400,
        "bad_request");
    assertThat(fixture.workflows.draft(tenant).orElseThrow().revision()).isEqualTo(2);
  }

  @Test
  @Order(7)
  @DisplayName("AR-I-45 422 with the violations and 200 with the version number")
  void publish() {
    ObjectNode invalid = DemoContents.version2();
    ((ObjectNode) DemoContents.step(invalid, "s-approve-2").get("parameters")).remove("expiry");
    assertThat(
            send("admin", client.request("PUT", "/api/v1/workflow/draft").json(save(2, invalid)))
                .status())
        .isEqualTo(200);
    Response refused =
        send("admin", client.post("/api/v1/workflow/draft/publish").json("{\"revision\":3}"));
    assertError(refused, 422, "invalid");
    JsonNode error = refused.json().get("error");
    assertThat(error.get("message").stringValue())
        .isEqualTo("The draft has 1 problem. Fix them to publish.");
    assertThat(error.get("details").get("violations"))
        .isEqualTo(
            DemoContents.JSON.readTree(
                "[{\"rule\":\"parameter_valid\",\"step_id\":\"s-approve-2\",\"output\":null,"
                    + "\"message\":\"Expiry: a value is needed\"}]"));
    assertThat(
            send(
                    "admin",
                    client
                        .request("PUT", "/api/v1/workflow/draft")
                        .json(save(3, DemoContents.version2())))
                .status())
        .isEqualTo(200);
    assertError(
        send("admin", client.post("/api/v1/workflow/draft/publish").json("{\"revision\":3}")),
        409,
        "conflict");
    assertError(
        send("admin", client.post("/api/v1/workflow/draft/publish").json("{}")),
        400,
        "bad_request");
    Response published =
        send("admin", client.post("/api/v1/workflow/draft/publish").json("{\"revision\":4}"));
    assertThat(published.status()).as(published.text()).isEqualTo(200);
    assertThat(published.json()).isEqualTo(DemoContents.JSON.readTree("{\"version_number\":2}"));
    assertError(
        send("admin", client.post("/api/v1/workflow/draft/publish").json("{\"revision\":4}")),
        409,
        "conflict");
    JsonNode workflow = send("presenter", client.get("/api/v1/workflow")).json();
    assertThat(workflow.get("active_version").get("number").longValue()).isEqualTo(2);
    assertThat(workflow.get("draft").isNull()).isTrue();
  }

  @Test
  @Order(8)
  @DisplayName("AR-I-46 rollback answers, 404 and 409")
  void rollback() {
    Response rolledBack = send("admin", client.post("/api/v1/workflow/versions/1/rollback"));
    assertThat(rolledBack.status()).as(rolledBack.text()).isEqualTo(200);
    assertThat(rolledBack.json()).isEqualTo(DemoContents.JSON.readTree("{\"version_number\":3}"));
    assertError(
        send("admin", client.post("/api/v1/workflow/versions/3/rollback")), 409, "conflict");
    assertError(
        send("admin", client.post("/api/v1/workflow/versions/99/rollback")), 404, "not_found");
    assertError(
        send("admin", client.post("/api/v1/workflow/versions/x/rollback")), 404, "not_found");
    TestTenants.Tenant none =
        new TestTenants(fixture.app)
            .tenant("Without a workflow")
            .host(EMPTY_HOST)
            .user(
                "editor",
                "Editor",
                Permission.VIEW,
                Permission.EDIT_WORKFLOW,
                Permission.PUBLISH_WORKFLOW)
            .create();
    for (Request request :
        List.of(
            client.post("/api/v1/workflow/draft"),
            client.request("PUT", "/api/v1/workflow/draft").json(save(1, DemoContents.version2())),
            client.post("/api/v1/workflow/draft/publish").json("{\"revision\":1}"),
            client.post("/api/v1/workflow/versions/1/rollback"))) {
      Response login = client.login(EMPTY_HOST, "editor", none.password("editor"));
      String csrf = login.cookieValue("vigil_csrf");
      assertError(
          request
              .host(EMPTY_HOST)
              .cookie("vigil_session", login.cookieValue("vigil_session"))
              .cookie("vigil_csrf", csrf)
              .header("X-Vigil-CSRF", csrf)
              .send(),
          404,
          "not_found");
    }
  }

  @Test
  @Order(9)
  @DisplayName("AR-I-42 the versions newest first with their change lists")
  void versions() {
    JsonNode versions =
        send("presenter", client.get("/api/v1/workflow/versions")).json().get("versions");
    assertThat(versions).hasSize(3);
    JsonNode v3 = versions.get(0);
    assertThat(v3.get("number").longValue()).isEqualTo(3);
    assertThat(v3.get("active").booleanValue()).isTrue();
    assertThat(v3.get("origin").stringValue()).isEqualTo("rollback");
    assertThat(v3.get("rollback_of_number").longValue()).isEqualTo(1);
    assertThat(v3.get("published_by").get("display_name").stringValue())
        .isEqualTo("Platform Administrator");
    assertThat(v3.get("published_at").stringValue())
        .matches("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z$");
    assertThat(
            v3.get("change_list").valueStream().map(c -> c.get("details").stringValue()).toList())
        .containsExactly(
            "Changed 'Wait for acknowledgement' (timer 120 s → 600 s)",
            "Changed 'DB Ops approval' (outgoing connections)",
            "Removed 'DB Ops second approval'");
    JsonNode v2 = versions.get(1);
    assertThat(v2.get("number").longValue()).isEqualTo(2);
    assertThat(v2.get("active").booleanValue()).isFalse();
    assertThat(v2.get("origin").stringValue()).isEqualTo("draft");
    assertThat(v2.get("rollback_of_number").isNull()).isTrue();
    assertThat(v2.get("change_list"))
        .isEqualTo(
            DemoContents.JSON.readTree(
                "[{\"step_id\":\"s-approve-2\",\"change\":\"added\",\"details\":\"Added 'DB Ops"
                    + " second approval'\"},{\"step_id\":\"s-wait-ack\",\"change\":\"changed\","
                    + "\"details\":\"Changed 'Wait for acknowledgement' (timer 600 s → 120 s)\"},"
                    + "{\"step_id\":\"s-approve\",\"change\":\"changed\",\"details\":\"Changed"
                    + " 'DB Ops approval' (outgoing connections)\"}]"));
    JsonNode v1 = versions.get(2);
    assertThat(v1.get("origin").stringValue()).isEqualTo("seed");
    assertThat(v1.get("published_by"))
        .isEqualTo(
            DemoContents.JSON.readTree(
                "{\"kind\":\"module\",\"user_id\":null,\"display_name\":null}"));
    assertThat(v1.get("change_list")).isEmpty();
  }

  @Test
  @Order(10)
  @DisplayName("AR-I-04 a publish sends a notice on the topic workflow")
  void notice() {
    Response login = client.login(HOST, "presenter", fixture.password("presenter"));
    try (ApiClient.Stream stream =
        client
            .get("/api/v1/live?topics=workflow")
            .host(HOST)
            .cookie("vigil_session", login.cookieValue("vigil_session"))
            .open()) {
      assertThat(stream.status()).isEqualTo(200);
      assertThat(stream.nextLine(Duration.ofSeconds(5)).orElseThrow().text())
          .isEqualTo("retry: 1000\n");
      Response published = send("admin", client.post("/api/v1/workflow/versions/2/rollback"));
      assertThat(published.json().get("version_number").longValue()).isEqualTo(4);
      long committed = System.nanoTime();
      String id = fixture.workflows.versions(tenant).getFirst().id().toString();
      Optional<JsonNode> notice = Optional.empty();
      while (notice.isEmpty() && System.nanoTime() - committed < Duration.ofSeconds(5).toNanos()) {
        Optional<ApiClient.Line> line = stream.nextLine(Duration.ofSeconds(5));
        if (line.isPresent() && line.get().text().startsWith("data: ")) {
          notice = Optional.of(DemoContents.JSON.readTree(line.get().text().substring(6)));
        }
      }
      assertThat(notice).isPresent();
      assertThat(notice.get().get("topic").stringValue()).isEqualTo("workflow");
      assertThat(notice.get().get("id").stringValue()).isEqualTo(id);
    }
  }
}
