package vigil.aigateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vigil.aigateway.AiGatewayRecords.Usage;
import vigil.aigateway.api.AiGatewayImport;
import vigil.aigateway.api.AiGatewayService;
import vigil.aigateway.api.AiSettingsView;
import vigil.aigateway.api.AiTask;
import vigil.aigateway.api.DataCategory;
import vigil.aigateway.api.ProviderLocation;
import vigil.aigateway.api.UsageCounts;
import vigil.aigateway.api.UsageOutcome;
import vigil.aigateway.api.UsagePage;
import vigil.aigateway.api.UsageRecordView;
import vigil.aigateway.api.UsageSummary;
import vigil.connectors.api.ConnectorImport;
import vigil.shared.Ids;
import vigil.shared.TenantId;
import vigil.shared.VigilError;
import vigil.testsupport.TestSecrets;
import vigil.testsupport.VigilDatabase;
import vigil.testsupport.VigilTestApp;

class AiSettingsIT {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final List<String> ALL =
      List.of("claude", "local-embed", "local-llm", "openai", "openai-embed");

  private static VigilTestApp app;
  private static AiGatewayService gateway;
  private static AiGatewayRecords records;
  private static JdbcClient postgres;

  @BeforeAll
  static void start() {
    VigilDatabase database = VigilDatabase.fresh();
    TestSecrets secrets = TestSecrets.create(database, AiFixture.secrets());
    app = VigilTestApp.start(database, secrets.folder(), List.of());
    app.awaitStarted();
    gateway = app.context().getBean(AiGatewayService.class);
    records = app.context().getBean(AiGatewayRecords.class);
    postgres = database.postgres();
  }

  @AfterAll
  static void stop() {
    app.close();
  }

  /** A new tenant with part 3 at a closed address and part 7 as DD-F-07 has it. */
  private static TenantId tenant() {
    TenantId tenantId = new TenantId(Ids.newId());
    Instant now = Instant.now();
    Map<String, UUID> handles =
        app.context()
            .getBean(ConnectorImport.class)
            .importPart(tenantId, AiFixture.connectors("http://127.0.0.1:9"), now, Map.of());
    app.context()
        .getBean(AiGatewayImport.class)
        .importPart(tenantId, AiFixture.demoPart(), now, handles);
    return tenantId;
  }

  private static List<JsonNode> events(TenantId tenantId) {
    return postgres
        .sql(
            "SELECT json_build_object('actor_kind', actor_kind, 'actor_user_id', actor_user_id,"
                + " 'event_type', event_type, 'subject_type', subject_type, 'subject_id',"
                + " subject_id, 'summary', summary, 'details', details)::text"
                + " FROM audit.audit_event WHERE tenant_id = ? ORDER BY sequence")
        .param(tenantId.value())
        .query(String.class)
        .list()
        .stream()
        .map(JSON::readTree)
        .toList();
  }

  private static List<String> problems(Runnable save) {
    try {
      save.run();
    } catch (VigilError e) {
      assertThat(e.code()).isEqualTo(VigilError.Code.INVALID);
      assertThat(e.message()).isEqualTo("The AI settings were not saved.");
      @SuppressWarnings("unchecked")
      List<String> problems = (List<String>) e.details().get("problems");
      return problems;
    }
    throw new AssertionError("not refused");
  }

  private static long publications(TenantId tenantId) {
    return postgres
        .sql(
            "SELECT count(*) FROM platform.event_publication WHERE event_type LIKE ?"
                + " AND serialized_event LIKE ?")
        .param("%TaskProviderChanged")
        .param("%" + tenantId.value() + "%")
        .query(Long.class)
        .single();
  }

  private static Map<DataCategory, Set<String>> routing(TenantId tenantId) {
    Map<DataCategory, Set<String>> rules = new EnumMap<>(DataCategory.class);
    for (AiSettingsView.DataRouting rule : gateway.settings(tenantId).dataRouting()) {
      rules.put(rule.dataCategory(), new LinkedHashSet<>(rule.allowedProviderKeys()));
    }
    return rules;
  }

