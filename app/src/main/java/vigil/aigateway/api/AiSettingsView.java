package vigil.aigateway.api;

import java.util.List;

/**
 * The AI settings (DC-S09-02, DC-S09-03): the provider configurations by key, each task in the
 * order SL-T-1, SL-T-2, SL-T-3, and the data routing rules in DM-R-42's order.
 */
public record AiSettingsView(
    List<ProviderView> providers, List<TaskSettings> tasks, List<DataRouting> dataRouting) {

  /**
   * A task's allowed provider kinds (DM-E-71, code point order) and its provider keys in order
   * (DM-E-72; empty when the task has no assignment).
   */
  public record TaskSettings(AiTask task, List<String> allowedKinds, List<String> providerKeys) {}

  /** A data routing rule (DM-E-73) with its allowed provider keys in code point order. */
  public record DataRouting(DataCategory dataCategory, List<String> allowedProviderKeys) {}
}
