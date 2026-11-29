package vigil.api;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vigil.diagnostics.api.DiagnosticDefinitionView;
import vigil.diagnostics.api.DiagnosticsService;
import vigil.identity.api.IdentityService;
import vigil.identity.api.Permission;
import vigil.identity.api.TeamView;
import vigil.intake.api.IntakeService;
import vigil.routing.api.RoutingService;
import vigil.servicemap.api.ServiceMapService;
import vigil.shared.TenantId;
import vigil.shared.VigilError;
import vigil.shared.VigilError.Code;
import vigil.workflows.api.OpenedDraft;
import vigil.workflows.api.ParameterDisplay;
import vigil.workflows.api.StepParameter;
import vigil.workflows.api.StepTypeDefinition;
import vigil.workflows.api.StepTypeDisplay;
import vigil.workflows.api.VersionOrigin;
import vigil.workflows.api.WorkflowDraftView;
import vigil.workflows.api.WorkflowService;
import vigil.workflows.api.WorkflowVersionView;
import vigil.workflows.api.WorkflowView;

/** AR-I-40 to AR-I-46 the workflow editor's operations and AR-I-50 its reference lists. */
@RestController
@Profile("!migrate")
class WorkflowController {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Pattern NUMBER = Pattern.compile("^[1-9][0-9]{0,17}$");

  private final WorkflowService workflows;
  private final IdentityService identity;
  private final ServiceMapService serviceMap;
  private final DiagnosticsService diagnostics;
  private final RoutingService routing;
  private final IntakeService intake;

  WorkflowController(
      WorkflowService workflows,
      IdentityService identity,
      ServiceMapService serviceMap,
      DiagnosticsService diagnostics,
      RoutingService routing,
      IntakeService intake) {
    this.workflows = workflows;
    this.identity = identity;
    this.serviceMap = serviceMap;
    this.diagnostics = diagnostics;
    this.routing = routing;
    this.intake = intake;
  }

  @GetMapping("/api/v1/workflow")
  @RequiresPermission(Permission.VIEW)
  WorkflowAnswers.Workflow workflow(TenantId tenant) {
    WorkflowView workflow =
        workflows.workflow(tenant).orElseThrow(() -> new VigilError(Code.NOT_FOUND));
    WorkflowVersionView active = workflows.activeVersion(tenant).orElseThrow();
    return new WorkflowAnswers.Workflow(
        workflow.name(),
        new WorkflowAnswers.ActiveVersion(active.number(), JSON.readTree(active.contentJson())),
        workflows.draft(tenant).map(draft -> draft(tenant, draft)).orElse(null));
  }

  @GetMapping("/api/v1/workflow/step-types")
  @RequiresPermission(Permission.VIEW)
  WorkflowAnswers.StepTypes stepTypes() {
    List<StepTypeDefinition> definitions = workflows.stepTypes();
    List<StepTypeDisplay> displays = workflows.stepTypeDisplays();
    return new WorkflowAnswers.StepTypes(
        definitions.stream()
            .map(
                definition -> {
                  StepTypeDisplay display =
                      displays.stream()
                          .filter(d -> d.type() == definition.type())
                          .findFirst()
                          .orElseThrow();
                  return new WorkflowAnswers.StepType(
                      definition.type().key(),
                      display.displayName(),
                      definition.parameters().stream()
                          .map(parameter -> parameter(parameter, display))
                          .toList(),
                      definition.outputs().stream()
                          .map(
                              output ->
                                  new WorkflowAnswers.Output(output.key(), output.displayText()))
                          .toList());
                })
            .toList());
  }

  private static WorkflowAnswers.Parameter parameter(
      StepParameter parameter, StepTypeDisplay display) {
    ParameterDisplay names =
        display.parameters().stream()
            .filter(p -> p.name().equals(parameter.name()))
            .findFirst()
            .orElseThrow();
    return new WorkflowAnswers.Parameter(
        parameter.name(),
        names.displayName(),
        parameter.type().key(),
        parameter.required(),
        parameter.requiredWhen() == null
            ? null
            : new WorkflowAnswers.RequiredWhen(
                parameter.requiredWhen().parameter(), parameter.requiredWhen().value()),
        names.allowedValues().stream()
            .map(value -> new WorkflowAnswers.AllowedValue(value.value(), value.displayText()))
            .toList(),
        parameter.min(),
        parameter.max(),
        parameter.minItems());
  }

  @GetMapping("/api/v1/workflow/versions")
  @RequiresPermission(Permission.VIEW)
  WorkflowAnswers.Versions versions(TenantId tenant) {
    WorkflowView workflow =
        workflows.workflow(tenant).orElseThrow(() -> new VigilError(Code.NOT_FOUND));
    List<WorkflowVersionView> versions = workflows.versions(tenant);
    Map<UUID, Long> numbers = new HashMap<>();
    versions.forEach(version -> numbers.put(version.id(), version.number()));
    Names names = new Names(identity, serviceMap, tenant);
    return new WorkflowAnswers.Versions(
        versions.stream()
            .map(
                version ->
                    new WorkflowAnswers.Version(
                        version.number(),
                        version.id().equals(workflow.activeVersionId()),
                        version.origin().key(),
                        version.origin() == VersionOrigin.ROLLBACK
                            ? numbers.get(version.originRef())
                            : null,
                        names.actor(version.publishedBy()),
                        ApiTimes.format(version.publishedAt()),
                        JSON.readTree(version.changeListJson())))
            .toList());
  }

