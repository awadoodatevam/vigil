package vigil.setup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vigil.connectors.api.ConnectorService;
import vigil.intake.api.Health;
import vigil.intake.api.SourceTestResult;
import vigil.intake.api.SourceView;
import vigil.intake.api.TestOutcome;
import vigil.knowledge.KnowledgeFixture;
import vigil.setup.api.SetupService;
import vigil.shared.TenantId;
import vigil.shared.VigilError;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SourceAddressIT {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private static SetupFixture fixture;
  private static TenantId tenant;
  private static UUID admin;

  @BeforeAll
  static void start() {
    fixture = new SetupFixture("address.test");
    tenant = fixture.demo.tenant();
    admin = fixture.demo.userId(tenant, "admin");
  }

  @AfterAll
  static void stop() {
    fixture.close();
  }

  /** The tenant's {@code configuration_changed} events of area {@code sources}, oldest first. */
  private static List<Map<String, Object>> sourceEvents() {
    return fixture
        .demo
        .postgres
        .sql(
            "SELECT actor_kind, actor_user_id, subject_type, subject_id, summary,"
                + " details::text AS details FROM audit.audit_event WHERE tenant_id = :t"
                + " AND event_type = 'configuration_changed' AND details->>'area' = 'sources'"
                + " ORDER BY sequence")
        .param("t", tenant.value())
        .query()
        .listOfRows();
  }

  private static SourceView source(String key) {
    return fixture.intake.sources(tenant).stream()
        .filter(source -> source.sourceKey().equals(key))
        .findFirst()
        .orElseThrow();
  }

  private static String address(String key) {
    return fixture
        .demo
        .app
        .context()
        .getBean(ConnectorService.class)
        .instance(tenant, source(key).connectorInstanceId())
        .orElseThrow()
        .address();
  }

  @Test
  @Order(1)
  @DisplayName(
      "DM-C-07 an address change writes one configuration_changed event with before and after")
  void addressChange() {
    int before = sourceEvents().size();
    String passing = fixture.passing();
    assertThat(fixture.setup.changeSourceAddress(tenant, admin, SetupFixture.ALERTMANAGER, passing))
        .isEqualTo(passing);
    assertThat(address(SetupFixture.ALERTMANAGER)).isEqualTo(passing);
    List<Map<String, Object>> events = sourceEvents();
    assertThat(events).hasSize(before + 1);
    Map<String, Object> event = events.getLast();
    assertThat(event.get("actor_kind")).isEqualTo("user");
    assertThat(event.get("actor_user_id")).isEqualTo(admin);
    assertThat(event.get("subject_type")).isEqualTo("ConnectorInstance");
    assertThat(event.get("subject_id")).isEqualTo(source("alertmanager-lab").connectorInstanceId());
    JsonNode details = JSON.readTree((String) event.get("details"));
    assertThat(details)
        .isEqualTo(
            JSON.readTree(
                "{\"area\":\"sources\",\"before\":{\"address\":\"http://lab-alertmanager:9093\"},"
                    + "\"after\":{\"address\":\""
                    + passing
                    + "\"}}"));
  }

  @Test
  @Order(2)
  @DisplayName("DC-TX-10 the summary Monitoring source 'Alertmanager — Jazz lab': address changed.")
  void summary() {
    assertThat(sourceEvents().getLast().get("summary"))
        .isEqualTo("Monitoring source 'Alertmanager — Jazz lab': address changed.");
  }

  @Test
  @Order(3)
  @DisplayName("PM-M22-01 the next connection test uses the new address")
  void nextTestUsesTheNewAddress() {
    int before = sourceEvents().size();
    fixture.setup.changeSourceAddress(tenant, admin, SetupFixture.ALERTMANAGER, fixture.passing());
    SourceTestResult passed = fixture.intake.testSource(tenant, SetupFixture.ALERTMANAGER);
    assertThat(passed).isEqualTo(new SourceTestResult(TestOutcome.PASSED, null, Health.HEALTHY));

    String closed = KnowledgeFixture.closedAddress();
    fixture.setup.changeSourceAddress(tenant, admin, SetupFixture.ALERTMANAGER, closed);
    assertThat(source(SetupFixture.ALERTMANAGER).health())
        .as("saving changes no health")
        .isEqualTo(Health.HEALTHY);
    SourceTestResult failed = fixture.intake.testSource(tenant, SetupFixture.ALERTMANAGER);
    assertThat(failed.outcome()).isEqualTo(TestOutcome.FAILED);
    assertThat(failed.reason())
        .isEqualTo("Could not connect to 127.0.0.1:" + closed.substring(17) + ".");
    assertThat(failed.health()).isEqualTo(Health.DISCONNECTED);
    assertThat(sourceEvents()).hasSize(before + 1);
  }

  @Test
  @Order(4)
  @DisplayName("DM-C-07 an unchanged address writes no event")
  void unchanged() {
    String current = address(SetupFixture.ZABBIX);
    int before = sourceEvents().size();
    assertThat(fixture.setup.changeSourceAddress(tenant, admin, SetupFixture.ZABBIX, current))
        .isEqualTo(current);
    assertThat(sourceEvents()).hasSize(before);
  }

  @Test
  @Order(5)
  @DisplayName("DC-S07-02 FORBIDDEN, NOT_FOUND and INVALID")
  void refusals() {
    int before = sourceEvents().size();
    UUID presenter = fixture.demo.userId(tenant, "presenter");
    assertCode(
        () ->
            fixture.setup.changeSourceAddress(
                tenant, presenter, SetupFixture.ZABBIX, "http://x.test"),
        VigilError.Code.FORBIDDEN,
        null);
    assertCode(
        () -> fixture.setup.changeSourceAddress(tenant, admin, "no-such-source", "http://x.test"),
        VigilError.Code.NOT_FOUND,
        null);
    fixture
        .demo
        .postgres
        .sql(
            "UPDATE intake.monitoring_source SET active = false WHERE tenant_id = :t"
                + " AND source_key = :k")
        .param("t", tenant.value())
        .param("k", SetupFixture.ZABBIX)
        .update();
    try {
      assertCode(
          () ->
              fixture.setup.changeSourceAddress(
                  tenant, admin, SetupFixture.ZABBIX, "http://x.test"),
          VigilError.Code.NOT_FOUND,
          null);
    } finally {
      fixture
          .demo
          .postgres
          .sql(
              "UPDATE intake.monitoring_source SET active = true WHERE tenant_id = :t"
                  + " AND source_key = :k")
          .param("t", tenant.value())
          .param("k", SetupFixture.ZABBIX)
          .update();
    }
    for (String address :
        List.of(
            "ftp://x",
            "lab",
            "",
            "http://",
            "http://a b",
            "mailto:a@b.test",
            "http://x.test/" + "a".repeat(487))) {
      assertCode(
          () ->
              fixture.setup.changeSourceAddress(tenant, admin, SetupFixture.ALERTMANAGER, address),
          VigilError.Code.INVALID,
          SetupService.ADDRESS_MESSAGE);
    }
    assertThat(
            fixture.setup.changeSourceAddress(
                tenant, admin, SetupFixture.ALERTMANAGER, "HTTPS://x.test/" + "a".repeat(485)))
        .hasSize(500);
    assertThat(sourceEvents()).hasSize(before + 1);
  }

  private static void assertCode(Runnable call, VigilError.Code code, String message) {
    assertThatThrownBy(call::run)
        .isInstanceOfSatisfying(
            VigilError.class,
            e -> {
              assertThat(e.code()).isEqualTo(code);
              assertThat(e.message()).isEqualTo(message);
            });
  }
}
