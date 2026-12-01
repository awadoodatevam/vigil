package vigil.aigateway.api;

import java.time.Instant;
import java.util.UUID;

/** The position after which the next page of usage records starts (newest first). */
public record UsagePosition(Instant createdAt, UUID id) {}
