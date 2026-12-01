package vigil.aigateway;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vigil.aigateway.api.AiTask;
import vigil.aigateway.api.ProviderLocation;
import vigil.aigateway.api.UsageCounts;
import vigil.aigateway.api.UsageOutcome;
import vigil.aigateway.api.UsagePage;
import vigil.aigateway.api.UsagePosition;
import vigil.aigateway.api.UsageRecordView;
import vigil.shared.Actor;
import vigil.shared.TenantId;

/** The tables of {@code ai_gateway}; every statement filters by {@code tenant_id}. */
@Component
class AiGatewayRecords {

  static final JsonMapper JSON = JsonMapper.builder().build();

  /** A provider configuration (DM-E-70). */
  record ProviderConfiguration(
      String providerKey,
      String providerKind,
      UUID connectorInstanceId,
      String modelName,
      ProviderLocation location,
      BigDecimal priceInputPerMillion,
      BigDecimal priceOutputPerMillion,
      boolean active) {}

  /** An AI usage record as inserted (DM-E-74). */
  record Usage(
      AiTask task,
      String providerKey,
      ProviderLocation providerLocation,
      String modelName,
      UUID requestGroupId,
      UUID incidentId,
      int fallbackPosition,
      List<String> dataCategories,
      UsageOutcome outcome,
      long inputUnits,
      long outputUnits,
      BigDecimal cost,
      Instant startedAt,
      Instant finishedAt) {}

  /** A stored configuration row: its id and its provider keys. */
  record Row(UUID id, List<String> keys) {}

  private static final String COUNTS =
      "count(*) FILTER (WHERE outcome IN ('succeeded', 'unreachable', 'provider_error'))"
          + " AS requests, count(*) FILTER (WHERE outcome = 'succeeded') AS succeeded,"
          + " count(*) FILTER (WHERE outcome = 'unreachable') AS unreachable,"
          + " count(*) FILTER (WHERE outcome = 'provider_error') AS provider_errors,"
          + " count(*) FILTER (WHERE outcome = 'refused_by_data_routing') AS not_sent,"
          + " COALESCE(sum(input_units), 0) AS input_units,"
          + " COALESCE(sum(output_units), 0) AS output_units, COALESCE(sum(cost), 0) AS cost,"
          + " count(*) FILTER (WHERE outcome = 'succeeded'"
          + " AND (input_units <> 0 OR output_units <> 0)) AS reported";
  private static final String USAGE_COLUMNS =
      "id, created_at, task, provider_key, provider_location, model_name, request_group_id,"
          + " incident_id, fallback_position, outcome, input_units, output_units, cost,"
          + " started_at";

  private final JdbcClient jdbc;

