package vigil.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;
import vigil.identity.api.IdentityService;
import vigil.identity.api.Permission;
import vigil.incidents.api.Severity;
import vigil.routing.api.OwnerMode;
import vigil.routing.api.RoutingCondition;
import vigil.routing.api.RoutingField;
import vigil.routing.api.RoutingOperator;
import vigil.routing.api.RoutingRule;
import vigil.routing.api.RoutingService;
import vigil.routing.api.RuleSetView;
import vigil.servicemap.api.ServiceMapService;
import vigil.shared.TenantId;
import vigil.shared.VigilError;
import vigil.shared.VigilError.Code;

/** AR-I-55 and AR-I-56: the routing rules screen's operations (P-38 spec Section 6.2). */
@RestController
@Profile("!migrate")
class RoutingController {

  private final RoutingService routing;
  private final IdentityService identity;
  private final ServiceMapService serviceMap;

  RoutingController(
      RoutingService routing, IdentityService identity, ServiceMapService serviceMap) {
    this.routing = routing;
    this.identity = identity;
    this.serviceMap = serviceMap;
  }

  /** AR-I-55 and AR-I-56's answer. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record RuleSet(long revision, ActorName savedBy, String savedAt, List<Rule> rules) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Rule(
      String ruleKey,
      String name,
      List<Condition> conditions,
      String severity,
      String ownerMode,
      String ownerTeamKey,
      List<String> informedTeamKeys,
      boolean informAffectedServiceOwners) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Condition(String field, String operator, List<String> values) {}

  @GetMapping("/api/v1/routing/rules")
  @RequiresPermission(Permission.VIEW)
  RuleSet rules(TenantId tenant) {
    return answer(
        tenant, routing.ruleSet(tenant).orElseThrow(() -> new VigilError(Code.NOT_FOUND)));
  }

  @PutMapping("/api/v1/routing/rules")
  @RequiresPermission(Permission.MANAGE_ROUTING)
  RuleSet save(ApiCaller caller, @RequestBody JsonNode body) {
    if (body == null || !body.isObject()) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    JsonNode base = body.get("base_revision");
    JsonNode rules = body.get("rules");
    if (base == null
        || !base.isIntegralNumber()
        || !base.canConvertToLong()
        || rules == null
        || !rules.isArray()) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    List<RoutingRule> request = new ArrayList<>();
    rules.forEach(rule -> request.add(rule(rule)));
    RuleSetView saved;
    try {
      saved = routing.saveRuleSet(caller.tenantId(), caller.user().id(), base.longValue(), request);
    } catch (IllegalArgumentException e) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    return answer(caller.tenantId(), saved);
  }

  private RuleSet answer(TenantId tenant, RuleSetView view) {
    Names names = new Names(identity, serviceMap, tenant);
    return new RuleSet(
        view.revision(),
        names.actor(view.savedBy()),
        ApiTimes.format(view.savedAt()),
        view.rules().stream()
            .map(
                rule ->
                    new Rule(
                        rule.ruleKey(),
                        rule.name(),
                        rule.conditions().stream()
                            .map(
                                c -> new Condition(c.field().key(), c.operator().key(), c.values()))
                            .toList(),
                        rule.severity().key(),
                        rule.ownerMode().key(),
                        rule.ownerTeamKey(),
                        rule.informedTeamKeys(),
                        rule.informAffectedServiceOwners()))
            .toList());
  }

  /** A rule of AR-I-56's request; a malformed one is 400. */
  private static RoutingRule rule(JsonNode rule) {
    if (!rule.isObject()) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    JsonNode conditions = rule.get("conditions");
    JsonNode informed = rule.get("informed_team_keys");
    JsonNode inform = rule.get("inform_affected_service_owners");
    if (conditions == null
        || !conditions.isArray()
        || informed == null
        || !informed.isArray()
        || inform == null
        || !inform.isBoolean()) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    List<RoutingCondition> parsed = new ArrayList<>();
    conditions.forEach(condition -> parsed.add(condition(condition)));
    List<String> teams = new ArrayList<>();
    informed.forEach(key -> teams.add(requiredText(key)));
    return new RoutingRule(
        text(rule.get("rule_key")),
        text(rule.get("name")),
        parsed,
        known(text(rule.get("severity")), Severity::fromKey),
        known(text(rule.get("owner_mode")), OwnerMode::fromKey),
        text(rule.get("owner_team_key")),
        teams,
        inform.booleanValue());
  }

  /** A condition; a part {@code null} or empty is left empty, an unknown key is 400. */
  private static RoutingCondition condition(JsonNode condition) {
    if (!condition.isObject()) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    String field = text(condition.get("field"));
    String operator = text(condition.get("operator"));
    JsonNode values = condition.get("values");
    List<String> parsed = new ArrayList<>();
    if (values != null && !values.isNull()) {
      if (!values.isArray()) {
        throw new VigilError(Code.BAD_REQUEST);
      }
      values.forEach(value -> parsed.add(requiredText(value)));
    }
    return new RoutingCondition(
        field == null || field.isEmpty() ? null : known(field, RoutingField::fromKey),
        operator == null || operator.isEmpty() ? null : known(operator, RoutingOperator::fromKey),
        parsed);
  }

  /** A text or {@code null}; any other JSON value is 400. */
  private static String text(JsonNode node) {
    if (node == null || node.isNull()) {
      return null;
    }
    if (!node.isString()) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    return node.stringValue();
  }

  private static String requiredText(JsonNode node) {
    String text = text(node);
    if (text == null) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    return text;
  }

  /** The value of a key that must be known; a missing or unknown key is 400. */
  private static <T> T known(String key, Function<String, Optional<T>> lookup) {
    if (key == null) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    return lookup.apply(key).orElseThrow(() -> new VigilError(Code.BAD_REQUEST));
  }
}
