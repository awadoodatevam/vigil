package vigil.aigateway.api;

import java.util.List;

/**
 * The usage summary over every usage record of the tenant (DC-S09-04, PM-M18-04): one row per
 * configured provider by key, one per task in the order SL-T-1, SL-T-2, SL-T-3, and the total.
 */
public record UsageSummary(List<ProviderRow> byProvider, List<TaskRow> byTask, UsageCounts total) {

  /** A configured provider's row. */
  public record ProviderRow(ProviderView provider, UsageCounts counts) {}

  /** A task's row. */
  public record TaskRow(AiTask task, UsageCounts counts) {}
}
