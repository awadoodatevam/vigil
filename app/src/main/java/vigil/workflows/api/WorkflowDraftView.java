package vigil.workflows.api;

import java.util.UUID;
import vigil.shared.Actor;

/**
 * A workflow draft (DM-E-46). {@code contentJson} is the stored content (DM-V-05) as JSON text;
 * {@code publishedVersionId} is {@code null} until published.
 */
public record WorkflowDraftView(
    UUID id,
    UUID workflowId,
    UUID baseVersionId,
    String contentJson,
    long revision,
    DraftState state,
    Actor createdBy,
    Actor updatedBy,
    UUID publishedVersionId) {}
