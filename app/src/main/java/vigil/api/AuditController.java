package vigil.api;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;
import tools.jackson.databind.json.JsonMapper;
import vigil.audit.api.AuditActorFilter;
import vigil.audit.api.AuditEventType;
import vigil.audit.api.AuditEventView;
import vigil.audit.api.AuditPage;
import vigil.audit.api.AuditPosition;
import vigil.audit.api.AuditQuery;
import vigil.audit.api.AuditService;
import vigil.identity.api.IdentityService;
import vigil.identity.api.Permission;
import vigil.identity.api.UserView;
import vigil.incidents.api.IncidentService;
import vigil.incidents.api.IncidentState;
import vigil.incidents.api.IncidentView;
import vigil.servicemap.api.ServiceMapService;
import vigil.shared.TenantId;
import vigil.shared.VigilError;
import vigil.shared.VigilError.Code;

/** AR-I-81 and AR-I-82: the audit trail screen's operations (P-39 spec Section 6.4). */
@RestController
@Profile("!migrate")
class AuditController {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String AUTOMATIC = "automatic";

  private final AuditService audit;
  private final IncidentService incidents;
  private final IdentityService identity;
  private final ServiceMapService serviceMap;

  AuditController(
      AuditService audit,
      IncidentService incidents,
      IdentityService identity,
      ServiceMapService serviceMap) {
    this.audit = audit;
    this.incidents = incidents;
    this.identity = identity;
    this.serviceMap = serviceMap;
  }

  /** AR-I-81's answer. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Events(long total, List<Event> items, String nextCursor) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Event(
      String id,
      String occurredAt,
      ActorName actor,
      String eventType,
      Subject subject,
      String summary,
      JsonNode details) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Subject(String kind, Long incidentNumber, String area) {}

  /** AR-I-82's answer. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Filters(List<FilterUser> users, List<FilterIncident> incidents, List<String> eventTypes) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record FilterUser(String userId, String displayName) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record FilterIncident(String incidentId, long number) {}

  // AR-I-81

  @GetMapping("/api/v1/audit-events")
  @RequiresPermission(Permission.VIEW)
  Events events(
      TenantId tenant,
      @RequestParam(name = "incident_id", required = false) String incidentId,
      @RequestParam(name = "event_type", required = false) String eventType,
      @RequestParam(name = "actor", required = false) String actor,
      @RequestParam(name = "from", required = false) String from,
      @RequestParam(name = "to", required = false) String to,
      @RequestParam(name = "limit", required = false) String limit,
      @RequestParam(name = "after", required = false) String after) {
    int size = IncidentCursor.limit(limit);
    PageCursor.Parts parts = PageCursor.withSequence(after);
    Set<AuditEventType> types = null;
    if (eventType != null) {
      types =
          EnumSet.of(
              Arrays.stream(AuditEventType.values())
                  .filter(type -> type.key().equals(eventType))
                  .findFirst()
                  .orElseThrow(() -> new VigilError(Code.BAD_REQUEST)));
    }
    AuditActorFilter actorFilter = actor == null ? null : actorFilter(tenant, actor);
    Instant fromTime = instant(from);
    Instant toTime = instant(to);
    Map<UUID, IncidentView> all = new HashMap<>();
    incidents
        .incidents(tenant, EnumSet.allOf(IncidentState.class))
        .forEach(incident -> all.put(incident.id(), incident));
    Set<UUID> incidentIds = null;
    if (incidentId != null) {
      if (!IncidentGuard.UUID_TEXT.matcher(incidentId).matches()) {
        throw new VigilError(Code.BAD_REQUEST);
      }
      UUID target = UUID.fromString(incidentId);
      if (!all.containsKey(target)) {
        throw new VigilError(Code.NOT_FOUND);
      }
      incidentIds = withMerged(target, all);
    }
    AuditPage page =
        audit.query(
            tenant,
            new AuditQuery(
                fromTime,
                toTime,
                actorFilter,
                types,
                incidentIds,
                null,
                null,
                size,
                parts == null
                    ? null
                    : new AuditPosition(parts.at(), Long.parseLong(parts.tieBreaker()))));
    Names names = new Names(identity, serviceMap, tenant);
    List<Event> items =
        page.items().stream()
            .map(
                event ->
                    new Event(
                        event.id().toString(),
                        ApiTimes.format(event.occurredAt()),
                        names.actor(event.actor()),
                        event.eventType().key(),
                        subject(event, all),
                        event.summary(),
                        event.detailsJson() == null ? null : JSON.readTree(event.detailsJson())))
            .toList();
    String next =
        page.next() == null
            ? null
            : PageCursor.encode(page.next().occurredAt(), Long.toString(page.next().sequence()));
    return new Events(page.total(), items, next);
  }

  private AuditActorFilter actorFilter(TenantId tenant, String actor) {
    if (actor.equals(AUTOMATIC)) {
      return new AuditActorFilter(AuditActorFilter.Kind.AUTOMATIC, null);
    }
    if (!IncidentGuard.UUID_TEXT.matcher(actor).matches()) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    UUID userId = UUID.fromString(actor);
    if (identity.user(tenant, userId).isEmpty()) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    return new AuditActorFilter(AuditActorFilter.Kind.USER, userId);
  }

  private static Instant instant(String text) {
    if (text == null) {
      return null;
    }
    try {
      return Instant.parse(text);
    } catch (DateTimeParseException e) {
      throw new VigilError(Code.BAD_REQUEST);
    }
  }

  /** The incident and every incident merged into it, directly or through earlier merges. */
  private static Set<UUID> withMerged(UUID target, Map<UUID, IncidentView> all) {
    Set<UUID> ids = new HashSet<>();
    for (IncidentView incident : all.values()) {
      if (chainReaches(incident, target, all)) {
        ids.add(incident.id());
      }
    }
    return ids;
  }

