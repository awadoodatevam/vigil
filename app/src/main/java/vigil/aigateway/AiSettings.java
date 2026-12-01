package vigil.aigateway;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import vigil.aigateway.AiGatewayRecords.ProviderConfiguration;
import vigil.aigateway.AiGatewayRecords.Row;
import vigil.aigateway.api.AiSettingsView;
import vigil.aigateway.api.AiTask;
import vigil.aigateway.api.DataCategory;
import vigil.aigateway.api.ProviderView;
import vigil.aigateway.api.TaskProviderChanged;
import vigil.aigateway.api.UsageCounts;
import vigil.aigateway.api.UsagePage;
import vigil.aigateway.api.UsagePosition;
import vigil.aigateway.api.UsageRecordView;
import vigil.aigateway.api.UsageSummary;
import vigil.audit.api.AuditEntry;
import vigil.audit.api.AuditEventType;
import vigil.audit.api.AuditService;
import vigil.audit.api.ConfigurationArea;
import vigil.shared.Actor;
import vigil.shared.Ids;
import vigil.shared.TenantId;
import vigil.shared.Timestamps;
import vigil.shared.VigilError;

/**
 * The AI settings of DC-S09 (P-39 spec Section 6.2): the settings read, the saves of task
 * assignments and data routing with their audit events and {@code TaskProviderChanged}, and the
 * usage reads.
 */
@Component
class AiSettings {

  static final String NOT_SAVED = "The AI settings were not saved.";
  private static final Logger LOG = LoggerFactory.getLogger(AiSettings.class);
  private static final int LIMIT_MAX = 50;

  private final AiGatewayRecords records;
  private final AuditService audit;
  private final ApplicationEventPublisher events;
  private final TransactionTemplate tx;
  private final TransactionTemplate readTx;
  private final Clock clock;

  AiSettings(
      AiGatewayRecords records,
      AuditService audit,
      ApplicationEventPublisher events,
      PlatformTransactionManager transactionManager,
      Clock clock) {
    this.records = records;
    this.audit = audit;
    this.events = events;
    this.tx = new TransactionTemplate(transactionManager);
    this.readTx = new TransactionTemplate(transactionManager);
    this.readTx.setReadOnly(true);
    this.clock = clock;
  }

  AiSettingsView settings(TenantId tenantId) {
    required(tenantId);
    return readTx.execute(status -> read(tenantId));
  }

  private AiSettingsView read(TenantId tenantId) {
    List<ProviderView> providers =
        records.configurations(tenantId).values().stream().map(AiSettings::view).toList();
    List<AiSettingsView.TaskSettings> tasks = new ArrayList<>();
    for (AiTask task : AiTask.values()) {
      tasks.add(
          new AiSettingsView.TaskSettings(
              task,
              List.copyOf(records.allowedKinds(tenantId, task)),
              records.taskAssignment(tenantId, task).orElse(List.of())));
    }
    Map<String, Set<String>> rules = records.dataRoutingRules(tenantId);
    List<AiSettingsView.DataRouting> routing = new ArrayList<>();
    for (DataCategory category : DataCategory.values()) {
      routing.add(
          new AiSettingsView.DataRouting(
              category, sorted(rules.getOrDefault(category.key(), Set.of()))));
    }
    return new AiSettingsView(providers, List.copyOf(tasks), List.copyOf(routing));
  }

  List<String> saveTaskAssignment(
      TenantId tenantId, UUID userId, AiTask task, List<String> providerKeys) {
    required(tenantId, userId, task, providerKeys);
    providerKeys.forEach(AiSettings::required);
    return tx.execute(status -> saveAssignment(tenantId, userId, task, List.copyOf(providerKeys)));
  }