  @Test
  @DisplayName(
      "PM-M18-01 a task assignment saved in order with its configuration_changed event, before and"
          + " after")
  void saveOrder() {
    TenantId tenant = tenant();
    UUID user = Ids.newId();
    AiSettingsView before = gateway.settings(tenant);
    assertThat(before.providers()).extracting(p -> p.providerKey()).containsExactlyElementsOf(ALL);
    assertThat(before.tasks()).extracting(t -> t.task()).containsExactly(AiTask.values());
    assertThat(before.tasks().getFirst().allowedKinds())
        .containsExactly("claude", "local_model", "openai");
    assertThat(before.tasks().getFirst().providerKeys())
        .containsExactly("claude", "openai", "local-llm");
    assertThat(before.dataRouting())
        .extracting(r -> r.dataCategory())
        .containsExactly(DataCategory.values());
    assertThat(
            gateway.saveTaskAssignment(tenant, user, AiTask.SL_T_1, List.of("local-llm", "claude")))
        .containsExactly("local-llm", "claude");
    assertThat(gateway.settings(tenant).tasks().getFirst().providerKeys())
        .containsExactly("local-llm", "claude");
    List<JsonNode> events = events(tenant);
    assertThat(events).hasSize(1);
    JsonNode event = events.getFirst();
    assertThat(event.get("event_type").stringValue()).isEqualTo("configuration_changed");
    assertThat(event.get("actor_kind").stringValue()).isEqualTo("user");
    assertThat(event.get("actor_user_id").stringValue()).isEqualTo(user.toString());
    assertThat(event.get("subject_type").stringValue()).isEqualTo("TaskAssignment");
    assertThat(event.get("details"))
        .isEqualTo(
            JSON.readTree(
                "{\"area\":\"ai_settings\",\"before\":{\"task\":\"SL-T-1\",\"provider_keys\":"
                    + "[\"claude\",\"openai\",\"local-llm\"]},\"after\":{\"task\":\"SL-T-1\","
                    + "\"provider_keys\":[\"local-llm\",\"claude\"]}}"));
    assertThat(
            postgres
                .sql(
                    "SELECT updated_by_user_id FROM ai_gateway.task_assignment"
                        + " WHERE tenant_id = ? AND task = 'SL-T-1'")
                .param(tenant.value())
                .query(UUID.class)
                .single())
        .isEqualTo(user);
    assertThatThrownBy(
            () -> gateway.saveTaskAssignment(tenant, user, AiTask.SL_T_1, List.of("nobody")))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName(
      "DC-TX-11 the AI settings refusals in order: no provider, SL-T-3 with two, a kind not"
          + " allowed, an inactive provider, a provider twice")
  void refusals() {
    TenantId tenant = tenant();
    UUID user = Ids.newId();
    assertThat(problems(() -> gateway.saveTaskAssignment(tenant, user, AiTask.SL_T_2, List.of())))
        .containsExactly("Incident summary: at least one provider is needed.");
    assertThat(
            problems(
                () ->
                    gateway.saveTaskAssignment(
                        tenant, user, AiTask.SL_T_3, List.of("local-embed", "openai-embed"))))
        .containsExactly("Similar-incident search needs exactly one provider.");
    assertThat(
            problems(
                () ->
                    gateway.saveTaskAssignment(
                        tenant, user, AiTask.SL_T_1, List.of("claude", "local-embed"))))
        .containsExactly(
            "Local embedding model — embeddinggemma is not allowed for Incident investigation.");
    postgres
        .sql(
            "UPDATE ai_gateway.ai_provider_configuration SET active = false"
                + " WHERE tenant_id = ? AND provider_key = 'openai'")
        .param(tenant.value())
        .update();
    assertThat(
            problems(
                () ->
                    gateway.saveTaskAssignment(
                        tenant,
                        user,
                        AiTask.SL_T_1,
                        List.of("openai", "claude", "claude", "claude", "local-llm"))))
        .containsExactly(
            "OpenAI — gpt-6.1-sol is not allowed for Incident investigation.",
            "Claude — claude-sonnet-5-5 appears twice.");
    assertThat(
            problems(
                () ->
                    gateway.saveTaskAssignment(
                        tenant, user, AiTask.SL_T_3, List.of("claude", "claude"))))
        .containsExactly(
            "Similar-incident search needs exactly one provider.",
            "Claude — claude-sonnet-5-5 is not allowed for Similar-incident search.",
            "Claude — claude-sonnet-5-5 appears twice.");
    assertThat(events(tenant)).isEmpty();
  }

  @Test
  @DisplayName(
      "DM-E72-R1 a change of the SL-T-3 provider publishes TaskProviderChanged once; an unchanged"
          + " list writes nothing")
  void taskProviderChanged() {
    TenantId tenant = tenant();
    UUID user = Ids.newId();
    gateway.saveTaskAssignment(tenant, user, AiTask.SL_T_3, List.of("local-embed"));
    gateway.saveTaskAssignment(
        tenant, user, AiTask.SL_T_1, List.of("claude", "openai", "local-llm"));
    assertThat(events(tenant)).isEmpty();
    assertThat(publications(tenant)).isZero();
    gateway.saveTaskAssignment(tenant, user, AiTask.SL_T_1, List.of("local-llm"));
    assertThat(publications(tenant)).isZero();
    gateway.saveTaskAssignment(tenant, user, AiTask.SL_T_3, List.of("openai-embed"));
    assertThat(publications(tenant)).isEqualTo(1);
    gateway.saveTaskAssignment(tenant, user, AiTask.SL_T_3, List.of("openai-embed"));
    assertThat(publications(tenant)).isEqualTo(1);
    assertThat(events(tenant)).hasSize(2);
  }

  @Test
  @DisplayName(
      "DC-TX-10 the AI settings summaries of an order change, an SL-T-3 change and a data routing"
          + " change")
  void summaries() {
    TenantId tenant = tenant();
    UUID user = Ids.newId();
    gateway.saveTaskAssignment(
        tenant, user, AiTask.SL_T_2, List.of("local-llm", "openai", "claude"));
    gateway.saveTaskAssignment(tenant, user, AiTask.SL_T_3, List.of("openai-embed"));
    Map<DataCategory, Set<String>> rules = routing(tenant);
    rules.put(DataCategory.INCIDENT_RECORD, Set.of("local-llm"));
    rules.put(DataCategory.ALERT_DATA, Set.of("claude", "local-llm"));
    gateway.saveDataRouting(tenant, user, rules);
    assertThat(events(tenant))
        .extracting(e -> e.get("summary").stringValue())
        .containsExactly(
            "AI settings: provider order of Incident summary changed to Local model, OpenAI,"
                + " Claude.",
            "AI settings: provider of Similar-incident search changed to OpenAI.",
            "AI settings: data routing of Alert data, Incident record changed.");
  }

  @Test
  @DisplayName("DM-C-07 a data routing save writes one event for the changed categories only")
  void routingEvent() {
    TenantId tenant = tenant();
    UUID user = Ids.newId();
    Map<DataCategory, Set<String>> rules = routing(tenant);
    assertThat(gateway.saveDataRouting(tenant, user, rules)).hasSize(6);
    assertThat(events(tenant)).isEmpty();
    rules.put(DataCategory.INCIDENT_HISTORY, Set.of("local-llm", "local-embed"));
    Map<DataCategory, List<String>> saved = gateway.saveDataRouting(tenant, user, rules);
    assertThat(saved.keySet()).containsExactly(DataCategory.values());
    assertThat(saved.get(DataCategory.INCIDENT_HISTORY))
        .containsExactly("local-embed", "local-llm");
    assertThat(saved.get(DataCategory.ALERT_DATA)).containsExactlyElementsOf(ALL);
    List<JsonNode> events = events(tenant);
    assertThat(events).hasSize(1);
    JsonNode event = events.getFirst();
    assertThat(event.get("subject_type").stringValue()).isEqualTo("DataRoutingRule");
    assertThat(event.get("subject_id").stringValue())
        .isEqualTo(
            postgres
                .sql(
                    "SELECT id::text FROM ai_gateway.data_routing_rule WHERE tenant_id = ?"
                        + " AND data_category = 'incident_history'")
                .param(tenant.value())
                .query(String.class)
                .single());
    assertThat(event.get("details"))
        .isEqualTo(
            JSON.readTree(
                "{\"area\":\"ai_settings\",\"before\":{\"incident_history\":[\"claude\","
                    + "\"local-embed\",\"local-llm\",\"openai\",\"openai-embed\"]},\"after\":"
                    + "{\"incident_history\":[\"local-embed\",\"local-llm\"]}}"));
    rules.remove(DataCategory.RUNBOOK_TEXT);
    assertThatThrownBy(() -> gateway.saveDataRouting(tenant, user, rules))
        .isInstanceOf(IllegalArgumentException.class);
    rules.put(DataCategory.RUNBOOK_TEXT, Set.of("nobody"));
    assertThatThrownBy(() -> gateway.saveDataRouting(tenant, user, rules))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(events(tenant)).hasSize(1);
  }

  private static void usage(
      TenantId tenant,
      AiTask task,
      String key,
      ProviderLocation location,
      UUID group,
      UUID incident,
      int position,
      UsageOutcome outcome,
      long input,
      long output,
      String cost,
      Instant at) {
    records.insertUsage(
        tenant,
        Ids.newId(),
        new Usage(
            task,
            key,
            location,
            "model",
            group,
            incident,
            position,
            List.of("alert_data"),
            outcome,
            input,
            output,
            new BigDecimal(cost),
            at,
            at),
        at);
  }

  @Test
  @DisplayName(
      "PM-M18-04 the usage sums by provider, by task and in total, with not reported and 6-place"
          + " costs")
  void usageSums() {
    TenantId tenant = tenant();
    assertThat(gateway.usageSummary(tenant).total().empty()).isTrue();
    UUID group = Ids.newId();
    Instant t = Instant.parse("2026-12-01T10:00:00Z");
    ProviderLocation ext = ProviderLocation.EXTERNAL;
    ProviderLocation in = ProviderLocation.IN_HOUSE;
    usage(
        tenant,
        AiTask.SL_T_1,
        "claude",
        ext,
        group,
        null,
        1,
        UsageOutcome.SUCCEEDED,
        1000,
        100,
        "0.003000",
        t);
    usage(
        tenant,
        AiTask.SL_T_2,
        "claude",
        ext,
        group,
        null,
        1,
        UsageOutcome.SUCCEEDED,
        10,
        1,
        "0.000030",
        t);
    usage(
        tenant,
        AiTask.SL_T_1,
        "openai",
        ext,
        group,
        null,
        2,
        UsageOutcome.UNREACHABLE,
        0,
        0,
        "0",
        t);
    usage(
        tenant,
        AiTask.SL_T_1,
        "openai",
        ext,
        group,
        null,
        2,
        UsageOutcome.PROVIDER_ERROR,
        0,
        0,
        "0",
        t);
    usage(
        tenant,
        AiTask.SL_T_1,
        "local-llm",
        in,
        group,
        null,
        3,
        UsageOutcome.SUCCEEDED,
        0,
        0,
        "0",
        t);
    usage(
        tenant,
        AiTask.SL_T_3,
        "local-embed",
        in,
        group,
        null,
        1,
        UsageOutcome.REFUSED_BY_DATA_ROUTING,
        0,
        0,
        "0",
        t);
    UsageSummary summary = gateway.usageSummary(tenant);
    assertThat(summary.byProvider())
        .extracting(r -> r.provider().providerKey())
        .containsExactlyElementsOf(ALL);
    UsageCounts claude = summary.byProvider().get(0).counts();
    assertThat(claude)
        .isEqualTo(new UsageCounts(2, 2, 0, 0, 0, 1010, 101, new BigDecimal("0.003030"), false));
    assertThat(summary.byProvider().get(1).counts())
        .isEqualTo(new UsageCounts(0, 0, 0, 0, 1, 0, 0, new BigDecimal("0.000000"), false));
    assertThat(summary.byProvider().get(2).counts())
        .isEqualTo(new UsageCounts(1, 1, 0, 0, 0, 0, 0, new BigDecimal("0.000000"), true));
    assertThat(summary.byProvider().get(3).counts())
        .isEqualTo(new UsageCounts(2, 0, 1, 1, 0, 0, 0, new BigDecimal("0.000000"), false));
    assertThat(summary.byProvider().get(4).counts().empty()).isTrue();
    assertThat(summary.byTask()).extracting(r -> r.task()).containsExactly(AiTask.values());
    assertThat(summary.byTask().get(0).counts())
        .isEqualTo(new UsageCounts(4, 2, 1, 1, 0, 1000, 100, new BigDecimal("0.003000"), false));
    assertThat(summary.byTask().get(1).counts())
        .isEqualTo(new UsageCounts(1, 1, 0, 0, 0, 10, 1, new BigDecimal("0.000030"), false));
    assertThat(summary.byTask().get(2).counts())
        .isEqualTo(new UsageCounts(0, 0, 0, 0, 1, 0, 0, new BigDecimal("0.000000"), false));
    assertThat(summary.total())
        .isEqualTo(new UsageCounts(5, 3, 1, 1, 1, 1010, 101, new BigDecimal("0.003030"), false));
  }

  @Test
  @DisplayName("DC-S09-05 the usage pages newest first and a request group's facts")
  void usagePages() {
    TenantId tenant = tenant();
    UUID group = Ids.newId();
    UUID other = Ids.newId();
    UUID incident = Ids.newId();
    Instant t = Instant.parse("2026-12-01T10:00:00Z");
    ProviderLocation ext = ProviderLocation.EXTERNAL;
    usage(
        tenant,
        AiTask.SL_T_1,
        "claude",
        ext,
        group,
        incident,
        1,
        UsageOutcome.UNREACHABLE,
        0,
        0,
        "0",
        t);
    usage(
        tenant,
        AiTask.SL_T_1,
        "openai",
        ext,
        group,
        incident,
        2,
        UsageOutcome.UNREACHABLE,
        0,
        0,
        "0",
        t.plusSeconds(1));
    usage(
        tenant,
        AiTask.SL_T_1,
        "local-llm",
        ProviderLocation.IN_HOUSE,
        group,
        incident,
        3,
        UsageOutcome.SUCCEEDED,
        300,
        30,
        "0",
        t.plusSeconds(2));
    for (int i = 0; i < 60; i++) {
      usage(
          tenant,
          AiTask.SL_T_2,
          "claude",
          ext,
          other,
          null,
          1,
          UsageOutcome.SUCCEEDED,
          1,
          1,
          "0.000012",
          t.plusSeconds(10 + i));
    }
    UsagePage first = gateway.usageRecords(tenant, null, null, 50);
    assertThat(first.items()).hasSize(50);
    assertThat(first.group()).isNull();
    assertThat(first.items().getFirst().startedAt()).isEqualTo(t.plusSeconds(69));
    UsagePage second = gateway.usageRecords(tenant, null, first.next(), 50);
    assertThat(second.items()).hasSize(13);
    assertThat(second.next()).isNull();
    assertThat(second.items())
        .extracting(UsageRecordView::providerKey)
        .endsWith("local-llm", "openai", "claude");
    UsagePage filtered = gateway.usageRecords(tenant, group, null, 50);
    assertThat(filtered.items())
        .extracting(UsageRecordView::fallbackPosition)
        .containsExactly(3, 2, 1);
    assertThat(filtered.group()).isEqualTo(new UsagePage.Group(t, incident, 2));
    assertThat(gateway.usageRecords(tenant, Ids.newId(), null, 50).group()).isNull();
    assertThatThrownBy(() -> gateway.usageRecords(tenant, null, null, 51))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
