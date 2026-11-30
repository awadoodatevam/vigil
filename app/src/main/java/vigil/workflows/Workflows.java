package vigil.workflows;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import vigil.shared.TenantId;
import vigil.workflows.api.OpenedDraft;
import vigil.workflows.api.StepTypeDefinition;
import vigil.workflows.api.StepTypeDisplay;
import vigil.workflows.api.TestReplayCandidate;
import vigil.workflows.api.TestReplaySubject;
import vigil.workflows.api.TestReplayView;
import vigil.workflows.api.WorkflowDraftView;
import vigil.workflows.api.WorkflowService;
import vigil.workflows.api.WorkflowVersionView;
import vigil.workflows.api.WorkflowView;

/** The reads of vigil-workflows (PM-M11; P-41 spec Section 6.4). */
@Service
class Workflows implements WorkflowService {

  private final WorkflowRecords records;
  private final WorkflowEditing editing;
  private final TestReplays testReplays;

  @Autowired
  Workflows(WorkflowRecords records, WorkflowEditing editing, TestReplays testReplays) {
    this.records = records;
    this.editing = editing;
    this.testReplays = testReplays;
  }

  /** The reads without the editing operations. */
  Workflows(WorkflowRecords records) {
    this(records, null, null);
  }

  @Override
  public List<StepTypeDefinition> stepTypes() {
    return StepCatalogue.all();
  }

  @Override
  public Optional<WorkflowView> workflow(TenantId tenantId) {
    require(tenantId);
    return records.workflow(tenantId);
  }

  @Override
  public Optional<WorkflowVersionView> version(TenantId tenantId, UUID versionId) {
    require(tenantId, versionId);
    return records.version(tenantId, versionId);
  }

  @Override
  public Optional<WorkflowVersionView> activeVersion(TenantId tenantId) {
    require(tenantId);
    return records.activeVersion(tenantId);
  }

  @Override
  public List<StepTypeDisplay> stepTypeDisplays() {
    return StepCatalogue.display();
  }

  @Override
  public Optional<WorkflowDraftView> draft(TenantId tenantId) {
    require(tenantId);
    return records.openDraft(tenantId);
  }

  @Override
  public OpenedDraft openDraft(TenantId tenantId, UUID userId) {
    return editing.openDraft(tenantId, userId);
  }

  @Override
  public long saveDraft(TenantId tenantId, UUID userId, long revision, String contentJson) {
    require(contentJson);
    return editing.saveDraft(tenantId, userId, revision, contentJson);
  }

  @Override
  public WorkflowVersionView publishDraft(TenantId tenantId, UUID userId, long revision) {
    return editing.publishDraft(tenantId, userId, revision);
  }

  @Override
  public WorkflowVersionView rollback(TenantId tenantId, UUID userId, long number) {
    return editing.rollback(tenantId, userId, number);
  }

  @Override
  public List<WorkflowVersionView> versions(TenantId tenantId) {
    require(tenantId);
    return records.versions(tenantId);
  }

  @Override
  public List<TestReplayCandidate> testReplayCandidates(TenantId tenantId) {
    require(tenantId);
    return testReplays.candidates(tenantId);
  }

  @Override
  public UUID startTestReplay(
      TenantId tenantId, UUID userId, UUID incidentId, TestReplaySubject subjectKind, long number) {
    return testReplays.start(tenantId, userId, incidentId, subjectKind, number);
  }

  @Override
  public Optional<TestReplayView> testReplay(TenantId tenantId, UUID testReplayId) {
    return testReplays.result(tenantId, testReplayId);
  }

  static void require(Object... arguments) {
    for (Object argument : arguments) {
      if (argument == null) {
        throw new IllegalArgumentException("a required argument is missing");
      }
    }
  }
}
