package vigil.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import tools.jackson.databind.JsonNode;
import vigil.aigateway.AiFixture;
import vigil.identity.api.Permission;
import vigil.incidents.api.AlertCopy;
import vigil.incidents.api.GroupingReason;
import vigil.incidents.api.IncidentService;
import vigil.investigation.InvestigationFixture;
import vigil.setup.KnowledgeParts;
import vigil.shared.Actor;
import vigil.shared.Ids;
import vigil.testsupport.ApiClient;
import vigil.testsupport.ApiClient.Request;
import vigil.testsupport.ApiClient.Response;
import vigil.testsupport.TestSecrets;
import vigil.testsupport.VigilDatabase;
import vigil.testsupport.VigilTestApp;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RerunApiIT {

  private static final String HOST = "rerun-api.test";
  private static final List<String[]> ALERTS =
      List.<String[]>of(new String[] {"disk_full", "Disk full", "srv-db-01", "Disk /data is full"});

  private WireMockServer wiremock;
  private VigilTestApp app;
  private InvestigationFixture f;
  private ApiClient client;

  @BeforeAll
  void start() {
    wiremock = new WireMockServer(options().bindAddress("127.0.0.1").dynamicPort());
    wiremock.start();
    wiremock.stubFor(
        post(urlEqualTo("/api/chat"))
            .willReturn(
                aResponse()
                    .withStatus(500)
                    .withHeader("Content-Type", "application/json")
                    .withBody("{\"error\":\"busy\"}")
                    .withFixedDelay(3000)));
    VigilDatabase database = VigilDatabase.fresh();
    TestSecrets secrets = TestSecrets.create(database, AiFixture.secrets());
    app = VigilTestApp.start(database, secrets.folder(), List.of());
    app.awaitStarted();
    client = new ApiClient(app);
    f =
        InvestigationFixture.create(
            app,
            "Rerun API",
            HOST,
            Map.of("local-llm", "http://127.0.0.1:" + wiremock.port()),
            part ->
                AiFixture.assignments(
                    part,
                    assignments -> {
                      assignments.put("SL-T-1", List.of("local-llm"));
                      return assignments;
                    }),
            KnowledgeParts.demoPart(),
            tenant ->
                tenant
                    .user("viewer", "Viewer", Permission.VIEW)
                    .user(
                        "admin",
                        "Platform Administrator",
                        Permission.VIEW,
                        Permission.RERUN_AI_INVESTIGATION));
  }

  @AfterAll
  void stop() {
    app.close();
    wiremock.stop();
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

  private Response rerun(String username, Object incident) {
    return send(username, client.post("/api/v1/incidents/" + incident + "/investigation-reruns"));
  }

  private static void assertError(Response response, int status, String code) {
    assertThat(response.status()).as(response.text()).isEqualTo(status);
    assertThat(response.json().get("error").get("code").stringValue()).isEqualTo(code);
  }

  private boolean running(UUID incident) {
    Response response =
        send("viewer", client.get("/api/v1/incidents/" + incident + "/investigation"));
    assertThat(response.status()).as(response.text()).isEqualTo(200);
    return response.json().get("rerun_running").booleanValue();
  }

  private static void await(BooleanSupplier condition) {
    Instant end = Instant.now().plusSeconds(20);
    while (!condition.getAsBoolean()) {
      if (Instant.now().isAfter(end)) {
        throw new AssertionError("condition not met within 20 s");
      }
      try {
        Thread.sleep(100);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new AssertionError(e);
      }
    }
  }

  @Test
  @DisplayName(
      "AR-I-26 a re-run answers 202 with its request group; 404; 422 not_rerunnable for a forming"
          + " incident; 403 without rerun_ai_investigation")
  void rerun() {
    UUID incident = f.openIncident(ALERTS, "srv-db-01");
    Response started = rerun("admin", incident);
    assertThat(started.status()).as(started.text()).isEqualTo(202);
    assertThat(started.json().propertyNames()).containsExactly("request_group_id");
    String group = started.json().get("request_group_id").stringValue();
    assertThat(group).matches(IncidentGuard.UUID_TEXT);
    await(
        () ->
            group.equals(
                send("viewer", client.get("/api/v1/incidents/" + incident + "/investigation"))
                    .json()
                    .get("ai_last_request_group_id")
                    .stringValue()));
    assertError(rerun("admin", Ids.newId()), 404, "not_found");
    assertError(rerun("admin", "x"), 404, "not_found");
    UUID forming =
        app.context()
            .getBean(IncidentService.class)
            .create(
                f.tenant,
                Actor.module("vigil-correlation"),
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
    Response refused = rerun("admin", forming);
    assertError(refused, 422, "refused");
    assertThat(refused.json().get("error").get("details").get("refusal").stringValue())
        .isEqualTo("not_rerunnable");
    assertThat(refused.json().get("error").get("message").stringValue())
        .isEqualTo(
            "This incident is forming. The AI investigation can be re-run only for an open,"
                + " resolved or closed incident.");
    assertError(rerun("viewer", incident), 403, "forbidden");
    await(() -> !running(incident));
  }

  @Test
  @DisplayName("PM-M17-07 rerun_running is true while the re-run runs and false after it")
  void running() {
    UUID incident = f.openIncident(ALERTS, "srv-db-01");
    assertThat(running(incident)).isFalse();
    Response started = rerun("admin", incident);
    assertThat(started.status()).isEqualTo(202);
    assertThat(running(incident)).isTrue();
    await(() -> !running(incident));
    String group = started.json().get("request_group_id").stringValue();
    JsonNode usage =
        send("viewer", client.get("/api/v1/ai/usage/records?request_group_id=" + group)).json();
    assertThat(usage.get("items")).hasSize(1);
    assertThat(usage.get("items").get(0).get("outcome").stringValue()).isEqualTo("provider_error");
    assertThat(usage.get("group").get("incident_number").longValue())
        .isEqualTo(
            app.context()
                .getBean(IncidentService.class)
                .incident(f.tenant, incident)
                .orElseThrow()
                .number());
    assertThat(usage.get("group").get("external_requests").longValue()).isZero();
  }
}
