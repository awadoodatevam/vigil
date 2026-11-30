package vigil.workflows.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import vigil.shared.TenantId;

/** Workflow definitions (PM-M11). Every read filters by the tenant; every list is unmodifiable. */
public interface WorkflowService {

  /** The step type catalogue (DM-E-44, PM-M11-02), in the order of DM Section 9. */
  List<StepTypeDefinition> stepTypes();

  Optional<WorkflowView> workflow(TenantId tenantId);

  Optional<WorkflowVersionView> version(TenantId tenantId, UUID versionId);

  /** The version the workflow's active version marker names. */
  Optional<WorkflowVersionView> activeVersion(TenantId tenantId);

  /** The display names of the catalogue (DC-TX-05), in its order. */
  List<StepTypeDisplay> stepTypeDisplays();

  /** The open draft, or empty. */
  Optional<WorkflowDraftView> draft(TenantId tenantId);

  /**
   * DM-SM06-T1: the open draft, or a new one (revision 1) from the active version. Needs {@code
   * edit_workflow} ({@code FORBIDDEN}); a tenant without a workflow is {@code NOT_FOUND}.
   */
  OpenedDraft openDraft(TenantId tenantId, UUID userId);

  /**
   * DM-SM06-T2: saves the content as the next revision and answers it. Needs {@code edit_workflow};
   * no open draft or another revision is {@code CONFLICT}; a content the editor cannot send is
   * {@code BAD_REQUEST} with details {@code problems}.
   */
  long saveDraft(TenantId tenantId, UUID userId, long revision, String contentJson);

  /**
   * DM-SM06-T3: validates the draft's revision (the result stored), then publishes it as the next
   * version. Needs {@code publish_workflow}; no open draft or another revision is {@code CONFLICT};
   * violations are {@code INVALID} with details {@code violations}.
   */
  WorkflowVersionView publishDraft(TenantId tenantId, UUID userId, long revision);

  /**
   * PM-M11-06: publishes a new version with the content of version {@code number}. Needs {@code
   * publish_workflow}; an unknown number is {@code NOT_FOUND}, the active version {@code CONFLICT}.
   */
  WorkflowVersionView rollback(TenantId tenantId, UUID userId, long number);

  /** Every version, newest first. */
  List<WorkflowVersionView> versions(TenantId tenantId);

  /**
   * DM-R-68: the incidents in state {@code open}, {@code resolved} or {@code closed} with at least
   * one live run, newest first ({@code created_at}, then number).
   */
  List<TestReplayCandidate> testReplayCandidates(TenantId tenantId);

  /**
   * PM-M11-08: a test replay of the incident through version {@code number} or the open draft at
   * revision {@code number}; answers the result's id, also for a result created {@code failed}.
   * Needs {@code run_test_replay} ({@code FORBIDDEN}); no workflow, an unknown version or an
   * unknown incident is {@code NOT_FOUND}; no open draft or another revision is {@code CONFLICT}.
   */
  UUID startTestReplay(
      TenantId tenantId, UUID userId, UUID incidentId, TestReplaySubject subjectKind, long number);

  /** The test replay result with its path's labels; empty for an unknown id. */
  Optional<TestReplayView> testReplay(TenantId tenantId, UUID testReplayId);
}
