package vigil.workflows.api;

import java.util.UUID;
import vigil.shared.TenantId;

/** AR-E-12, PM-EV-13: a workflow version was published, from a draft or by a rollback. */
public record WorkflowVersionPublished(TenantId tenantId, UUID versionId) {}
