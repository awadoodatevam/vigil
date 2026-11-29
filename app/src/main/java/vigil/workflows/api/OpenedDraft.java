package vigil.workflows.api;

/** The answer of opening a draft: the open draft, and whether this call started it. */
public record OpenedDraft(WorkflowDraftView draft, boolean created) {}