  private static boolean chainReaches(
      IncidentView incident, UUID target, Map<UUID, IncidentView> all) {
    IncidentView current = incident;
    Set<UUID> seen = new HashSet<>();
    while (current != null && seen.add(current.id())) {
      if (current.id().equals(target)) {
        return true;
      }
      current =
          current.mergedIntoIncidentId() == null ? null : all.get(current.mergedIntoIncidentId());
    }
    return false;
  }

  /** The incident an incident was finally merged into (itself when it is not merged). */
  private static IncidentView finalIncident(IncidentView incident, Map<UUID, IncidentView> all) {
    IncidentView current = incident;
    Set<UUID> seen = new HashSet<>();
    while (current.mergedIntoIncidentId() != null
        && seen.add(current.id())
        && all.containsKey(current.mergedIntoIncidentId())) {
      current = all.get(current.mergedIntoIncidentId());
    }
    return current;
  }

  private static Subject subject(AuditEventView event, Map<UUID, IncidentView> all) {
    if (event.incidentId() != null && all.containsKey(event.incidentId())) {
      IncidentView incident = all.get(event.incidentId());
      if (incident.state() == IncidentState.MERGED) {
        return new Subject("merged", finalIncident(incident, all).number(), null);
      }
      if (incident.number() == null) {
        return new Subject("forming", null, null);
      }
      return new Subject("incident", incident.number(), null);
    }
    if (event.eventType() == AuditEventType.CONFIGURATION_CHANGED && event.detailsJson() != null) {
      JsonNode area = JSON.readTree(event.detailsJson()).get("area");
      if (area != null && area.isString()) {
        return new Subject("area", null, area.stringValue());
      }
    }
    return new Subject("none", null, null);
  }

  // AR-I-82

  @GetMapping("/api/v1/reference/audit-filters")
  @RequiresPermission(Permission.VIEW)
  Filters filters(TenantId tenant) {
    List<FilterUser> users =
        identity.users(tenant).stream()
            .sorted(
                Comparator.comparing(UserView::displayName)
                    .thenComparing(user -> user.id().toString()))
            .map(user -> new FilterUser(user.id().toString(), user.displayName()))
            .toList();
    List<FilterIncident> numbered =
        incidents.incidents(tenant, EnumSet.allOf(IncidentState.class)).stream()
            .filter(incident -> incident.number() != null)
            .sorted(Comparator.comparing(IncidentView::number).reversed())
            .map(incident -> new FilterIncident(incident.id().toString(), incident.number()))
            .toList();
    List<String> types = Arrays.stream(AuditEventType.values()).map(AuditEventType::key).toList();
    return new Filters(users, numbered, types);
  }
}