  AiGatewayRecords(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  boolean hasRecords(TenantId tenantId) {
    return jdbc.sql(
            "SELECT EXISTS (SELECT 1 FROM ai_gateway.ai_provider_configuration WHERE tenant_id = :t)"
                + " OR EXISTS (SELECT 1 FROM ai_gateway.allowed_provider WHERE tenant_id = :t)"
                + " OR EXISTS (SELECT 1 FROM ai_gateway.task_assignment WHERE tenant_id = :t)"
                + " OR EXISTS (SELECT 1 FROM ai_gateway.data_routing_rule WHERE tenant_id = :t)")
        .param("t", tenantId.value())
        .query(Boolean.class)
        .single();
  }

  void insertConfiguration(
      TenantId tenantId, UUID id, ProviderConfiguration configuration, Instant now) {
    jdbc.sql(
            "INSERT INTO ai_gateway.ai_provider_configuration (id, tenant_id, created_at,"
                + " updated_at, provider_key, provider_kind, connector_instance_id, model_name,"
                + " location, price_input_per_million, price_output_per_million, active)"
                + " VALUES (:id, :t, :now, :now, :key, :kind, :instance, :model, :location,"
                + " :input, :output, :active)")
        .param("id", id)
        .param("t", tenantId.value())
        .param("now", Timestamp.from(now))
        .param("key", configuration.providerKey())
        .param("kind", configuration.providerKind())
        .param("instance", configuration.connectorInstanceId())
        .param("model", configuration.modelName())
        .param("location", configuration.location().key())
        .param("input", configuration.priceInputPerMillion())
        .param("output", configuration.priceOutputPerMillion())
        .param("active", configuration.active())
        .update();
  }

  void insertAllowedProvider(
      TenantId tenantId, UUID id, AiTask task, String providerKind, Instant now) {
    jdbc.sql(
            "INSERT INTO ai_gateway.allowed_provider (id, tenant_id, created_at, updated_at, task,"
                + " provider_kind) VALUES (:id, :t, :now, :now, :task, :kind)")
        .param("id", id)
        .param("t", tenantId.value())
        .param("now", Timestamp.from(now))
        .param("task", task.key())
        .param("kind", providerKind)
        .update();
  }

  void insertTaskAssignment(
      TenantId tenantId,
      UUID id,
      AiTask task,
      List<String> providerKeys,
      Actor updatedBy,
      Instant now) {
    jdbc.sql(
            "INSERT INTO ai_gateway.task_assignment (id, tenant_id, created_at, updated_at, task,"
                + " provider_keys, updated_by_kind, updated_by_user_id, updated_by_module)"
                + " VALUES (:id, :t, :now, :now, :task, CAST(:keys AS jsonb), :kind, :user,"
                + " :module)")
        .param("id", id)
        .param("t", tenantId.value())
        .param("now", Timestamp.from(now))
        .param("task", task.key())
        .param("keys", JSON.writeValueAsString(providerKeys))
        .param("kind", actorKind(updatedBy))
        .param("user", updatedBy.userId())
        .param("module", updatedBy.module())
        .update();
  }

  void insertDataRoutingRule(
      TenantId tenantId,
      UUID id,
      String dataCategory,
      List<String> allowedProviderKeys,
      Actor updatedBy,
      Instant now) {
    jdbc.sql(
            "INSERT INTO ai_gateway.data_routing_rule (id, tenant_id, created_at, updated_at,"
                + " data_category, allowed_provider_keys, updated_by_kind, updated_by_user_id,"
                + " updated_by_module) VALUES (:id, :t, :now, :now, :category,"
                + " CAST(:keys AS jsonb), :kind, :user, :module)")
        .param("id", id)
        .param("t", tenantId.value())
        .param("now", Timestamp.from(now))
        .param("category", dataCategory)
        .param("keys", JSON.writeValueAsString(allowedProviderKeys))
        .param("kind", actorKind(updatedBy))
        .param("user", updatedBy.userId())
        .param("module", updatedBy.module())
        .update();
  }

  /** The tenant's provider configurations by key. */
  Map<String, ProviderConfiguration> configurations(TenantId tenantId) {
    Map<String, ProviderConfiguration> byKey = new LinkedHashMap<>();
    jdbc.sql(
            "SELECT provider_key, provider_kind, connector_instance_id, model_name, location,"
                + " price_input_per_million, price_output_per_million, active"
                + " FROM ai_gateway.ai_provider_configuration WHERE tenant_id = :t"
                + " ORDER BY provider_key COLLATE \"C\"")
        .param("t", tenantId.value())
        .query(
            (rs, row) ->
                new ProviderConfiguration(
                    rs.getString("provider_key"),
                    rs.getString("provider_kind"),
                    rs.getObject("connector_instance_id", UUID.class),
                    rs.getString("model_name"),
                    "in_house".equals(rs.getString("location"))
                        ? ProviderLocation.IN_HOUSE
                        : ProviderLocation.EXTERNAL,
                    rs.getBigDecimal("price_input_per_million"),
                    rs.getBigDecimal("price_output_per_million"),
                    rs.getBoolean("active")))
        .list()
        .forEach(configuration -> byKey.put(configuration.providerKey(), configuration));
    return byKey;
  }

  /** The provider kinds allowed for the task (DM-E-71). */
  Set<String> allowedKinds(TenantId tenantId, AiTask task) {
    return new LinkedHashSet<>(
        jdbc.sql(
                "SELECT provider_kind FROM ai_gateway.allowed_provider"
                    + " WHERE tenant_id = :t AND task = :task ORDER BY provider_kind COLLATE \"C\"")
            .param("t", tenantId.value())
            .param("task", task.key())
            .query(String.class)
            .list());
  }

  /** The provider keys of the task's assignment in order, or empty when it has none. */
  Optional<List<String>> taskAssignment(TenantId tenantId, AiTask task) {
    return jdbc.sql(
            "SELECT provider_keys::text FROM ai_gateway.task_assignment"
                + " WHERE tenant_id = :t AND task = :task")
        .param("t", tenantId.value())
        .param("task", task.key())
        .query(String.class)
        .optional()
        .map(AiGatewayRecords::keys);
  }

  /** The allowed provider keys of each data category that has a rule (DM-E-73). */
  Map<String, Set<String>> dataRoutingRules(TenantId tenantId) {
    Map<String, Set<String>> rules = new LinkedHashMap<>();
    jdbc.sql(
            "SELECT data_category, allowed_provider_keys::text AS keys"
                + " FROM ai_gateway.data_routing_rule WHERE tenant_id = :t")
        .param("t", tenantId.value())
        .query(
            (rs, row) ->
                Map.entry(rs.getString("data_category"), Set.copyOf(keys(rs.getString("keys")))))
        .list()
        .forEach(entry -> rules.put(entry.getKey(), entry.getValue()));
    return rules;
  }

  /** The task's assignment row, locked until the transaction ends; empty when it has none. */
  Optional<Row> lockTaskAssignment(TenantId tenantId, AiTask task) {
    return jdbc.sql(
            "SELECT id, provider_keys::text AS keys FROM ai_gateway.task_assignment"
                + " WHERE tenant_id = :t AND task = :task FOR UPDATE")
        .param("t", tenantId.value())
        .param("task", task.key())
        .query((rs, row) -> new Row(rs.getObject("id", UUID.class), keys(rs.getString("keys"))))
        .optional();
  }

  void updateTaskAssignment(
      TenantId tenantId, UUID id, List<String> providerKeys, Actor updatedBy, Instant now) {
    update("task_assignment", "provider_keys", tenantId, id, providerKeys, updatedBy, now);
  }

  /** The data routing rule rows by category, locked until the transaction ends. */
  Map<String, Row> lockDataRoutingRules(TenantId tenantId) {
    Map<String, Row> rows = new LinkedHashMap<>();
    jdbc.sql(
            "SELECT id, data_category, allowed_provider_keys::text AS keys"
                + " FROM ai_gateway.data_routing_rule WHERE tenant_id = :t FOR UPDATE")
        .param("t", tenantId.value())
        .query(
            (rs, row) ->
                Map.entry(
                    rs.getString("data_category"),
                    new Row(rs.getObject("id", UUID.class), keys(rs.getString("keys")))))
        .list()
        .forEach(entry -> rows.put(entry.getKey(), entry.getValue()));
    return rows;
  }

  void updateDataRoutingRule(
      TenantId tenantId, UUID id, List<String> providerKeys, Actor updatedBy, Instant now) {
    update(
        "data_routing_rule", "allowed_provider_keys", tenantId, id, providerKeys, updatedBy, now);
  }

  private void update(
      String table,
      String column,
      TenantId tenantId,
      UUID id,
      List<String> providerKeys,
      Actor updatedBy,
      Instant now) {
    jdbc.sql(
            "UPDATE ai_gateway."
                + table
                + " SET "
                + column
                + " = CAST(:keys AS jsonb), updated_at = :now, updated_by_kind = :kind,"
                + " updated_by_user_id = :user, updated_by_module = :module"
                + " WHERE tenant_id = :t AND id = :id")
        .param("keys", JSON.writeValueAsString(providerKeys))
        .param("now", Timestamp.from(now))
        .param("kind", actorKind(updatedBy))
        .param("user", updatedBy.userId())
        .param("module", updatedBy.module())
        .param("t", tenantId.value())
        .param("id", id)
        .update();
  }

  /** The usage sums of every usage record of the tenant, grouped by provider key. */
  Map<String, UsageCounts> usageByProvider(TenantId tenantId) {
    return usageBy(tenantId, "provider_key");
  }

  /** The usage sums of every usage record of the tenant, grouped by task key. */
  Map<String, UsageCounts> usageByTask(TenantId tenantId) {
    return usageBy(tenantId, "task");
  }

  /** The usage sums of every usage record of the tenant. */
  UsageCounts usageTotal(TenantId tenantId) {
    return jdbc.sql("SELECT " + COUNTS + " FROM ai_gateway.ai_usage_record WHERE tenant_id = :t")
        .param("t", tenantId.value())
        .query((rs, row) -> counts(rs))
        .single();
  }

  private Map<String, UsageCounts> usageBy(TenantId tenantId, String column) {
    Map<String, UsageCounts> rows = new LinkedHashMap<>();
    jdbc.sql(
            "SELECT "
                + column
                + " AS group_key, "
                + COUNTS
                + " FROM ai_gateway.ai_usage_record WHERE tenant_id = :t GROUP BY "
                + column)
        .param("t", tenantId.value())
        .query((rs, row) -> Map.entry(rs.getString("group_key"), counts(rs)))
        .list()
        .forEach(entry -> rows.put(entry.getKey(), entry.getValue()));
    return rows;
  }

  private static UsageCounts counts(ResultSet rs) throws SQLException {
    long succeeded = rs.getLong("succeeded");
    return new UsageCounts(
        rs.getLong("requests"),
        succeeded,
        rs.getLong("unreachable"),
        rs.getLong("provider_errors"),
        rs.getLong("not_sent"),
        rs.getLong("input_units"),
        rs.getLong("output_units"),
        rs.getBigDecimal("cost").setScale(6, RoundingMode.HALF_UP),
        succeeded > 0 && rs.getLong("reported") == 0);
  }

  /**
   * At most {@code fetch} usage records newest first ({@code created_at}, then {@code id}), all or
   * only the request group's, after the position.
   */
  List<UsageRecordView> usageRecords(
      TenantId tenantId, UUID requestGroupId, UsagePosition after, int fetch) {
    StringBuilder sql =
        new StringBuilder(
            "SELECT " + USAGE_COLUMNS + " FROM ai_gateway.ai_usage_record WHERE tenant_id = :t");
    Map<String, Object> params = new LinkedHashMap<>();
    params.put("t", tenantId.value());
    if (requestGroupId != null) {
      sql.append(" AND request_group_id = :group");
      params.put("group", requestGroupId);
    }
    if (after != null) {
      sql.append(" AND (created_at, id) < (:afterAt, :afterId)");
      params.put("afterAt", Timestamp.from(after.createdAt()));
      params.put("afterId", after.id());
    }
    sql.append(" ORDER BY created_at DESC, id DESC LIMIT :fetch");
    params.put("fetch", fetch);
    return jdbc.sql(sql.toString())
        .params(params)
        .query(
            (rs, row) ->
                new UsageRecordView(
                    rs.getObject("id", UUID.class),
                    rs.getTimestamp("created_at").toInstant(),
                    AiTask.fromKey(rs.getString("task")).orElseThrow(),
                    rs.getString("provider_key"),
                    "in_house".equals(rs.getString("provider_location"))
                        ? ProviderLocation.IN_HOUSE
                        : ProviderLocation.EXTERNAL,
                    rs.getString("model_name"),
                    rs.getObject("request_group_id", UUID.class),
                    rs.getObject("incident_id", UUID.class),
                    rs.getInt("fallback_position"),
                    outcome(rs.getString("outcome")),
                    rs.getLong("input_units"),
                    rs.getLong("output_units"),
                    rs.getBigDecimal("cost"),
                    rs.getTimestamp("started_at").toInstant()))
        .list();
  }

  /** The facts of a request group, or empty when it has no record. */
  Optional<UsagePage.Group> usageGroup(TenantId tenantId, UUID requestGroupId) {
    return jdbc.sql(
            "SELECT count(*) AS records, min(started_at) AS started,"
                + " (array_agg(incident_id) FILTER (WHERE incident_id IS NOT NULL))[1]"
                + " AS incident, count(*) FILTER (WHERE provider_location = 'external'"
                + " AND outcome IN ('succeeded', 'unreachable', 'provider_error')) AS external"
                + " FROM ai_gateway.ai_usage_record WHERE tenant_id = :t"
                + " AND request_group_id = :group")
        .param("t", tenantId.value())
        .param("group", requestGroupId)
        .query(
            (rs, row) ->
                rs.getLong("records") == 0
                    ? null
                    : new UsagePage.Group(
                        rs.getTimestamp("started").toInstant(),
                        rs.getObject("incident", UUID.class),
                        rs.getLong("external")))
        .optional();
  }

  private static UsageOutcome outcome(String key) {
    for (UsageOutcome outcome : UsageOutcome.values()) {
      if (outcome.key().equals(key)) {
        return outcome;
      }
    }
    throw new IllegalStateException("unknown outcome " + key);
  }

  void insertUsage(TenantId tenantId, UUID id, Usage usage, Instant now) {
    jdbc.sql(
            "INSERT INTO ai_gateway.ai_usage_record (id, tenant_id, created_at, task,"
                + " provider_key, provider_location, model_name, request_group_id, incident_id,"
                + " fallback_position, data_categories, outcome, input_units, output_units, cost,"
                + " started_at, finished_at) VALUES (:id, :t, :now, :task, :key, :location,"
                + " :model, :group, :incident, :position, CAST(:categories AS jsonb), :outcome,"
                + " :input, :output, :cost, :started, :finished)")
        .param("id", id)
        .param("t", tenantId.value())
        .param("now", Timestamp.from(now))
        .param("task", usage.task().key())
        .param("key", usage.providerKey())
        .param("location", usage.providerLocation().key())
        .param("model", usage.modelName())
        .param("group", usage.requestGroupId())
        .param("incident", usage.incidentId())
        .param("position", (long) usage.fallbackPosition())
        .param("categories", JSON.writeValueAsString(usage.dataCategories()))
        .param("outcome", usage.outcome().key())
        .param("input", usage.inputUnits())
        .param("output", usage.outputUnits())
        .param("cost", usage.cost())
        .param("started", Timestamp.from(usage.startedAt()))
        .param("finished", Timestamp.from(usage.finishedAt()))
        .update();
  }

  private static List<String> keys(String json) {
    List<String> keys = new ArrayList<>();
    for (JsonNode key : JSON.readTree(json)) {
      keys.add(key.stringValue());
    }
    return keys;
  }

  private static String actorKind(Actor actor) {
    return actor.kind() == Actor.Kind.USER ? "user" : "module";
  }
}
