package vigil.workflows;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import vigil.audit.api.AuditEntry;
import vigil.audit.api.AuditEventType;
import vigil.audit.api.AuditService;
import vigil.audit.api.ConfigurationArea;
import vigil.diagnostics.api.DiagnosticsService;
import vigil.identity.api.IdentityService;
import vigil.identity.api.Permission;
import vigil.intake.api.AlertTypeView;
import vigil.intake.api.IntakeService;
import vigil.servicemap.api.ComponentView;
import vigil.servicemap.api.ServiceMapService;
import vigil.servicemap.api.ServiceView;
import vigil.shared.Actor;
import vigil.shared.Ids;
import vigil.shared.TenantId;
import vigil.shared.Timestamps;
import vigil.shared.VigilError;
import vigil.workflows.api.DraftState;
import vigil.workflows.api.OpenedDraft;
import vigil.workflows.api.VersionOrigin;
import vigil.workflows.api.WorkflowDraftView;
import vigil.workflows.api.WorkflowVersionPublished;
import vigil.workflows.api.WorkflowVersionView;
import vigil.workflows.api.WorkflowView;

/**
 * The editing life of the tenant's workflow (DM-SM-06, DM-E-46 to DM-E-48; P-35 spec Sections 6.3
 * to 6.5): drafts and their revisions, the validation, publish and rollback. Every write checks the
 * permission, takes the actor from the caller and makes no external call.
 */
@Component
class WorkflowEditing {

  private static final Logger LOG = LoggerFactory.getLogger(WorkflowEditing.class);

  private final WorkflowRecords records;
  private final IdentityService identity;
  private final DiagnosticsService diagnostics;
  private final ServiceMapService serviceMap;
  private final IntakeService intake;
  private final AuditService audit;
  private final ApplicationEventPublisher events;
  private final TransactionTemplate tx;
  private final Clock clock;

  WorkflowEditing(
      WorkflowRecords records,
      IdentityService identity,
      DiagnosticsService diagnostics,
      ServiceMapService serviceMap,
      IntakeService intake,
      AuditService audit,
      ApplicationEventPublisher events,
      PlatformTransactionManager transactionManager,
      Clock clock) {
    this.records = records;
    this.identity = identity;
    this.diagnostics = diagnostics;
    this.serviceMap = serviceMap;
    this.intake = intake;
    this.audit = audit;
    this.events = events;
    this.tx = new TransactionTemplate(transactionManager);
    this.clock = clock;
  }

  /** DM-SM06-T1, or the open draft. */
  OpenedDraft openDraft(TenantId tenantId, UUID userId) {
    permit(tenantId, userId, Permission.EDIT_WORKFLOW);
    return tx.execute(
        status -> {
          WorkflowView workflow = lock(tenantId);
          var open = records.openDraft(tenantId);
          if (open.isPresent()) {
            return new OpenedDraft(open.get(), false);
          }
          WorkflowVersionView active =
              records.version(tenantId, workflow.activeVersionId()).orElseThrow();
          Actor user = Actor.user(userId);
          WorkflowDraftView draft =
              new WorkflowDraftView(
                  Ids.newId(),
                  workflow.id(),
                  active.id(),
                  active.contentJson(),
                  1,
                  DraftState.OPEN,
                  user,
                  user,
                  null);
          records.insertDraft(tenantId, draft, Timestamps.now(clock));
          return new OpenedDraft(records.draft(tenantId, draft.id()).orElseThrow(), true);
        });
  }

  /** DM-SM06-T2: the new revision. */
  long saveDraft(TenantId tenantId, UUID userId, long revision, String contentJson) {
    permit(tenantId, userId, Permission.EDIT_WORKFLOW);
    Long saved =
        tx.execute(
            status -> {
              lock(tenantId);
              WorkflowDraftView draft = openDraftAt(tenantId, revision);
              DraftContent.Result result = DraftContent.check(contentJson);
              if (!result.problems().isEmpty()) {
                throw new VigilError(
                    VigilError.Code.BAD_REQUEST, null, Map.of("problems", result.problems()));
              }
              long next = draft.revision() + 1;
              records.saveDraft(
                  tenantId,
                  draft.id(),
                  result.contentJson(),
                  next,
                  Actor.user(userId),
                  Timestamps.now(clock));
              return next;
            });
    return saved;
  }

  /** DM-SM06-T3 with the validation of DM-R-68 (P-35 spec Section 6.5 items 2 and 3). */
  WorkflowVersionView publishDraft(TenantId tenantId, UUID userId, long revision) {
    permit(tenantId, userId, Permission.PUBLISH_WORKFLOW);
    List<Validation.Violation> violations =
        tx.execute(
            status -> {
              WorkflowDraftView draft = openDraftAt(tenantId, revision);
              List<Validation.Violation> found =
                  Validation.of(draft.contentJson(), references(tenantId));
              records.insertValidationResult(
                  tenantId,
                  Ids.newId(),
                  draft.id(),
                  draft.revision(),
                  found.isEmpty(),
                  violationsJson(found),
                  Timestamps.now(clock));
              return found;
            });
    return tx.execute(
        status -> {
          WorkflowView workflow = lock(tenantId);
          WorkflowDraftView draft = openDraftAt(tenantId, revision);
          if (!violations.isEmpty()) {
            int n = violations.size();
            throw new VigilError(
                VigilError.Code.INVALID,
                "The draft has "
                    + n
                    + (n == 1 ? " problem" : " problems")
                    + ". Fix them to publish.",
                Map.of("violations", violationMaps(violations)));
          }
          WorkflowVersionView version =
              publish(
                  tenantId, workflow, userId, draft.contentJson(), VersionOrigin.DRAFT, draft.id());
          records.markPublished(tenantId, draft.id(), version.id(), version.publishedAt());
          return version;
        });
  }

