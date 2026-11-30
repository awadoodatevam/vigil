package vigil.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vigil.setup.api.GapType;
import vigil.setup.api.ReadinessGap;
import vigil.shared.TenantId;

class ReadinessGapsIT {

  private static SetupFixture fixture;

  @BeforeAll
  static void start() {
    fixture = new SetupFixture("readiness.test");
  }

  @AfterAll
  static void stop() {
    fixture.close();
  }

  @Test
  @DisplayName(
      "DM-E-81 a server without an owner, with an inactive owner team, a service without"
          + " criticality and a source not healthy, in order")
  void gapsInOrder() {
    TenantId tenant = fixture.demo.tenant();
    fixture
        .demo
        .postgres
        .sql("UPDATE identity.team SET active = false WHERE tenant_id = :t AND team_key = 'db-ops'")
        .param("t", tenant.value())
        .update();
    fixture.setup.changeSourceAddress(
        tenant, fixture.demo.userId(tenant, "admin"), SetupFixture.ZABBIX, fixture.passing());
    fixture.intake.testSource(tenant, SetupFixture.ZABBIX);
    assertThat(fixture.setup.readinessGaps(tenant))
        .containsExactly(
            new ReadinessGap(GapType.SERVER_WITHOUT_OWNER, "srv-rpt-01", "Reporting server"),
            new ReadinessGap(GapType.SERVER_WITHOUT_OWNER, "srv-db-01", "Subscriber DB server"),
            new ReadinessGap(
                GapType.SERVICE_WITHOUT_CRITICALITY, "svc-mgmt-reports", "Management Reports"),
            new ReadinessGap(
                GapType.SOURCE_NOT_HEALTHY, "alertmanager-lab", "Alertmanager — Jazz lab"));
  }

  @Test
  @DisplayName("PM-M22-02 the seeded tenant has the two gaps of SB-D01 step 5")
  void seededGaps() {
    TenantId tenant = fixture.demo.tenant();
    assertThat(fixture.setup.readinessGaps(tenant).stream().map(ReadinessGap::gapType))
        .endsWith(GapType.SOURCE_NOT_HEALTHY, GapType.SOURCE_NOT_HEALTHY);
    fixture.healthy(tenant);
    List<ReadinessGap> gaps = fixture.setup.readinessGaps(tenant);
    assertThat(gaps)
        .containsExactly(
            new ReadinessGap(GapType.SERVER_WITHOUT_OWNER, "srv-rpt-01", "Reporting server"),
            new ReadinessGap(
                GapType.SERVICE_WITHOUT_CRITICALITY, "svc-mgmt-reports", "Management Reports"));
  }
}
