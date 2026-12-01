package vigil.aigateway.api;

import java.math.BigDecimal;

/**
 * One row of the usage summary (DC-S09-04): {@code requests} counts the outcomes succeeded,
 * unreachable and provider error; {@code notSent} the refusals by data routing; {@code cost} has 6
 * decimal places; {@code unitsNotReported} is true when the row has a succeeded record and every
 * succeeded record has 0 input and 0 output units (DM-ASM-06).
 */
public record UsageCounts(
    long requests,
    long succeeded,
    long unreachable,
    long providerErrors,
    long notSent,
    long inputUnits,
    long outputUnits,
    BigDecimal cost,
    boolean unitsNotReported) {

  /** True when the row counts no record. */
  public boolean empty() {
    return requests == 0 && notSent == 0;
  }
}