  private List<String> saveAssignment(
      TenantId tenantId, UUID userId, AiTask task, List<String> keys) {
    Optional<Row> stored = records.lockTaskAssignment(tenantId, task);
    Map<String, ProviderConfiguration> configurations = records.configurations(tenantId);
    for (String key : keys) {
      if (!configurations.containsKey(key)) {
        throw new IllegalArgumentException("provider key " + key + ": not a configured provider");
      }
    }
    List<String> problems =
        problems(task, keys, configurations, records.allowedKinds(tenantId, task));
    if (!problems.isEmpty()) {
      throw new VigilError(VigilError.Code.INVALID, NOT_SAVED, Map.of("problems", problems));
    }
    List<String> before = stored.map(Row::keys).orElse(List.of());
    if (before.equals(keys)) {
      return keys;
    }
    Instant now = Timestamps.now(clock);
    Actor user = Actor.user(userId);
    UUID id;
    if (stored.isPresent()) {
      id = stored.get().id();
      records.updateTaskAssignment(tenantId, id, keys, user, now);
    } else {
      id = Ids.newId();
      records.insertTaskAssignment(tenantId, id, task, keys, user, now);
    }
    ObjectNode details = AiGatewayRecords.JSON.createObjectNode();
    details.put("area", ConfigurationArea.AI_SETTINGS.key());
    details.set("before", assignmentJson(task, before));
    details.set("after", assignmentJson(task, keys));
    audit.append(
        new AuditEntry(
            tenantId,
            now,
            user,
            AuditEventType.CONFIGURATION_CHANGED,
            "TaskAssignment",
            id,
            null,
            AiTexts.assignmentSummary(task, keys, configurations),
            AiGatewayRecords.JSON.writeValueAsString(details)));
    if (task == AiTask.SL_T_3) {
      events.publishEvent(new TaskProviderChanged(tenantId, AiTask.SL_T_3, keys.getFirst()));
    }
    LOG.info("task assignment {} of tenant {} saved", task.key(), tenantId.value());
    return keys;
  }

  /** The refusals of DC-TX-11 for a task assignment, in the order of P-39 spec Section 6.2. */
  static List<String> problems(
      AiTask task,
      List<String> keys,
      Map<String, ProviderConfiguration> configurations,
      Set<String> allowedKinds) {
    List<String> problems = new ArrayList<>();
    if (task == AiTask.SL_T_3) {
      if (keys.size() != 1) {
        problems.add("Similar-incident search needs exactly one provider.");
      }
    } else if (keys.isEmpty()) {
      problems.add(AiTexts.taskName(task) + ": at least one provider is needed.");
    }
    Map<String, Integer> seen = new LinkedHashMap<>();
    for (String key : keys) {
      int occurrence = seen.merge(key, 1, Integer::sum);
      ProviderConfiguration configuration = configurations.get(key);
      String name = AiTexts.displayName(configuration);
      if (occurrence == 1
          && (!configuration.active() || !allowedKinds.contains(configuration.providerKind()))) {
        problems.add(name + " is not allowed for " + AiTexts.taskName(task) + ".");
      } else if (occurrence == 2) {
        problems.add(name + " appears twice.");
      }
    }
    return problems;
  }

  private static ObjectNode assignmentJson(AiTask task, List<String> keys) {
    ObjectNode node = AiGatewayRecords.JSON.createObjectNode();
    node.put("task", task.key());
    ArrayNode array = node.putArray("provider_keys");
    keys.forEach(array::add);
    return node;
  }

  Map<DataCategory, List<String>> saveDataRouting(
      TenantId tenantId, UUID userId, Map<DataCategory, Set<String>> rules) {
    required(tenantId, userId, rules);
    if (rules.size() != DataCategory.values().length) {
      throw new IllegalArgumentException("rules: every category exactly once");
    }
    Map<DataCategory, List<String>> requested = new EnumMap<>(DataCategory.class);
    for (DataCategory category : DataCategory.values()) {
      Set<String> keys = rules.get(category);
      if (keys == null || keys.stream().anyMatch(key -> key == null)) {
        throw new IllegalArgumentException("rules: every category exactly once");
      }
      requested.put(category, sorted(keys));
    }
    return tx.execute(status -> saveRouting(tenantId, userId, requested));
  }

