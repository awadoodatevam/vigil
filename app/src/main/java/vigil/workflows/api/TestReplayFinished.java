package vigil.workflows.api;

import java.util.UUID;
import vigil.shared.TenantId;

/**
 * AR-E-15 (amendment BP-A-36): a test replay result reached {@code completed} or {@code failed},
 * after its path was stored.
 */
public record TestReplayFinished(TenantId tenantId, UUID testReplayId) {}
