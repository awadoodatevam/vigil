package vigil.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vigil.aigateway.AiFixture;
import vigil.aigateway.api.AiGatewayService;
import vigil.aigateway.api.AiTask;
import vigil.audit.api.AuditEntry;
import vigil.audit.api.AuditEventType;
import vigil.audit.api.AuditService;
import vigil.identity.api.IdentityService;
import vigil.identity.api.Permission;
import vigil.incidents.api.AlertCopy;
import vigil.incidents.api.GroupingReason;
import vigil.incidents.api.IncidentService;
import vigil.investigation.InvestigationFixture;
import vigil.setup.KnowledgeParts;
import vigil.shared.Actor;
import vigil.shared.Ids;
import vigil.shared.Key;
import vigil.testsupport.ApiClient;
import vigil.testsupport.ApiClient.Request;
import vigil.testsupport.ApiClient.Response;
import vigil.testsupport.TestSecrets;
import vigil.testsupport.VigilDatabase;
import vigil.testsupport.VigilTestApp;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuditApiIT {

  private static final String HOST = "audit-api.test";
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Actor CORRELATION = Actor.module("vigil-correlation");
  private static final List<String[]> ALERTS =
      List.<String[]>of(new String[] {"disk_full", "Disk full", "srv-db-01", "Disk /data is full"});

  private VigilTestApp app;
  private InvestigationFixture f;
  private ApiClient client;
  private IncidentService incidents;
  private UUID a;
  private UUID b;
  private UUID c;
  private UUID d;
  private UUID e;
  private UUID admin;
  private Instant created;

  @BeforeAll
  void start() {
    VigilDatabase database = VigilDatabase.fresh();
    TestSecrets secrets = TestSecrets.create(database, AiFixture.secrets());
    app = VigilTestApp.start(database, secrets.folder(), List.of());
    app.awaitStarted();
    client = new ApiClient(app);
    f =
        InvestigationFixture.create(
            app,
            "Audit API",
            HOST,
            Map.of(),
            UnaryOperator.identity(),
            KnowledgeParts.demoPart(),
            tenant ->
                tenant
                    .user("viewer", "Ann Viewer", Permission.VIEW)
                    .user("bob", "Bob", Permission.VIEW)
                    .user("admin", "Zed Admin", Permission.VIEW, Permission.MANAGE_AI_SETTINGS));
    incidents = app.context().getBean(IncidentService.class);
    created = Instant.now().minusSeconds(1);
    a = forming();
    b = forming();
    c =
        f.openIncident(
            ALERTS,
            "srv-db-01",
            id -> {
              incidents.merge(f.tenant, CORRELATION, b, List.of(a));
              incidents.merge(f.tenant, CORRELATION, id, List.of(b));
            });
    d = forming();
    e = f.openIncident(ALERTS, "srv-db-01");
    admin =
        app.context()
            .getBean(IdentityService.class)
            .userByUsername(f.tenant, new Key("admin"))
            .orElseThrow()
            .id();
    app.context()
        .getBean(AiGatewayService.class)
        .saveTaskAssignment(f.tenant, admin, AiTask.SL_T_1, List.of("local-llm"));
    AuditService audit = app.context().getBean(AuditService.class);
    audit.append(
        new AuditEntry(
            f.tenant,
            Instant.now(),
            Actor.module("vigil-notifications"),
            AuditEventType.NOTIFICATION_SENT,
            "Notification",
            Ids.newId(),
            null,
            "incident notification to NOC L1 by email: sent.",
            "{\"purpose\":\"incident_notification\"}"));
    for (int i = 0; i < 55; i++) {
      audit.append(
          new AuditEntry(
              f.tenant,
              Instant.now(),
              Actor.module("vigil-ticketing"),
              AuditEventType.TICKET_CHANGED,
              "TicketSyncRecord",
              Ids.newId(),
              e,
              "Jira no ticket: create failed.",
              null));
    }
  }

  @AfterAll
  void stop() {
    app.close();
  }

  private UUID forming() {
    return incidents.create(
        f.tenant,
        CORRELATION,
        Ids.newId(),
        new AlertCopy(
            Ids.newId(),
            "zabbix",
            "k-" + UUID.randomUUID(),
            "disk_full",
            "Disk full",
            "Disk /data is full",
            "srv-db-01",
            null,
            Instant.now()),
        new GroupingReason("created_incident", null, null, null, null));
  }

  private Response send(String username, Request request) {
    Response login = client.login(HOST, username, f.knowledge.identity.password(username));
    assertThat(login.status()).isEqualTo(200);
    String csrf = login.cookieValue("vigil_csrf");
    return request
        .host(HOST)
        .cookie("vigil_session", login.cookieValue("vigil_session"))
        .cookie("vigil_csrf", csrf)
        .header("X-Vigil-CSRF", csrf)
        .send();
  }

  private JsonNode events(String query) {
    Response response = send("viewer", client.get("/api/v1/audit-events" + query));
    assertThat(response.status()).as(response.text()).isEqualTo(200);
    return response.json();
  }

  private void assertStatus(String query, int status, String code) {
    Response response = send("viewer", client.get("/api/v1/audit-events" + query));
    assertThat(response.status()).as(response.text()).isEqualTo(status);
    assertThat(response.json().get("error").get("code").stringValue()).isEqualTo(code);
  }

  private long count(String condition, Object... params) {
    var sql =
        f.postgres()
            .sql("SELECT count(*) FROM audit.audit_event WHERE tenant_id = ? AND " + condition)
            .param(f.tenant.value());
    for (Object param : params) {
      sql = sql.param(param);
    }
    return sql.query(Long.class).single();
  }

  private long number(UUID incident) {
    return incidents.incident(f.tenant, incident).orElseThrow().number();
  }

  private List<JsonNode> all(String query) {
    List<JsonNode> items = new ArrayList<>();
    JsonNode page = events(query);
    page.get("items").forEach(items::add);
    while (!page.get("next_cursor").isNull()) {
      String separator = query.isEmpty() ? "?" : "&";
      page = events(query + separator + "after=" + page.get("next_cursor").stringValue());
      page.get("items").forEach(items::add);
    }
    return items;
  }

  private static String encoded(Instant instant) {
    return URLEncoder.encode(instant.toString(), StandardCharsets.UTF_8);
  }

  @Test
  @DisplayName(
      "AR-I-81 every filter, the merged incidents of an incident through two merges, the subjects"
          + " incident, merged, forming and area, the pages and the total")
  void events() {
    JsonNode unfiltered = events("");
    long total = count("true");
    assertThat(unfiltered.propertyNames()).containsExactly("total", "items", "next_cursor");
    assertThat(unfiltered.get("total").longValue()).isEqualTo(total);
    assertThat(unfiltered.get("items")).hasSize(50);
    assertThat(all("")).hasSize((int) total);

    List<JsonNode> ofC = all("?incident_id=" + c);
    long expected = count("incident_id IN (?, ?, ?)", a, b, c);
    assertThat(events("?incident_id=" + c).get("total").longValue()).isEqualTo(expected);
    assertThat(ofC).hasSize((int) expected);
    assertThat(ofC)
        .filteredOn(event -> event.get("subject").get("kind").stringValue().equals("merged"))
        .hasSizeGreaterThanOrEqualTo(2)
        .allMatch(event -> event.get("subject").get("incident_number").longValue() == number(c));
    assertThat(ofC)
        .filteredOn(event -> event.get("subject").get("kind").stringValue().equals("incident"))
        .isNotEmpty()
        .allMatch(event -> event.get("subject").get("incident_number").longValue() == number(c));

    List<JsonNode> ofD = all("?incident_id=" + d);
    assertThat(ofD).isNotEmpty();
    assertThat(ofD.getFirst().get("subject"))
        .isEqualTo(JSON.readTree("{\"kind\":\"forming\",\"incident_number\":null,\"area\":null}"));

    assertThat(events("?event_type=configuration_changed").get("total").longValue())
        .isEqualTo(count("event_type = 'configuration_changed'"));
    JsonNode configuration = events("?event_type=configuration_changed&actor=" + admin);
    assertThat(configuration.get("total").longValue()).isEqualTo(1);
    JsonNode change = configuration.get("items").get(0);
    assertThat(change.propertyNames())
        .containsExactly(
            "id", "occurred_at", "actor", "event_type", "subject", "summary", "details");
    assertThat(change.get("subject"))
        .isEqualTo(
            JSON.readTree("{\"kind\":\"area\",\"incident_number\":null,\"area\":\"ai_settings\"}"));
    assertThat(change.get("actor"))
        .isEqualTo(
            JSON.readTree(
                "{\"kind\":\"user\",\"user_id\":\""
                    + admin
                    + "\",\"display_name\":\"Zed Admin\"}"));
    assertThat(change.get("summary").stringValue())
        .isEqualTo("AI settings: provider order of Incident investigation changed to Local model.");
    assertThat(change.get("details").get("after").get("provider_keys"))
        .isEqualTo(JSON.readTree("[\"local-llm\"]"));

    JsonNode none = events("?event_type=notification_sent").get("items").get(0);
    assertThat(none.get("subject"))
        .isEqualTo(JSON.readTree("{\"kind\":\"none\",\"incident_number\":null,\"area\":null}"));
    assertThat(none.get("actor"))
        .isEqualTo(JSON.readTree("{\"kind\":\"module\",\"user_id\":null,\"display_name\":null}"));
    JsonNode tickets = events("?event_type=ticket_changed");
    assertThat(tickets.get("total").longValue()).isEqualTo(55);
    assertThat(tickets.get("items").get(0).get("details").isNull()).isTrue();

    assertThat(events("?actor=" + admin).get("total").longValue()).isEqualTo(1);
    assertThat(events("?actor=automatic").get("total").longValue()).isEqualTo(total - 1);
    assertThat(
            events("?actor=automatic&event_type=ticket_changed&incident_id=" + e)
                .get("total")
                .longValue())
        .isEqualTo(55);

    Instant later = Instant.now().plusSeconds(60);
    assertThat(events("?from=" + encoded(later)).get("total").longValue()).isZero();
    assertThat(events("?to=" + encoded(created)).get("total").longValue()).isZero();
    assertThat(
            events("?from=" + encoded(created) + "&to=" + encoded(later)).get("total").longValue())
        .isEqualTo(total);
    assertThat(
            events("?from=" + encoded(later) + "&to=" + encoded(created)).get("total").longValue())
        .isZero();

    assertStatus("?incident_id=" + Ids.newId(), 404, "not_found");
    assertStatus("?incident_id=x", 400, "bad_request");
    assertStatus("?event_type=nothing", 400, "bad_request");
    assertStatus("?actor=x", 400, "bad_request");
    assertStatus("?actor=" + Ids.newId(), 400, "bad_request");
    assertStatus("?from=yesterday", 400, "bad_request");
    assertStatus("?after=x%21", 400, "bad_request");
  }

  @Test
  @DisplayName("AR-I-82 the users, the numbered incidents and the event types in order")
  void filters() {
    Response response = send("viewer", client.get("/api/v1/reference/audit-filters"));
    assertThat(response.status()).as(response.text()).isEqualTo(200);
    JsonNode answer = response.json();
    assertThat(answer.propertyNames()).containsExactly("users", "incidents", "event_types");
    assertThat(answer.get("users").valueStream().map(u -> u.get("display_name").stringValue()))
        .containsExactly("Ann Viewer", "Bob", "Zed Admin");
    assertThat(answer.get("users").get(2).get("user_id").stringValue()).isEqualTo(admin.toString());
    assertThat(answer.get("incidents"))
        .isEqualTo(
            JSON.readTree(
                "[{\"incident_id\":\""
                    + e
                    + "\",\"number\":"
                    + number(e)
                    + "},{\"incident_id\":\""
                    + c
                    + "\",\"number\":"
                    + number(c)
                    + "}]"));
    assertThat(answer.get("event_types").valueStream().map(JsonNode::stringValue))
        .containsExactly(
            "incident_created",
            "alert_grouped",
            "hypothesis_changed",
            "assignment_changed",
            "incident_acknowledged",
            "incident_escalated",
            "ai_result_accepted",
            "ai_result_rejected",
            "policy_check_result",
            "approval_requested",
            "approval_decided",
            "action_executed",
            "action_reconciled",
            "recovery_verified",
            "incident_state_changed",
            "notification_sent",
            "ticket_changed",
            "configuration_changed");
  }

  @Test
  @DisplayName("PM-M03-03 the audit trail filtered by incident, event type, actor and time")
  void filtered() {
    JsonNode page =
        events(
            "?incident_id="
                + e
                + "&event_type=ticket_changed&actor=automatic&from="
                + encoded(created)
                + "&to="
                + encoded(Instant.now().plusSeconds(60)));
    assertThat(page.get("total").longValue()).isEqualTo(55);
    assertThat(page.get("items")).hasSize(50);
    assertThat(page.get("items").get(0).get("subject").get("incident_number").longValue())
        .isEqualTo(number(e));
  }
}
