package vigil.aigateway.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A stored AI usage record (DM-E-74); {@code incidentId} may be {@code null}. */
public record UsageRecordView(
    UUID id,
    Instant createdAt,
    AiTask task,
    String providerKey,
    ProviderLocation location,
    String modelName,
    UUID requestGroupId,
    UUID incidentId,
    int fallbackPosition,
    UsageOutcome outcome,
    long inputUnits,
    long outputUnits,
    BigDecimal cost,
    Instant startedAt) {}
