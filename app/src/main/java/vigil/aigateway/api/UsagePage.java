package vigil.aigateway.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One page of usage records, newest first (DC-S09-05), with the position of the next page ({@code
 * null} when no further record exists) and, for a request group with records, its facts ({@code
 * null} otherwise).
 */
public record UsagePage(List<UsageRecordView> items, UsagePosition next, Group group) {

  /**
   * A request group's earliest {@code started_at}, its incident ({@code null} for none) and the
   * number of its records with location external and outcome succeeded, unreachable or provider
   * error.
   */
  public record Group(Instant startedAt, UUID incidentId, long externalRequests) {}
}
