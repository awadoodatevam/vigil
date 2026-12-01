package vigil.api;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;
import vigil.aigateway.api.AiGatewayService;
import vigil.aigateway.api.AiSettingsView;
import vigil.aigateway.api.AiTask;
import vigil.aigateway.api.DataCategory;
import vigil.aigateway.api.ProviderView;
import vigil.aigateway.api.UsageCounts;
import vigil.aigateway.api.UsagePage;
import vigil.aigateway.api.UsagePosition;
import vigil.aigateway.api.UsageRecordView;
import vigil.aigateway.api.UsageSummary;
import vigil.identity.api.Permission;
import vigil.incidents.api.IncidentService;
import vigil.incidents.api.IncidentView;
import vigil.knowledge.api.KnowledgeService;
import vigil.knowledge.api.KnowledgeSettingsView;
import vigil.shared.TenantId;
import vigil.shared.VigilError;
import vigil.shared.VigilError.Code;

/** AR-I-60 to AR-I-64: the AI settings screen's operations (P-39 spec Section 6.3). */
@RestController
@Profile("!migrate")
class AiSettingsController {

  private final AiGatewayService gateway;
  private final KnowledgeService knowledge;
  private final IncidentService incidents;

  AiSettingsController(
      AiGatewayService gateway, KnowledgeService knowledge, IncidentService incidents) {
    this.gateway = gateway;
    this.knowledge = knowledge;
    this.incidents = incidents;
  }

  /** AR-I-60's answer. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Settings(
      List<Provider> providers, List<Task> tasks, List<Routing> dataRouting, Embedding embedding) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Provider(
      String providerKey, String providerKind, String modelName, String location, boolean active) {}

  /** A task (AR-I-60) and AR-I-61's answer. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Task(String task, List<String> allowedKinds, List<String> providerKeys) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Routing(String dataCategory, List<String> allowedProviderKeys) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Embedding(String state, long pastIncidents) {}

  /** AR-I-62's answer. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record DataRouting(List<Routing> dataRouting) {}

  /** AR-I-63's answer. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Summary(List<ProviderUsage> byProvider, List<TaskUsage> byTask, Counts total) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Counts(
      long requests,
      long succeeded,
      long unreachable,
      long providerErrors,
      long notSent,
      long inputUnits,
      long outputUnits,
      String cost,
      boolean unitsNotReported) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record ProviderUsage(
      String providerKey,
      String providerKind,
      String modelName,
      String location,
      long requests,
      long succeeded,
      long unreachable,
      long providerErrors,
      long notSent,
      long inputUnits,
      long outputUnits,
      String cost,
      boolean unitsNotReported) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record TaskUsage(
      String task,
      long requests,
      long succeeded,
      long unreachable,
      long providerErrors,
      long notSent,
      long inputUnits,
      long outputUnits,
      String cost,
      boolean unitsNotReported) {}

  /** AR-I-64's answer. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Records(List<UsageLine> items, String nextCursor, Group group) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record UsageLine(
      String startedAt,
      String task,
      String providerKey,
      String providerKind,
      String modelName,
      String location,
      int fallbackPosition,
      String outcome,
      long inputUnits,
      long outputUnits,
      String cost,
      Long incidentNumber) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Group(Long incidentNumber, String startedAt, long externalRequests) {}

  // AR-I-60

  @GetMapping("/api/v1/ai/settings")
  @RequiresPermission(Permission.VIEW)
  Settings settings(TenantId tenant) {
    AiSettingsView view = gateway.settings(tenant);
    KnowledgeSettingsView knowledgeSettings =
        knowledge.settings(tenant).orElseThrow(() -> new VigilError(Code.NOT_FOUND));
    return new Settings(
        view.providers().stream().map(AiSettingsController::provider).toList(),
        view.tasks().stream()
            .map(t -> new Task(t.task().key(), t.allowedKinds(), t.providerKeys()))
            .toList(),
        view.dataRouting().stream()
            .map(r -> new Routing(r.dataCategory().key(), r.allowedProviderKeys()))
            .toList(),
        new Embedding(
            knowledgeSettings.embeddingState().key(), knowledge.pastIncidents(tenant).size()));
  }

  private static Provider provider(ProviderView p) {
    return new Provider(
        p.providerKey(), p.providerKind(), p.modelName(), p.location().key(), p.active());
  }

  // AR-I-61

  @PutMapping("/api/v1/ai/task-assignments/{task}")
  @RequiresPermission(Permission.MANAGE_AI_SETTINGS)
  Task saveTask(
      ApiCaller caller, @PathVariable("task") String taskKey, @RequestBody JsonNode body) {
    AiTask task = AiTask.fromKey(taskKey).orElseThrow(() -> new VigilError(Code.NOT_FOUND));
    if (body == null || !body.isObject()) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    List<String> keys = strings(body.get("provider_keys"));
    List<String> saved;
    try {
      saved = gateway.saveTaskAssignment(caller.tenantId(), caller.user().id(), task, keys);
    } catch (IllegalArgumentException e) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    List<String> allowed =
        gateway.settings(caller.tenantId()).tasks().stream()
            .filter(t -> t.task() == task)
            .findFirst()
            .map(AiSettingsView.TaskSettings::allowedKinds)
            .orElse(List.of());
    return new Task(task.key(), allowed, saved);
  }

  // AR-I-62

  @PutMapping("/api/v1/ai/data-routing")
  @RequiresPermission(Permission.MANAGE_AI_SETTINGS)
  DataRouting saveRouting(ApiCaller caller, @RequestBody JsonNode body) {
    if (body == null || !body.isObject()) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    JsonNode rules = body.get("rules");
    if (rules == null || !rules.isArray()) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    Map<DataCategory, Set<String>> request = new EnumMap<>(DataCategory.class);
    for (JsonNode rule : rules) {
      if (!rule.isObject()) {
        throw new VigilError(Code.BAD_REQUEST);
      }
      JsonNode category = rule.get("data_category");
      if (category == null || !category.isString()) {
        throw new VigilError(Code.BAD_REQUEST);
      }
      DataCategory known =
          DataCategory.fromKey(category.stringValue())
              .orElseThrow(() -> new VigilError(Code.BAD_REQUEST));
      if (request.put(known, new HashSet<>(strings(rule.get("allowed_provider_keys")))) != null) {
        throw new VigilError(Code.BAD_REQUEST);
      }
    }
    Map<DataCategory, List<String>> saved;
    try {
      saved = gateway.saveDataRouting(caller.tenantId(), caller.user().id(), request);
    } catch (IllegalArgumentException e) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    List<Routing> routing = new ArrayList<>();
    saved.forEach((category, keys) -> routing.add(new Routing(category.key(), keys)));
    return new DataRouting(routing);
  }

  // AR-I-63

  @GetMapping("/api/v1/ai/usage/summary")
  @RequiresPermission(Permission.VIEW)
  Summary summary(TenantId tenant) {
    UsageSummary summary = gateway.usageSummary(tenant);
    return new Summary(
        summary.byProvider().stream()
            .map(
                row -> {
                  ProviderView p = row.provider();
                  UsageCounts c = row.counts();
                  return new ProviderUsage(
                      p.providerKey(),
                      p.providerKind(),
                      p.modelName(),
                      p.location().key(),
                      c.requests(),
                      c.succeeded(),
                      c.unreachable(),
                      c.providerErrors(),
                      c.notSent(),
                      c.inputUnits(),
                      c.outputUnits(),
                      cost(c.cost()),
                      c.unitsNotReported());
                })
            .toList(),
        summary.byTask().stream()
            .map(
                row -> {
                  UsageCounts c = row.counts();
                  return new TaskUsage(
                      row.task().key(),
                      c.requests(),
                      c.succeeded(),
                      c.unreachable(),
                      c.providerErrors(),
                      c.notSent(),
                      c.inputUnits(),
                      c.outputUnits(),
                      cost(c.cost()),
                      c.unitsNotReported());
                })
            .toList(),
        counts(summary.total()));
  }

  private static Counts counts(UsageCounts c) {
    return new Counts(
        c.requests(),
        c.succeeded(),
        c.unreachable(),
        c.providerErrors(),
        c.notSent(),
        c.inputUnits(),
        c.outputUnits(),
        cost(c.cost()),
        c.unitsNotReported());
  }

  /** A cost as a decimal text with 6 places. */
  private static String cost(BigDecimal cost) {
    return cost.setScale(6, RoundingMode.HALF_UP).toPlainString();
  }