  /** PM-M11-06: a new version with the content of version {@code number}. */
  WorkflowVersionView rollback(TenantId tenantId, UUID userId, long number) {
    permit(tenantId, userId, Permission.PUBLISH_WORKFLOW);
    return tx.execute(
        status -> {
          WorkflowView workflow = lock(tenantId);
          WorkflowVersionView chosen =
              records
                  .versionByNumber(tenantId, number)
                  .orElseThrow(() -> new VigilError(VigilError.Code.NOT_FOUND));
          if (chosen.id().equals(workflow.activeVersionId())) {
            throw new VigilError(VigilError.Code.CONFLICT);
          }
          return publish(
              tenantId,
              workflow,
              userId,
              chosen.contentJson(),
              VersionOrigin.ROLLBACK,
              chosen.id());
        });
  }

  /**
   * Inserts the next version with its change list against the active version, makes it active,
   * appends the audit event and publishes {@link WorkflowVersionPublished}.
   */
  private WorkflowVersionView publish(
      TenantId tenantId,
      WorkflowView workflow,
      UUID userId,
      String contentJson,
      VersionOrigin origin,
      UUID originRef) {
    WorkflowVersionView active =
        records.version(tenantId, workflow.activeVersionId()).orElseThrow();
    long number = active.number() + 1;
    Instant now = Timestamps.now(clock);
    UUID id = Ids.newId();
    Actor user = Actor.user(userId);
    String changeList =
        ChangeList.json(ChangeList.of(active.contentJson(), contentJson, references(tenantId)));
    records.insertVersion(
        tenantId, id, workflow.id(), number, contentJson, origin, originRef, user, changeList, now);
    records.setActiveVersion(tenantId, workflow.id(), id, now);
    String summary =
        origin == VersionOrigin.DRAFT
            ? "Workflow version " + number + " published from a draft."
            : "Workflow version "
                + number
                + " published (rollback to version "
                + records.version(tenantId, originRef).orElseThrow().number()
                + ").";
    ObjectNode details = WorkflowPartCheck.JSON.createObjectNode();
    details.put("area", ConfigurationArea.WORKFLOWS.key());
    details.set("before", state(workflow.name(), active.id(), active.number()));
    details.set("after", state(workflow.name(), id, number));
    audit.append(
        new AuditEntry(
            tenantId,
            now,
            user,
            AuditEventType.CONFIGURATION_CHANGED,
            "WorkflowVersion",
            id,
            null,
            summary,
            WorkflowPartCheck.JSON.writeValueAsString(details)));
    events.publishEvent(new WorkflowVersionPublished(tenantId, id));
    LOG.info(
        "workflow of tenant {} published as version {} ({})",
        tenantId.value(),
        number,
        origin.key());
    return records.version(tenantId, id).orElseThrow();
  }

  private static ObjectNode state(String name, UUID versionId, long number) {
    ObjectNode node = WorkflowPartCheck.JSON.createObjectNode();
    node.put("name", name);
    node.put("active_version_id", versionId.toString());
    node.put("active_version_number", number);
    return node;
  }

  /** The references of the validation and the change list (P-35 spec Section 6.4). */
  References references(TenantId tenantId) {
    return new References(
        identity.teams(tenantId).stream()
            .collect(
                Collectors.toMap(
                    team -> team.teamKey().value(),
                    team -> new References.Named(team.name(), team.active()))),
        diagnostics.definitions(tenantId).stream()
            .collect(
                Collectors.toMap(
                    definition -> definition.diagnosticKey(),
                    definition -> new References.Named(definition.name(), definition.active()))),
        serviceMap.components(tenantId).stream()
            .map(ComponentView::componentKey)
            .collect(Collectors.toSet()),
        serviceMap.services(tenantId).stream()
            .map(ServiceView::serviceKey)
            .collect(Collectors.toSet()),
        intake.alertTypes(tenantId).stream()
            .map(AlertTypeView::alertType)
            .collect(Collectors.toSet()));
  }

  private WorkflowView lock(TenantId tenantId) {
    return records
        .lockWorkflow(tenantId)
        .orElseThrow(() -> new VigilError(VigilError.Code.NOT_FOUND));
  }

  /** The open draft when its revision is {@code revision}; otherwise {@code CONFLICT}. */
  private WorkflowDraftView openDraftAt(TenantId tenantId, long revision) {
    return records
        .openDraft(tenantId)
        .filter(draft -> draft.revision() == revision)
        .orElseThrow(() -> new VigilError(VigilError.Code.CONFLICT));
  }

  private void permit(TenantId tenantId, UUID userId, Permission permission) {
    Workflows.require(tenantId, userId);
    if (!identity.hasPermission(tenantId, userId, permission)) {
      throw new VigilError(VigilError.Code.FORBIDDEN);
    }
  }

  static List<Map<String, Object>> violationMaps(List<Validation.Violation> violations) {
    return violations.stream()
        .map(
            violation -> {
              Map<String, Object> map = new LinkedHashMap<>();
              map.put("rule", violation.rule());
              map.put("step_id", violation.stepId());
              map.put("output", violation.output());
              map.put("message", violation.message());
              return map;
            })
        .toList();
  }

  static String violationsJson(List<Validation.Violation> violations) {
    ArrayNode array = WorkflowPartCheck.JSON.createArrayNode();
    for (Validation.Violation violation : violations) {
      ObjectNode node = array.addObject();
      node.put("rule", violation.rule());
      node.put("step_id", violation.stepId());
      node.put("output", violation.output());
      node.put("message", violation.message());
    }
    return WorkflowPartCheck.JSON.writeValueAsString(array);
  }
}
