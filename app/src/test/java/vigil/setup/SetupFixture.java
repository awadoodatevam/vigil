package vigil.setup;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.util.Map;
import java.util.UUID;
import vigil.intake.api.IntakeService;
import vigil.setup.api.SetupService;
import vigil.shared.TenantId;
import vigil.testsupport.TestSecrets;
import vigil.workflows.DemoWorkflowFixture;

/**
 * The fixture of P-38's setup tests: the demo tenant of {@link DemoWorkflowFixture} with the
 * monitoring credentials' secrets, and a WireMock server that answers both connection tests as
 * passed (P-38 spec Section 7).
 */
public final class SetupFixture implements AutoCloseable {

  public static final String ZABBIX = "zabbix-lab";
  public static final String ALERTMANAGER = "alertmanager-lab";

  public final DemoWorkflowFixture demo;
  public final WireMockServer wiremock;
  public final SetupService setup;
  public final IntakeService intake;

  public SetupFixture(String host) {
    wiremock = new WireMockServer(options().bindAddress("127.0.0.1").dynamicPort());
    wiremock.start();
    wiremock.stubFor(
        post(urlEqualTo("/api_jsonrpc.php"))
            .willReturn(
                aResponse()
                    .withStatus(200)
                    .withBody("{\"jsonrpc\":\"2.0\",\"result\":[{\"hostid\":\"1\"}],\"id\":1}")));
    wiremock.stubFor(get(urlEqualTo("/api/v2/status")).willReturn(aResponse().withStatus(200)));
    demo =
        new DemoWorkflowFixture(
            host,
            Map.of(
                "zabbix-api", TestSecrets.randomToken(),
                "alertmanager-password", TestSecrets.randomToken()));
    setup = demo.app.context().getBean(SetupService.class);
    intake = demo.app.context().getBean(IntakeService.class);
  }

  /** The WireMock server's address, which passes both connection tests. */
  public String passing() {
    return "http://127.0.0.1:" + wiremock.port();
  }

  /** Points both sources at WireMock as {@code admin} and tests them, so both are healthy. */
  public void healthy(TenantId tenant) {
    UUID admin = demo.userId(tenant, "admin");
    for (String source : new String[] {ZABBIX, ALERTMANAGER}) {
      setup.changeSourceAddress(tenant, admin, source, passing());
      intake.testSource(tenant, source);
    }
  }

  @Override
  public void close() {
    demo.close();
    wiremock.stop();
  }
}
