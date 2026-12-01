package vigil.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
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
import vigil.shared.TenantId;
import vigil.testsupport.ApiClient;
import vigil.testsupport.ApiClient.Request;
import vigil.testsupport.ApiClient.Response;
import vigil.workflows.DemoWorkflowFixture;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class RoutingApiIT {

  private static final String HOST = "routing-api.test";
  private static final String PATH = "/api/v1/routing/rules";
  private static final JsonMapper JSON = JsonMapper.builder().build();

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

  private Response save(String username, long base, JsonNode rules) {
    ObjectNode body = JSON.createObjectNode();
    body.put("base_revision", base);
    body.set("rules", rules);
    return send(username, client.request("PUT", PATH).json(JSON.writeValueAsString(body)));
  }

  private static void assertError(Response response, int status, String code) {
    assertThat(response.status()).as(response.text()).isEqualTo(status);
    assertThat(response.json().get("error").get("code").stringValue()).isEqualTo(code);
  }

  /** The seeded rules of DD-F-05 as AR-I-55 gives them. */
  private static final String SEEDED =
      "[{\"rule_key\":\"critical-service\",\"name\":\"Critical service affected\","
          + "\"conditions\":[{\"field\":\"highest_service_criticality\",\"operator\":\"at_least\","
          + "\"values\":[\"critical\"]}],\"severity\":\"P1\","
          + "\"owner_mode\":\"hypothesis_component_owner\",\"owner_team_key\":\"noc-l1\","
          + "\"informed_team_keys\":[],\"inform_affected_service_owners\":true},"
          + "{\"rule_key\":\"high-service\",\"name\":\"High-criticality service affected\","
          + "\"conditions\":[{\"field\":\"highest_service_criticality\",\"operator\":\"at_least\","
          + "\"values\":[\"high\"]}],\"severity\":\"P2\","
          + "\"owner_mode\":\"hypothesis_component_owner\",\"owner_team_key\":\"noc-l1\","
          + "\"informed_team_keys\":[],\"inform_affected_service_owners\":true},"
          + "{\"rule_key\":\"default\",\"name\":\"Default\",\"conditions\":[],\"severity\":\"P4\","
          + "\"owner_mode\":\"hypothesis_component_owner\",\"owner_team_key\":\"noc-l1\","
          + "\"informed_team_keys\":[],\"inform_affected_service_owners\":false}]";

  @Test
  @Order(1)
  @DisplayName("AR-I-55 the current revision with its rules, saved by and saved at")
  void current() {
    Response response = send("presenter", client.get(PATH));
    assertThat(response.status()).as(response.text()).isEqualTo(200);
    JsonNode answer = response.json();
    assertThat(answer.propertyNames()).containsExactly("revision", "saved_by", "saved_at", "rules");
    assertThat(answer.get("revision").longValue()).isEqualTo(1);
    assertThat(answer.get("saved_by"))
        .isEqualTo(JSON.readTree("{\"kind\":\"module\",\"user_id\":null,\"display_name\":null}"));
    assertThat(answer.get("saved_at").stringValue())
        .matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z");
    assertThat(answer.get("rules")).isEqualTo(JSON.readTree(SEEDED));
    assertError(send("noc-l1", client.get(PATH)), 403, "forbidden");
  }

  @Test
  @Order(2)
  @DisplayName(
      "AR-I-56 a save answers the new revision; 409 for an old base revision; 422 with problems"
          + " and places; 400 for an unknown field; 403 without manage_routing")
  void save() {
    ArrayNode rules = (ArrayNode) JSON.readTree(SEEDED);
    ((ArrayNode) rules.get(0).get("informed_team_keys")).add("customer-care");
    Response saved = save("admin", 1, rules);
    assertThat(saved.status()).as(saved.text()).isEqualTo(200);
    assertThat(saved.json().get("revision").longValue()).isEqualTo(2);
    assertThat(saved.json().get("saved_by").get("display_name").stringValue())
        .isEqualTo("Platform Administrator");
    assertThat(saved.json().get("rules")).isEqualTo(rules);
    assertThat(send("presenter", client.get(PATH)).json()).isEqualTo(saved.json());

    assertError(save("admin", 1, rules), 409, "conflict");
    assertThat(save("admin", 1, rules).json().get("error").get("message").stringValue())
        .isEqualTo("This was changed meanwhile. Reload and try again.");

    ArrayNode invalid = (ArrayNode) JSON.readTree(SEEDED);
    ObjectNode added = (ObjectNode) invalid.get(0).deepCopy();
    added.putNull("rule_key");
    added.put("name", "New rule");
    ((ArrayNode) added.get("conditions"))
        .removeAll()
        .addObject()
        .put("field", "alert_count")
        .put("operator", "greater_or_equal")
        .putArray("values");
    added.put("owner_mode", "fixed_team");
    added.put("owner_team_key", "");
    invalid.insert(0, added);
    ((ObjectNode) invalid.get(2)).put("name", "");
    Response refused = save("admin", 2, invalid);
    assertError(refused, 422, "invalid");
    assertThat(refused.json().get("error").get("message").stringValue())
        .isEqualTo("The request has problems.");
    assertThat(refused.json().get("error").get("details"))
        .isEqualTo(
            JSON.readTree(
                "{\"problems\":[\"Rule 'New rule': complete or remove the empty condition.\","
                    + "\"Rule 'New rule': choose a team.\",\"Rule '3': a name is needed.\"],"
                    + "\"places\":[{\"rule\":0,\"field\":\"conditions\",\"condition\":0},"
                    + "{\"rule\":0,\"field\":\"owner_team_key\",\"condition\":null},"
                    + "{\"rule\":2,\"field\":\"name\",\"condition\":null}]}"));

    ArrayNode noLastRule = (ArrayNode) JSON.readTree(SEEDED);
    noLastRule.remove(2);
    assertThat(save("admin", 2, noLastRule).json().get("error").get("details"))
        .isEqualTo(
            JSON.readTree(
                "{\"problems\":[\"The last rule must be the only rule without conditions.\"],"
                    + "\"places\":[{\"rule\":null,\"field\":null,\"condition\":null}]}"));

    for (Map.Entry<String, String> wrong :
        Map.of(
                "field", "colour",
                "operator", "about",
                "severity", "P5",
                "owner_mode", "anyone")
            .entrySet()) {
      ArrayNode request = (ArrayNode) JSON.readTree(SEEDED);
      ObjectNode rule = (ObjectNode) request.get(0);
      if (wrong.getKey().equals("field") || wrong.getKey().equals("operator")) {
        ((ObjectNode) rule.get("conditions").get(0)).put(wrong.getKey(), wrong.getValue());
      } else {
        rule.put(wrong.getKey(), wrong.getValue());
      }
      assertError(save("admin", 2, request), 400, "bad_request");
    }
    ArrayNode operatorOfAnotherField = (ArrayNode) JSON.readTree(SEEDED);
    ((ObjectNode) operatorOfAnotherField.get(0).get("conditions").get(0))
        .put("operator", "greater_than");
    assertError(save("admin", 2, operatorOfAnotherField), 400, "bad_request");
    assertError(
        send("admin", client.request("PUT", PATH).json("{\"rules\":[]}")), 400, "bad_request");
    assertError(save("presenter", 2, rules), 403, "forbidden");
    assertThat(send("presenter", client.get(PATH)).json().get("revision").longValue()).isEqualTo(2);
  }

  @Test
  @Order(3)
  @DisplayName("PM-M10-01 a save through the operation is a new revision with its audit event")
  void audit() {
    List<Map<String, Object>> events =
        fixture
            .postgres
            .sql(
                "SELECT actor_kind, actor_user_id, summary FROM audit.audit_event"
                    + " WHERE tenant_id = :t AND event_type = 'configuration_changed'"
                    + " AND details->>'area' = 'routing_rules' ORDER BY sequence")
            .param("t", tenant.value())
            .query()
            .listOfRows();
    assertThat(events.getLast().get("summary"))
        .isEqualTo(
            "Routing rules saved as revision 2: changed rule 'Critical service affected'"
                + " (informed teams).");
    assertThat(events.getLast().get("actor_kind")).isEqualTo("user");
    assertThat(events.getLast().get("actor_user_id")).isEqualTo(fixture.userId(tenant, "admin"));
  }
}