  @PostMapping("/api/v1/workflow/draft")
  @RequiresPermission(Permission.EDIT_WORKFLOW)
  ResponseEntity<WorkflowAnswers.Draft> openDraft(ApiCaller caller) {
    OpenedDraft opened = workflows.openDraft(caller.tenantId(), caller.user().id());
    return ResponseEntity.status(opened.created() ? HttpStatus.CREATED : HttpStatus.OK)
        .body(draft(caller.tenantId(), opened.draft()));
  }

  @PutMapping("/api/v1/workflow/draft")
  @RequiresPermission(Permission.EDIT_WORKFLOW)
  WorkflowAnswers.Revision saveDraft(ApiCaller caller, @RequestBody JsonNode body) {
    long revision = revision(body);
    JsonNode content = body.get("content");
    if (content == null) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    return new WorkflowAnswers.Revision(
        workflows.saveDraft(
            caller.tenantId(), caller.user().id(), revision, JSON.writeValueAsString(content)));
  }

  @PostMapping("/api/v1/workflow/draft/publish")
  @RequiresPermission(Permission.PUBLISH_WORKFLOW)
  WorkflowAnswers.VersionNumber publish(ApiCaller caller, @RequestBody JsonNode body) {
    WorkflowVersionView version =
        workflows.publishDraft(caller.tenantId(), caller.user().id(), revision(body));
    return new WorkflowAnswers.VersionNumber(version.number());
  }

  @PostMapping("/api/v1/workflow/versions/{number}/rollback")
  @RequiresPermission(Permission.PUBLISH_WORKFLOW)
  WorkflowAnswers.VersionNumber rollback(ApiCaller caller, @PathVariable("number") String number) {
    if (number == null || !NUMBER.matcher(number).matches()) {
      throw new VigilError(Code.NOT_FOUND);
    }
    WorkflowVersionView version =
        workflows.rollback(caller.tenantId(), caller.user().id(), Long.parseLong(number));
    return new WorkflowAnswers.VersionNumber(version.number());
  }

  @GetMapping("/api/v1/reference/editor")
  @RequiresPermission(Permission.VIEW)
  WorkflowAnswers.EditorReference editorReference(TenantId tenant) {
    Names names = new Names(identity, serviceMap, tenant);
    return new WorkflowAnswers.EditorReference(
        identity.teams(tenant).stream()
            .filter(TeamView::active)
            .map(team -> new TeamName(team.teamKey().value(), team.name()))
            .sorted(Names.TEAM_ORDER)
            .toList(),
        diagnostics.definitions(tenant).stream()
            .filter(DiagnosticDefinitionView::active)
            .map(d -> new WorkflowAnswers.Diagnostic(d.diagnosticKey(), d.name()))
            .sorted(
                Comparator.comparing(WorkflowAnswers.Diagnostic::name)
                    .thenComparing(WorkflowAnswers.Diagnostic::diagnosticKey))
            .toList(),
        routing
            .escalationPolicy(tenant)
            .map(
                policy ->
                    policy.levels().stream()
                        .sorted(Comparator.comparingLong(level -> level.level()))
                        .map(
                            level ->
                                new WorkflowAnswers.EscalationLevel(
                                    level.level(), names.teams(level.teamKeys())))
                        .toList())
            .orElse(List.of()),
        serviceMap.services(tenant).stream()
            .map(s -> new WorkflowAnswers.Service(s.serviceKey(), s.name()))
            .sorted(
                Comparator.comparing(WorkflowAnswers.Service::name)
                    .thenComparing(WorkflowAnswers.Service::serviceKey))
            .toList(),
        serviceMap.components(tenant).stream()
            .map(c -> new WorkflowAnswers.Component(c.componentKey(), c.name()))
            .sorted(
                Comparator.comparing(WorkflowAnswers.Component::name)
                    .thenComparing(WorkflowAnswers.Component::componentKey))
            .toList(),
        intake.alertTypes(tenant).stream()
            .map(a -> new WorkflowAnswers.AlertType(a.alertType(), a.displayName()))
            .sorted(
                Comparator.comparing(WorkflowAnswers.AlertType::displayName)
                    .thenComparing(WorkflowAnswers.AlertType::alertType))
            .toList());
  }

  private WorkflowAnswers.Draft draft(TenantId tenant, WorkflowDraftView draft) {
    return new WorkflowAnswers.Draft(
        draft.id().toString(),
        draft.revision(),
        workflows.version(tenant, draft.baseVersionId()).orElseThrow().number(),
        JSON.readTree(draft.contentJson()));
  }

  /** The body's {@code revision}: an object with a whole number of at least 1; else 400. */
  private static long revision(JsonNode body) {
    JsonNode revision = body == null || !body.isObject() ? null : body.get("revision");
    if (revision == null
        || !revision.isIntegralNumber()
        || !revision.canConvertToLong()
        || revision.longValue() < 1) {
      throw new VigilError(Code.BAD_REQUEST);
    }
    return revision.longValue();
  }
}
