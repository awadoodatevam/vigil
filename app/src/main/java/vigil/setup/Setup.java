package vigil.setup;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import vigil.audit.api.AuditEntry;
import vigil.audit.api.AuditEventType;
import vigil.audit.api.AuditService;
import vigil.audit.api.ConfigurationArea;
import vigil.connectors.api.ConnectorInstanceView;
import vigil.connectors.api.ConnectorService;
import vigil.identity.api.IdentityService;
import vigil.identity.api.Permission;
import vigil.identity.api.TeamView;
import vigil.intake.api.Health;
import vigil.intake.api.IntakeService;
import vigil.intake.api.SourceView;
import vigil.servicemap.api.ComponentKind;
import vigil.servicemap.api.ComponentView;
import vigil.servicemap.api.ServiceMapService;
import vigil.servicemap.api.ServiceView;
import vigil.setup.api.GapType;
import vigil.setup.api.ReadinessGap;
import vigil.setup.api.SetupService;
import vigil.shared.Actor;
import vigil.shared.TenantId;
import vigil.shared.Timestamps;
import vigil.shared.VigilError;

/** The readiness gaps (DM-E-81) and the address change of a monitoring source (DC-S07-02). */
@Service
class Setup implements SetupService {

  private static final Logger LOG = LoggerFactory.getLogger(Setup.class);
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final int ADDRESS_MAX = 500;
  private static final Comparator<ReadinessGap> ORDER =
      Comparator.comparing(ReadinessGap::gapType)
          .thenComparing(ReadinessGap::name)
          .thenComparing(ReadinessGap::key);

  private final ServiceMapService serviceMap;
  private final IdentityService identity;
  private final IntakeService intake;
  private final ConnectorService connectors;
  private final AuditService audit;
  private final Clock clock;

  Setup(
      ServiceMapService serviceMap,
      IdentityService identity,
      IntakeService intake,
      ConnectorService connectors,
      AuditService audit,
      Clock clock) {
    this.serviceMap = serviceMap;
    this.identity = identity;
    this.intake = intake;
    this.connectors = connectors;
    this.audit = audit;
    this.clock = clock;
  }

  @Override
  public List<ReadinessGap> readinessGaps(TenantId tenantId) {
    required(tenantId, "tenantId");
    Set<String> activeTeams =
        identity.teams(tenantId).stream()
            .filter(TeamView::active)
            .map(team -> team.teamKey().value())
            .collect(Collectors.toSet());
    List<ReadinessGap> gaps = new ArrayList<>();
    for (ComponentView component : serviceMap.components(tenantId)) {
      if (component.kind() == ComponentKind.SERVER
          && (component.ownerTeamKey() == null
              || !activeTeams.contains(component.ownerTeamKey()))) {
        gaps.add(
            new ReadinessGap(
                GapType.SERVER_WITHOUT_OWNER, component.componentKey(), component.name()));
      }
    }
    for (ServiceView service : serviceMap.services(tenantId)) {
      if (service.criticality() == null) {
        gaps.add(
            new ReadinessGap(
                GapType.SERVICE_WITHOUT_CRITICALITY, service.serviceKey(), service.name()));
      }
    }
    for (SourceView source : intake.sources(tenantId)) {
      if (source.active() && source.health() != Health.HEALTHY) {
        gaps.add(new ReadinessGap(GapType.SOURCE_NOT_HEALTHY, source.sourceKey(), source.name()));
      }
    }
    gaps.sort(ORDER);
    return List.copyOf(gaps);
  }

  @Override
  @Transactional(propagation = Propagation.REQUIRED)
  public String changeSourceAddress(
      TenantId tenantId, UUID userId, String sourceKey, String address) {
    required(tenantId, "tenantId");
    required(userId, "userId");
    required(sourceKey, "sourceKey");
    required(address, "address");
    if (!identity.hasPermission(tenantId, userId, Permission.MANAGE_SETUP)) {
      throw new VigilError(VigilError.Code.FORBIDDEN);
    }
    SourceView source =
        intake.sources(tenantId).stream()
            .filter(s -> s.active() && s.sourceKey().equals(sourceKey))
            .findFirst()
            .orElseThrow(() -> new VigilError(VigilError.Code.NOT_FOUND));
    if (!validAddress(address)) {
      throw new VigilError(VigilError.Code.INVALID, ADDRESS_MESSAGE);
    }
    ConnectorInstanceView instance =
        connectors
            .instance(tenantId, source.connectorInstanceId())
            .orElseThrow(() -> new VigilError(VigilError.Code.NOT_FOUND));
    if (address.equals(instance.address())) {
      return address;
    }
    Actor user = Actor.user(userId);
    ConnectorInstanceView changed =
        connectors.changeAddress(tenantId, instance.id(), address, user);
    ObjectNode details = JSON.createObjectNode();
    details.put("area", ConfigurationArea.SOURCES.key());
    details.putObject("before").put("address", instance.address());
    details.putObject("after").put("address", changed.address());
    audit.append(
        new AuditEntry(
            tenantId,
            Timestamps.now(clock),
            user,
            AuditEventType.CONFIGURATION_CHANGED,
            "ConnectorInstance",
            instance.id(),
            null,
            "Monitoring source '" + source.name() + "': address changed.",
            JSON.writeValueAsString(details)));
    LOG.info("address of monitoring source {} of tenant {} changed", sourceKey, tenantId.value());
    return changed.address();
  }

  /** 1 to 500 characters, a URI with scheme http or https (any case) and a host. */
  static boolean validAddress(String address) {
    int length = address.codePointCount(0, address.length());
    if (length < 1 || length > ADDRESS_MAX) {
      return false;
    }
    URI uri;
    try {
      uri = new URI(address);
    } catch (URISyntaxException e) {
      return false;
    }
    String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
    return (scheme.equals("http") || scheme.equals("https")) && uri.getHost() != null;
  }

  private static void required(Object value, String name) {
    if (value == null) {
      throw new IllegalArgumentException(name + ": required");
    }
  }
}
