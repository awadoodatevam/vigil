package vigil.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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
import vigil.knowledge.KnowledgeFixture;
import vigil.setup.SetupFixture;
import vigil.setup.api.SetupService;
import vigil.shared.TenantId;
import vigil.testsupport.ApiClient;
import vigil.testsupport.ApiClient.Request;
import vigil.testsupport.ApiClient.Response;
import vigil.testsupport.SeedBundles;
import vigil.testsupport.SeedBundles.MultipartBody;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SetupApiIT {

  private static final String HOST = "setup-api.test";
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String SOURCES = "/api/v1/setup/sources";
  private static final String SERVICE_MAP = "/api/v1/setup/service-map";
  private static final String GAPS = "/api/v1/setup/readiness-gaps";
  private static final Path DATA = Path.of("../docs/31-demo-data/02-service-map.yaml");

  private SetupFixture fixture;
  private ApiClient client;
  private TenantId tenant;

  @BeforeAll
  void start() {
    fixture = new SetupFixture(HOST);
    tenant = fixture.demo.tenant();
    client = new ApiClient(fixture.demo.app);
  }

  @AfterAll
  void stop() {
    fixture.close();
  }

  private Response send(String username, Request request) {
    Response login = client.login(HOST, username, fixture.demo.password(username));
    assertThat(login.status()).isEqualTo(200);
    String csrf = login.cookieValue("vigil_csrf");
    return request
        .host(HOST)
        .cookie("vigil_session", login.cookieValue("vigil_session"))
        .cookie("vigil_csrf", csrf)
        .header("X-Vigil-CSRF", csrf)
        .send();
  }

  private Response putAddress(String username, String source, String body) {
    return send(username, client.request("PUT", SOURCES + "/" + source + "/address").json(body));
  }

  private Response address(String source, String address) {
    return putAddress(
        "admin", source, JSON.writeValueAsString(JSON.createObjectNode().put("address", address)));
  }

  private Response test(String username, String source) {
    return send(username, client.post(SOURCES + "/" + source + "/connection-tests"));
  }

  private Response upload(String username, String fileName, byte[] content) {
    MultipartBody form = SeedBundles.form("file", fileName, content);
    return send(
        username,
        client.post(SERVICE_MAP).header("Content-Type", form.contentType()).body(form.content()));
  }

  private static void assertError(Response response, int status, String code) {
    assertThat(response.status()).as(response.text()).isEqualTo(status);
    assertThat(response.json().get("error").get("code").stringValue()).isEqualTo(code);
  }

  private static JsonNode source(Response response, String key) {
    return response
        .json()
        .get("items")
        .valueStream()
        .filter(item -> item.get("source_key").stringValue().equals(key))
        .findFirst()
        .orElseThrow();
  }

  @Test
  @Order(1)
  @DisplayName("AR-I-70 the active sources by name with address, health, last test and thresholds")
  void sources() {
    Response response = send("presenter", client.get(SOURCES));
    assertThat(response.status()).as(response.text()).isEqualTo(200);
    JsonNode items = response.json().get("items");
    assertThat(items.valueStream().map(item -> item.get("name").stringValue()).toList())
        .containsExactly("Alertmanager — Jazz lab", "Zabbix — Jazz lab");
    JsonNode alertmanager = items.get(0);
    assertThat(alertmanager.propertyNames())
        .containsExactly(
            "source_key",
            "name",
            "source_kind",
            "address",
            "health",
            "last_contact_at",
            "last_test_at",
            "last_test_outcome",
            "last_test_reason",
            "stale_after_s",
            "disconnected_after_s",
            "health_check_interval_s");
    assertThat(alertmanager.get("source_key").stringValue()).isEqualTo("alertmanager-lab");
    assertThat(alertmanager.get("source_kind").stringValue()).isEqualTo("alertmanager");
    assertThat(alertmanager.get("address").stringValue()).isEqualTo("http://lab-alertmanager:9093");
    assertThat(alertmanager.get("health").stringValue()).isEqualTo("disconnected");
    assertThat(alertmanager.get("last_contact_at").isNull()).isTrue();
    assertThat(alertmanager.get("stale_after_s").longValue()).isEqualTo(120);
    assertThat(alertmanager.get("disconnected_after_s").longValue()).isEqualTo(300);
    assertThat(alertmanager.get("health_check_interval_s").longValue()).isEqualTo(30);
    assertThat(items.get(1).get("address").stringValue()).isEqualTo("http://lab-zabbix-web:8080");
    fixture
        .demo
        .postgres
        .sql(
            "UPDATE intake.monitoring_source SET active = false WHERE tenant_id = :t"
                + " AND source_key = 'zabbix-lab'")
        .param("t", tenant.value())
        .update();
    try {
      assertThat(send("presenter", client.get(SOURCES)).json().get("items").size()).isEqualTo(1);
      assertError(test("admin", SetupFixture.ZABBIX), 404, "not_found");
    } finally {
      fixture
          .demo
          .postgres
          .sql(
              "UPDATE intake.monitoring_source SET active = true WHERE tenant_id = :t"
                  + " AND source_key = 'zabbix-lab'")
          .param("t", tenant.value())
          .update();
    }
    assertError(send("noc-l1", client.get(SOURCES)), 403, "forbidden");
  }

  @Test
  @Order(2)
  @DisplayName(
      "AR-I-72 a saved address; 422 with DC-S07-02's message for 'ftp://x', 'lab' and 501"
          + " characters; 404")
  void changeAddress() {
    Response saved = address(SetupFixture.ZABBIX, fixture.passing());
    assertThat(saved.status()).as(saved.text()).isEqualTo(200);
    assertThat(saved.json()).isEqualTo(JSON.createObjectNode().put("address", fixture.passing()));
    for (String wrong : new String[] {"ftp://x", "lab", "http://x.test/" + "a".repeat(487)}) {
      Response refused = address(SetupFixture.ZABBIX, wrong);
      assertError(refused, 422, "invalid");
      assertThat(refused.json().get("error").get("message").stringValue())
          .isEqualTo(SetupService.ADDRESS_MESSAGE);
      assertThat(refused.json().get("error").has("details")).isFalse();
    }
    assertError(address("no-such-source", "http://x.test"), 404, "not_found");
    assertError(putAddress("admin", SetupFixture.ZABBIX, "{}"), 400, "bad_request");
    assertError(putAddress("admin", SetupFixture.ZABBIX, "{\"address\":5}"), 400, "bad_request");
    assertError(
        putAddress("presenter", SetupFixture.ZABBIX, "{\"address\":\"http://x.test\"}"),
        403,
        "forbidden");
    assertThat(
            source(send("presenter", client.get(SOURCES)), SetupFixture.ZABBIX)
                .get("address")
                .stringValue())
        .isEqualTo(fixture.passing());
  }

  @Test
  @Order(3)
  @DisplayName("AR-I-71 a passed and a failed test; 404 for an unknown key")
  void connectionTests() {
    Response passed = test("admin", SetupFixture.ZABBIX);
    assertThat(passed.status()).as(passed.text()).isEqualTo(200);
    assertThat(passed.json())
        .isEqualTo(
            JSON.readTree("{\"outcome\":\"passed\",\"reason\":null,\"health\":\"healthy\"}"));
    JsonNode zabbix = source(send("presenter", client.get(SOURCES)), SetupFixture.ZABBIX);
    assertThat(zabbix.get("health").stringValue()).isEqualTo("healthy");
    assertThat(zabbix.get("last_test_outcome").stringValue()).isEqualTo("passed");
    assertThat(zabbix.get("last_contact_at").isString()).isTrue();

    String closed = KnowledgeFixture.closedAddress();
    address(SetupFixture.ALERTMANAGER, closed);
    Response failed = test("admin", SetupFixture.ALERTMANAGER);
    assertThat(failed.status()).as(failed.text()).isEqualTo(200);
    assertThat(failed.json())
        .isEqualTo(
            JSON.createObjectNode()
                .put("outcome", "failed")
                .put("reason", "Could not connect to 127.0.0.1:" + closed.substring(17) + ".")
                .put("health", "disconnected"));
    JsonNode alertmanager =
        source(send("presenter", client.get(SOURCES)), SetupFixture.ALERTMANAGER);
    assertThat(alertmanager.get("last_test_outcome").stringValue()).isEqualTo("failed");
    assertThat(alertmanager.get("last_test_reason")).isEqualTo(failed.json().get("reason"));
    assertError(test("admin", "no-such-source"), 404, "not_found");
    assertError(test("presenter", SetupFixture.ZABBIX), 403, "forbidden");
  }

  @Test
  @Order(4)
  @DisplayName("AR-I-73 the current generation")
  void currentGeneration() {
    Response response = send("presenter", client.get(SERVICE_MAP));
    assertThat(response.status()).as(response.text()).isEqualTo(200);
    JsonNode answer = response.json();
    assertThat(answer.get("generation").longValue()).isEqualTo(1);
    assertThat(answer.get("file_name").stringValue()).isEqualTo("02-service-map.yaml");
    assertThat(answer.get("imported_by"))
        .isEqualTo(JSON.readTree("{\"kind\":\"module\",\"user_id\":null,\"display_name\":null}"));
    assertThat(answer.get("counts"))
        .isEqualTo(
            JSON.readTree(
                "{\"services\":4,\"components\":12,\"identity_keys\":15,\"dependencies\":6}"));
  }

  @Test
  @Order(5)
  @DisplayName(
      "AR-I-74 an import answers 201 with the new generation; 422 with the problems; 400 without"
          + " a file")
  void importFile() throws Exception {
    byte[] data = Files.readAllBytes(DATA);
    Response imported = upload("admin", "C:\\maps\\02-service-map.yaml", data);
    assertThat(imported.status()).as(imported.text()).isEqualTo(201);
    JsonNode answer = imported.json();
    assertThat(answer.get("generation").longValue()).isEqualTo(2);
    assertThat(answer.get("file_name").stringValue()).isEqualTo("02-service-map.yaml");
    assertThat(answer.get("imported_by").get("display_name").stringValue())
        .isEqualTo("Platform Administrator");
    assertThat(send("presenter", client.get(SERVICE_MAP)).json()).isEqualTo(answer);

    String text = new String(data, StandardCharsets.UTF_8);
    String duplicate =
        text.replace(
            "svc-bundle-purchase,   name: \"Bundle Purchase\"",
            "svc-balance-check,   name: \"Bundle Purchase\"");
    assertThat(duplicate).isNotEqualTo(text);
    Response refused = upload("admin", "dup.yaml", duplicate.getBytes(StandardCharsets.UTF_8));
    assertError(refused, 422, "invalid");
    assertThat(refused.json().get("error").get("message").stringValue())
        .isEqualTo("The file was not imported.");
    assertThat(refused.json().get("error").get("details"))
        .isEqualTo(
            JSON.readTree(
                "{\"problems\":[\"services: key 'svc-balance-check' appears more than once.\"]}"));

    MultipartBody other = SeedBundles.form("bundle", "x.yaml", data);
    assertError(
        send(
            "admin",
            client
                .post(SERVICE_MAP)
                .header("Content-Type", other.contentType())
                .body(other.content())),
        400,
        "bad_request");
    assertError(upload("admin", "", data), 400, "bad_request");
    assertError(upload("admin", "maps/", data), 400, "bad_request");
    assertError(upload("presenter", "x.yaml", data), 403, "forbidden");
    assertThat(send("presenter", client.get(SERVICE_MAP)).json().get("generation").longValue())
        .isEqualTo(2);
  }

  @Test
  @Order(6)
  @DisplayName(
      "AR-B-06 a file nested 11 collections deep is refused with the nesting message, not a 500")
  void nesting() {
    for (String nested :
        new String[] {
          "services: [[[[[[[[[[x]]]]]]]]]]\n", "[".repeat(100_000) + "]".repeat(100_000) + "\n"
        }) {
      Response refused = upload("admin", "deep.yaml", nested.getBytes(StandardCharsets.UTF_8));
      assertError(refused, 422, "invalid");
      assertThat(refused.json().get("error").get("details"))
          .isEqualTo(
              JSON.readTree(
                  "{\"problems\":[\"The file could not be read: collections are nested more"
                      + " than 10 levels deep (line 1).\"]}"));
    }
  }

  @Test
  @Order(7)
  @DisplayName("AR-I-75 the gaps in order")
  void gaps() {
    Response response = send("presenter", client.get(GAPS));
    assertThat(response.status()).as(response.text()).isEqualTo(200);
    assertThat(response.json())
        .isEqualTo(
            JSON.readTree(
                "{\"items\":[{\"gap_type\":\"server_without_owner\",\"key\":\"srv-rpt-01\","
                    + "\"name\":\"Reporting server\"},{\"gap_type\":\"service_without_criticality\","
                    + "\"key\":\"svc-mgmt-reports\",\"name\":\"Management Reports\"},"
                    + "{\"gap_type\":\"source_not_healthy\",\"key\":\"alertmanager-lab\","
                    + "\"name\":\"Alertmanager — Jazz lab\"}]}"));
    assertError(send("noc-l1", client.get(GAPS)), 403, "forbidden");
  }
}
