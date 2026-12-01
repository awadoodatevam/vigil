package vigil.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import vigil.shared.Ids;
import vigil.shared.TenantId;
import vigil.testsupport.ApiClient;
import vigil.testsupport.ApiClient.Request;
import vigil.testsupport.ApiClient.Response;
import vigil.workflows.DemoWorkflowFixture;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AiSettingsApiIT {

  private static final String HOST = "ai-settings-api.test";
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String KEYS =
      "[\"claude\",\"local-embed\",\"local-llm\",\"openai\",\"openai-embed\"]";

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

  private Response send(String username, Request request) {
    Response login = client.login(HOST, username, fixture.password(username));
    assertThat(login.status()).isEqualTo(200);
    String csrf = login.cookieValue("vigil_csrf");
    return request
        .host(HOST)
        .cookie("vigil_session", login.cookieValue("vigil_session"))
        .cookie("vigil_csrf", csrf)
        .header("X-Vigil-CSRF", csrf)
        .send();
  }

  private static void assertError(Response response, int status, String code) {
    assertThat(response.status()).as(response.text()).isEqualTo(status);
    assertThat(response.json().get("error").get("code").stringValue()).isEqualTo(code);
  }

  private Response saveTask(String username, String task, String body) {
    return send(username, client.request("PUT", "/api/v1/ai/task-assignments/" + task).json(body));
  }

  @Test
  @Order(1)
  @DisplayName(
      "AR-I-60 the providers, tasks, data routing and embedding state of the seeded tenant")
  void settings() {
    Response response = send("presenter", client.get("/api/v1/ai/settings"));
    assertThat(response.status()).as(response.text()).isEqualTo(200);
    JsonNode answer = response.json();
    assertThat(answer.propertyNames())
        .containsExactly("providers", "tasks", "data_routing", "embedding");
    assertThat(answer.get("providers").get(0))
        .isEqualTo(
            JSON.readTree(
                "{\"provider_key\":\"claude\",\"provider_kind\":\"claude\",\"model_name\":"
                    + "\"claude-sonnet-5-5\",\"location\":\"external\",\"active\":true}"));
    assertThat(answer.get("providers").valueStream().map(p -> p.get("provider_key").stringValue()))
        .containsExactly("claude", "local-embed", "local-llm", "openai", "openai-embed");
    assertThat(answer.get("tasks"))
        .isEqualTo(
            JSON.readTree(
                "[{\"task\":\"SL-T-1\",\"allowed_kinds\":[\"claude\",\"local_model\",\"openai\"],"
                    + "\"provider_keys\":[\"claude\",\"openai\",\"local-llm\"]},"
                    + "{\"task\":\"SL-T-2\",\"allowed_kinds\":[\"claude\",\"local_model\","
                    + "\"openai\"],\"provider_keys\":[\"claude\",\"openai\",\"local-llm\"]},"
                    + "{\"task\":\"SL-T-3\",\"allowed_kinds\":[\"local_embedding\",\"openai\"],"
                    + "\"provider_keys\":[\"local-embed\"]}]"));
    assertThat(
            answer.get("data_routing").valueStream().map(r -> r.get("data_category").stringValue()))
        .containsExactly(
            "alert_data",
            "service_context",
            "diagnostic_output",
            "runbook_text",
            "incident_history",
            "incident_record");
    assertThat(answer.get("data_routing").get(0).get("allowed_provider_keys"))
        .isEqualTo(JSON.readTree(KEYS));
    assertThat(answer.get("embedding"))
        .isEqualTo(JSON.readTree("{\"state\":\"ready\",\"past_incidents\":50}"));
    assertError(send("noc-l1", client.get("/api/v1/ai/settings")), 403, "forbidden");
  }

  @Test
  @Order(2)
  @DisplayName(
      "AR-I-61 a saved order; 422 with problems; 400 for an unknown key; 404 for an unknown task;"
          + " 403 without manage_ai_settings")
  void saveTask() {
    Response saved = saveTask("admin", "SL-T-1", "{\"provider_keys\":[\"claude\",\"openai\"]}");
    assertThat(saved.status()).as(saved.text()).isEqualTo(200);
    assertThat(saved.json())
        .isEqualTo(
            JSON.readTree(
                "{\"task\":\"SL-T-1\",\"allowed_kinds\":[\"claude\",\"local_model\",\"openai\"],"
                    + "\"provider_keys\":[\"claude\",\"openai\"]}"));
    assertThat(fixture.auditEvents(tenant)).isGreaterThan(0);
    Response refused =
        saveTask("admin", "SL-T-3", "{\"provider_keys\":[\"local-embed\",\"local-embed\"]}");
    assertError(refused, 422, "invalid");
    assertThat(refused.json().get("error").get("message").stringValue())
        .isEqualTo("The AI settings were not saved.");
    assertThat(refused.json().get("error").get("details").get("problems"))
        .isEqualTo(
            JSON.readTree(
                "[\"Similar-incident search needs exactly one provider.\","
                    + "\"Local embedding model — embeddinggemma appears twice.\"]"));
    assertError(
        saveTask("admin", "SL-T-1", "{\"provider_keys\":[\"nobody\"]}"), 400, "bad_request");
    assertError(saveTask("admin", "SL-T-1", "{\"provider_keys\":\"claude\"}"), 400, "bad_request");
    assertError(saveTask("admin", "SL-T-1", "{\"provider_keys\":[1]}"), 400, "bad_request");
    assertError(saveTask("admin", "SL-T-4", "{\"provider_keys\":[\"claude\"]}"), 404, "not_found");
    assertError(
        saveTask("presenter", "SL-T-1", "{\"provider_keys\":[\"claude\"]}"), 403, "forbidden");
  }

  private String routingBody(String incidentHistory, boolean withoutLast) {
    ObjectNode body = JSON.createObjectNode();
    ArrayNode rules = body.putArray("rules");
    List<String> categories =
        List.of(
            "alert_data",
            "service_context",
            "diagnostic_output",
            "runbook_text",
            "incident_history",
            "incident_record");
    for (String category : withoutLast ? categories.subList(0, 5) : categories) {
      ObjectNode rule = rules.addObject();
      rule.put("data_category", category);
      rule.set(
          "allowed_provider_keys",
          JSON.readTree(category.equals("incident_history") ? incidentHistory : KEYS));
    }
    return JSON.writeValueAsString(body);
  }

  @Test
  @Order(3)
  @DisplayName("AR-I-62 a saved data routing; 400 for a missing category")
  void saveRouting() {
    Response saved =
        send(
            "admin",
            client
                .request("PUT", "/api/v1/ai/data-routing")
                .json(routingBody("[\"local-llm\",\"local-embed\"]", false)));
    assertThat(saved.status()).as(saved.text()).isEqualTo(200);
    assertThat(saved.json().propertyNames()).containsExactly("data_routing");
    assertThat(saved.json().get("data_routing").get(4))
        .isEqualTo(
            JSON.readTree(
                "{\"data_category\":\"incident_history\",\"allowed_provider_keys\":"
                    + "[\"local-embed\",\"local-llm\"]}"));
    assertThat(send("presenter", client.get("/api/v1/ai/settings")).json().get("data_routing"))
        .isEqualTo(saved.json().get("data_routing"));
    assertError(
        send(
            "admin",
            client
                .request("PUT", "/api/v1/ai/data-routing")
                .json(routingBody("[\"local-llm\"]", true))),
        400,
        "bad_request");
    assertError(
        send(
            "admin",
            client.request("PUT", "/api/v1/ai/data-routing").json(routingBody("[\"x\"]", false))),
        400,
        "bad_request");
    assertError(
        send(
            "presenter",
            client
                .request("PUT", "/api/v1/ai/data-routing")
                .json(routingBody("[\"local-llm\"]", false))),
        403,
        "forbidden");
  }

  private void insertUsage(
      UUID group,
      String task,
      String key,
      String location,
      int position,
      String outcome,
      long input,
      long output,
      String cost,
      Instant at) {
    fixture
        .postgres
        .sql(
            "INSERT INTO ai_gateway.ai_usage_record (id, tenant_id, created_at, task,"
                + " provider_key, provider_location, model_name, request_group_id, incident_id,"
                + " fallback_position, data_categories, outcome, input_units, output_units, cost,"
                + " started_at, finished_at) VALUES (?, ?, ?, ?, ?, ?, 'm', ?, NULL, ?,"
                + " '[\"alert_data\"]', ?, ?, ?, CAST(? AS numeric), ?, ?)")
        .param(Ids.newId())
        .param(tenant.value())
        .param(Timestamp.from(at))
        .param(task)
        .param(key)
        .param(location)
        .param(group)
        .param((long) position)
        .param(outcome)
        .param(input)
        .param(output)
        .param(cost)
        .param(Timestamp.from(at))
        .param(Timestamp.from(at))
        .update();
  }

  @Test
  @Order(4)
  @DisplayName("AR-I-63 the two tables and the total")
  void summary() {
    JsonNode before = send("presenter", client.get("/api/v1/ai/usage/summary")).json();
    long embeddings = before.get("total").get("requests").longValue();
    UUID group = Ids.newId();
    Instant t = Instant.now().plusSeconds(3600);
    insertUsage(group, "SL-T-1", "claude", "external", 1, "succeeded", 1000, 100, "0.003000", t);
    insertUsage(group, "SL-T-1", "openai", "external", 2, "unreachable", 0, 0, "0", t);
    Response response = send("presenter", client.get("/api/v1/ai/usage/summary"));
    assertThat(response.status()).as(response.text()).isEqualTo(200);
    JsonNode answer = response.json();
    assertThat(answer.propertyNames()).containsExactly("by_provider", "by_task", "total");
    assertThat(answer.get("by_provider").get(0))
        .isEqualTo(
            JSON.readTree(
                "{\"provider_key\":\"claude\",\"provider_kind\":\"claude\",\"model_name\":"
                    + "\"claude-sonnet-5-5\",\"location\":\"external\",\"requests\":1,"
                    + "\"succeeded\":1,\"unreachable\":0,\"provider_errors\":0,\"not_sent\":0,"
                    + "\"input_units\":1000,\"output_units\":100,\"cost\":\"0.003000\","
                    + "\"units_not_reported\":false}"));
    assertThat(answer.get("by_provider").get(3).get("unreachable").longValue()).isEqualTo(1);
    assertThat(answer.get("by_provider").get(3).get("cost").stringValue()).isEqualTo("0.000000");
    assertThat(answer.get("by_task").valueStream().map(r -> r.get("task").stringValue()))
        .containsExactly("SL-T-1", "SL-T-2", "SL-T-3");
    assertThat(answer.get("by_task").get(0).get("requests").longValue()).isEqualTo(2);
    assertThat(answer.get("by_task").get(2).get("requests").longValue()).isEqualTo(embeddings);
    assertThat(answer.get("total").get("requests").longValue()).isEqualTo(embeddings + 2);
    assertThat(answer.get("total").get("cost").stringValue()).isEqualTo("0.003000");
  }

  @Test
  @Order(5)
  @DisplayName("AR-I-64 the pages, the request group filter and its group facts")
  void records() {
    UUID group = Ids.newId();
    Instant t = Instant.now().plusSeconds(7200);
    insertUsage(group, "SL-T-1", "claude", "external", 1, "unreachable", 0, 0, "0", t);
    insertUsage(
        group, "SL-T-1", "openai", "external", 2, "unreachable", 0, 0, "0", t.plusMillis(5));
    insertUsage(
        group, "SL-T-1", "local-llm", "in_house", 3, "succeeded", 300, 30, "0", t.plusMillis(10));
    for (int i = 0; i < 55; i++) {
      insertUsage(
          Ids.newId(),
          "SL-T-2",
          "claude",
          "external",
          1,
          "succeeded",
          1,
          1,
          "0.000012",
          t.plusSeconds(1 + i));
    }
    Response first = send("presenter", client.get("/api/v1/ai/usage/records"));
    assertThat(first.status()).as(first.text()).isEqualTo(200);
    assertThat(first.json().propertyNames()).containsExactly("items", "next_cursor", "group");
    assertThat(first.json().get("items")).hasSize(50);
    assertThat(first.json().get("group").isNull()).isTrue();
    assertThat(first.json().get("items").get(0).get("started_at").stringValue())
        .isEqualTo(ApiTimes.format(t.plusSeconds(55)));
    String next = first.json().get("next_cursor").stringValue();
    JsonNode second =
        send("presenter", client.get("/api/v1/ai/usage/records?after=" + next)).json();
    assertThat(second.get("items").get(5).get("provider_key").stringValue()).isEqualTo("local-llm");
    Response filtered =
        send("presenter", client.get("/api/v1/ai/usage/records?request_group_id=" + group));
    JsonNode answer = filtered.json();
    assertThat(answer.get("items")).hasSize(3);
    assertThat(answer.get("items").get(0))
        .isEqualTo(
            JSON.readTree(
                "{\"started_at\":\""
                    + ApiTimes.format(t.plusMillis(10))
                    + "\",\"task\":\"SL-T-1\",\"provider_key\":\"local-llm\",\"provider_kind\":"
                    + "\"local_model\",\"model_name\":\"m\",\"location\":\"in_house\","
                    + "\"fallback_position\":3,\"outcome\":\"succeeded\",\"input_units\":300,"
                    + "\"output_units\":30,\"cost\":\"0.000000\",\"incident_number\":null}"));
    assertThat(answer.get("items").get(2).get("fallback_position").intValue()).isEqualTo(1);
    assertThat(answer.get("next_cursor").isNull()).isTrue();
    assertThat(answer.get("group"))
        .isEqualTo(
            JSON.readTree(
                "{\"incident_number\":null,\"started_at\":\""
                    + ApiTimes.format(t)
                    + "\",\"external_requests\":2}"));
    assertThat(
            send(
                    "presenter",
                    client.get("/api/v1/ai/usage/records?request_group_id=" + Ids.newId()))
                .json()
                .get("group")
                .isNull())
        .isTrue();
    assertError(
        send("presenter", client.get("/api/v1/ai/usage/records?request_group_id=x")),
        400,
        "bad_request");
    assertError(
        send("presenter", client.get("/api/v1/ai/usage/records?after=%21")), 400, "bad_request");
  }
}
