package vigil.workflows.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import vigil.shared.Actor;

/**
 * A test replay result (DM-E-49) with its source incident's number and its subject's version number
 * or draft revision; empty values are {@code null}.
 */
public record TestReplayView(
    UUID id,
    UUID sourceIncidentId,
    Long incidentNumber,
    TestReplaySubject subjectKind,
    UUID versionId,
    Long versionNumber,
    UUID draftId,
    Long draftRevision,
    UUID validationResultId,
    UUID routingEvaluationId,
    UUID testRunId,
    TestReplayState state,
    List<TestReplayStep> path,
    Actor startedBy,
    Instant startedAt,
    Instant finishedAt,
    String failureReason) {

  public TestReplayView {
    path = List.copyOf(path);
  }
}