  private Map<DataCategory, List<String>> saveRouting(
      TenantId tenantId, UUID userId, Map<DataCategory, List<String>> requested) {
    Map<String, Row> stored = records.lockDataRoutingRules(tenantId);
    Set<String> configured = records.configurations(tenantId).keySet();
    requested
        .values()
        .forEach(
            keys -> {
              if (!configured.containsAll(keys)) {
                throw new IllegalArgumentException(
                    "rules: a key that is not a configured provider");
              }
            });
    Instant now = Timestamps.now(clock);
    Actor user = Actor.user(userId);
    List<DataCategory> changed = new ArrayList<>();
    UUID subject = null;
    ObjectNode before = AiGatewayRecords.JSON.createObjectNode();
    ObjectNode after = AiGatewayRecords.JSON.createObjectNode();
    for (DataCategory category : DataCategory.values()) {
      Row row = stored.get(category.key());
      List<String> old = row == null ? List.of() : sorted(new HashSet<>(row.keys()));
      List<String> keys = requested.get(category);
      if (row != null && old.equals(keys)) {
        continue;
      }
      UUID id;
      if (row == null) {
        id = Ids.newId();
        records.insertDataRoutingRule(tenantId, id, category.key(), keys, user, now);
      } else {
        id = row.id();
        records.updateDataRoutingRule(tenantId, id, keys, user, now);
      }
      if (subject == null) {
        subject = id;
      }
      changed.add(category);
      ArrayNode previous = before.putArray(category.key());
      old.forEach(previous::add);
      ArrayNode array = after.putArray(category.key());
      keys.forEach(array::add);
    }
    if (!changed.isEmpty()) {
      ObjectNode details = AiGatewayRecords.JSON.createObjectNode();
      details.put("area", ConfigurationArea.AI_SETTINGS.key());
      details.set("before", before);
      details.set("after", after);
      audit.append(
          new AuditEntry(
              tenantId,
              now,
              user,
              AuditEventType.CONFIGURATION_CHANGED,
              "DataRoutingRule",
              subject,
              null,
              AiTexts.routingSummary(changed),
              AiGatewayRecords.JSON.writeValueAsString(details)));
      LOG.info("data routing of tenant {} saved", tenantId.value());
    }
    return new LinkedHashMap<>(requested);
  }

  UsageSummary usageSummary(TenantId tenantId) {
    required(tenantId);
    return readTx.execute(
        status -> {
          Map<String, UsageCounts> byProvider = records.usageByProvider(tenantId);
          Map<String, UsageCounts> byTask = records.usageByTask(tenantId);
          List<UsageSummary.ProviderRow> providers =
              records.configurations(tenantId).values().stream()
                  .map(
                      c ->
                          new UsageSummary.ProviderRow(
                              view(c), byProvider.getOrDefault(c.providerKey(), zero())))
                  .toList();
          List<UsageSummary.TaskRow> tasks = new ArrayList<>();
          for (AiTask task : AiTask.values()) {
            tasks.add(new UsageSummary.TaskRow(task, byTask.getOrDefault(task.key(), zero())));
          }
          return new UsageSummary(providers, List.copyOf(tasks), records.usageTotal(tenantId));
        });
  }

  UsagePage usageRecords(TenantId tenantId, UUID requestGroupId, UsagePosition after, int limit) {
    required(tenantId);
    if (limit < 1 || limit > LIMIT_MAX) {
      throw new IllegalArgumentException("limit: 1 to 50");
    }
    if (after != null) {
      required(after.createdAt(), after.id());
    }
    return readTx.execute(
        status -> {
          List<UsageRecordView> rows =
              records.usageRecords(tenantId, requestGroupId, after, limit + 1);
          UsagePosition next = null;
          if (rows.size() > limit) {
            rows = rows.subList(0, limit);
            UsageRecordView last = rows.getLast();
            next = new UsagePosition(last.createdAt(), last.id());
          }
          UsagePage.Group group =
              requestGroupId == null
                  ? null
                  : records.usageGroup(tenantId, requestGroupId).orElse(null);
          return new UsagePage(List.copyOf(rows), next, group);
        });
  }

  static ProviderView view(ProviderConfiguration c) {
    return new ProviderView(
        c.providerKey(), c.providerKind(), c.location(), c.modelName(), c.active());
  }

  private static UsageCounts zero() {
    return new UsageCounts(0, 0, 0, 0, 0, 0, 0, BigDecimal.ZERO.setScale(6), false);
  }

  private static List<String> sorted(Set<String> keys) {
    return List.copyOf(new TreeSet<>(keys));
  }

  private static void required(Object... arguments) {
    for (Object argument : arguments) {
      if (argument == null) {
        throw new IllegalArgumentException("a required argument is missing");
      }
    }
  }
}