  // AR-I-64

  @GetMapping("/api/v1/ai/usage/records")
  @RequiresPermission(Permission.VIEW)
  Records records(
      TenantId tenant,
      @RequestParam(name = "request_group_id", required = false) String requestGroupId,
      @RequestParam(name = "limit", required = false) String limit,
      @RequestParam(name = "after", required = false) String after) {
    UUID group = null;
    if (requestGroupId != null) {
      if (!IncidentGuard.UUID_TEXT.matcher(requestGroupId).matches()) {
        throw new VigilError(Code.BAD_REQUEST);
      }
      group = UUID.fromString(requestGroupId);
    }
    int size = IncidentCursor.limit(limit);
    PageCursor.Parts parts = PageCursor.withId(after);
    UsagePosition position =
        parts == null ? null : new UsagePosition(parts.at(), PageCursor.id(parts));
    UsagePage page = gateway.usageRecords(tenant, group, position, size);
    Map<UUID, Optional<Long>> numbers = new HashMap<>();
    Map<String, String> kinds = new HashMap<>();
    gateway.settings(tenant).providers().forEach(p -> kinds.put(p.providerKey(), p.providerKind()));
    List<UsageLine> items = new ArrayList<>();
    for (UsageRecordView r : page.items()) {
      items.add(
          new UsageLine(
              ApiTimes.format(r.startedAt()),
              r.task().key(),
              r.providerKey(),
              kinds.get(r.providerKey()),
              r.modelName(),
              r.location().key(),
              r.fallbackPosition(),
              r.outcome().key(),
              r.inputUnits(),
              r.outputUnits(),
              cost(r.cost()),
              number(tenant, r.incidentId(), numbers)));
    }
    String next =
        page.next() == null
            ? null
            : PageCursor.encode(page.next().createdAt(), page.next().id().toString());
    Group facts =
        page.group() == null
            ? null
            : new Group(
                number(tenant, page.group().incidentId(), numbers),
                ApiTimes.format(page.group().startedAt()),
                page.group().externalRequests());
    return new Records(items, next, facts);
  }

  private Long number(TenantId tenant, UUID incidentId, Map<UUID, Optional<Long>> numbers) {
    if (incidentId == null) {
      return null;
    }
    return numbers
        .computeIfAbsent(incidentId, id -> incidents.incident(tenant, id).map(IncidentView::number))
        .orElse(null);
  }

  /** A list of texts; anything else is bad_request. */
  private static List<String> strings(JsonNode node) {
    if (node == null || !node.isArray()) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    List<String> values = new ArrayList<>();
    for (JsonNode value : node) {
      if (!value.isString()) {
        throw new VigilError(Code.BAD_REQUEST);
      }
      values.add(value.stringValue());
    }
    return values;
  }
}
