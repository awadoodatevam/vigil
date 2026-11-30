package vigil.api;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;
import vigil.connectors.api.ConnectorInstanceView;
import vigil.connectors.api.ConnectorService;
import vigil.identity.api.IdentityService;
import vigil.identity.api.Permission;
import vigil.intake.api.IntakeService;
import vigil.intake.api.SourceTestResult;
import vigil.intake.api.SourceView;
import vigil.servicemap.api.GenerationView;
import vigil.servicemap.api.ServiceMapService;
import vigil.setup.api.SetupService;
import vigil.shared.Actor;
import vigil.shared.TenantId;
import vigil.shared.VigilError;
import vigil.shared.VigilError.Code;

/** AR-I-70 to AR-I-75: the setup screen's operations (P-38 spec Section 6.3). */
@RestController
@Profile("!migrate")
class SetupController {

  private final IntakeService intake;
  private final ConnectorService connectors;
  private final ServiceMapService serviceMap;
  private final IdentityService identity;
  private final SetupService setup;

  SetupController(
      IntakeService intake,
      ConnectorService connectors,
      ServiceMapService serviceMap,
      IdentityService identity,
      SetupService setup) {
    this.intake = intake;
    this.connectors = connectors;
    this.serviceMap = serviceMap;
    this.identity = identity;
    this.setup = setup;
  }

  /** AR-I-70. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Sources(List<Source> items) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Source(
      String sourceKey,
      String name,
      String sourceKind,
      String address,
      String health,
      String lastContactAt,
      String lastTestAt,
      String lastTestOutcome,
      String lastTestReason,
      long staleAfterS,
      long disconnectedAfterS,
      long healthCheckIntervalS) {}

  /** AR-I-71. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record TestResult(String outcome, String reason, String health) {}

  /** AR-I-72. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Address(String address) {}

  /** AR-I-73 and AR-I-74. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record ServiceMap(
      long generation, String fileName, ActorName importedBy, String importedAt, Counts counts) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Counts(int services, int components, int identityKeys, int dependencies) {}

  /** AR-I-75. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Gaps(List<Gap> items) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Gap(String gapType, String key, String name) {}

  @GetMapping("/api/v1/setup/sources")
  @RequiresPermission(Permission.VIEW)
  Sources sources(TenantId tenant) {
    return new Sources(
        intake.sources(tenant).stream()
            .filter(SourceView::active)
            .sorted(Comparator.comparing(SourceView::name).thenComparing(SourceView::sourceKey))
            .map(source -> source(tenant, source))
            .toList());
  }

  private Source source(TenantId tenant, SourceView source) {
    return new Source(
        source.sourceKey(),
        source.name(),
        source.sourceKind().key(),
        connectors
            .instance(tenant, source.connectorInstanceId())
            .map(ConnectorInstanceView::address)
            .orElse(null),
        source.health().key(),
        time(source.lastContactAt()),
        time(source.lastTestAt()),
        source.lastTestOutcome() == null ? null : source.lastTestOutcome().key(),
        source.lastTestReason(),
        seconds(source.staleAfter()),
        seconds(source.disconnectedAfter()),
        seconds(source.healthCheckInterval()));
  }

  @PostMapping("/api/v1/setup/sources/{sourceKey}/connection-tests")
  @RequiresPermission(Permission.MANAGE_SETUP)
  TestResult test(TenantId tenant, @PathVariable("sourceKey") String sourceKey) {
    SourceTestResult result = intake.testSource(tenant, sourceKey);
    return new TestResult(result.outcome().key(), result.reason(), result.health().key());
  }

  @PutMapping("/api/v1/setup/sources/{sourceKey}/address")
  @RequiresPermission(Permission.MANAGE_SETUP)
  Address changeAddress(
      ApiCaller caller, @PathVariable("sourceKey") String sourceKey, @RequestBody JsonNode body) {
    JsonNode address = body == null || !body.isObject() ? null : body.get("address");
    if (address == null || !address.isString()) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    return new Address(
        setup.changeSourceAddress(
            caller.tenantId(), caller.user().id(), sourceKey, address.stringValue()));
  }

  @GetMapping("/api/v1/setup/service-map")
  @RequiresPermission(Permission.VIEW)
  ServiceMap serviceMap(TenantId tenant) {
    return serviceMap(
        tenant,
        serviceMap.currentGeneration(tenant).orElseThrow(() -> new VigilError(Code.NOT_FOUND)));
  }

  @PostMapping("/api/v1/setup/service-map")
  @RequiresPermission(Permission.MANAGE_SETUP)
  ResponseEntity<ServiceMap> importServiceMap(
      ApiCaller caller, @RequestParam(name = "file", required = false) MultipartFile file) {
    String fileName = file == null ? null : fileName(file.getOriginalFilename());
    if (fileName == null || fileName.isEmpty()) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    byte[] content;
    try {
      content = file.getBytes();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    long generation =
        serviceMap
            .importFile(caller.tenantId(), fileName, content, Actor.user(caller.user().id()))
            .generation();
    GenerationView view = serviceMap.currentGeneration(caller.tenantId()).orElseThrow();
    if (view.generation() != generation) {
      throw new IllegalStateException("the imported generation is not the current one");
    }
    return ResponseEntity.status(HttpStatus.CREATED).body(serviceMap(caller.tenantId(), view));
  }

  @GetMapping("/api/v1/setup/readiness-gaps")
  @RequiresPermission(Permission.VIEW)
  Gaps readinessGaps(TenantId tenant) {
    return new Gaps(
        setup.readinessGaps(tenant).stream()
            .map(gap -> new Gap(gap.gapType().key(), gap.key(), gap.name()))
            .toList());
  }

  private ServiceMap serviceMap(TenantId tenant, GenerationView view) {
    return new ServiceMap(
        view.generation(),
        view.fileName(),
        new Names(identity, serviceMap, tenant).actor(view.importedBy()),
        ApiTimes.format(view.importedAt()),
        new Counts(
            view.counts().services(),
            view.counts().components(),
            view.counts().identityKeys(),
            view.counts().dependencies()));
  }

  /** The part's file name without any path; {@code null} when there is none. */
  static String fileName(String original) {
    if (original == null) {
      return null;
    }
    return original.substring(Math.max(original.lastIndexOf('/'), original.lastIndexOf('\\')) + 1);
  }

  private static String time(Instant instant) {
    return instant == null ? null : ApiTimes.format(instant);
  }

  private static long seconds(Duration duration) {
    return duration.toSeconds();
  }
}
