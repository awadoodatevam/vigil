package vigil.aigateway.api;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import vigil.shared.TenantId;

/** The requests of other modules to vigil-ai-gateway (PM-M18). */
public interface AiGatewayService {

  /**
   * SL-T-1 and SL-T-2: the providers of the task assignment in order, with data routing and
   * fallback (PM-M18-01 to PM-M18-04).
   *
   * <p>external call: not inside a transaction
   */
  CompletionResult complete(CompletionRequest request);

  /**
   * SL-T-3 with the named provider only (DM-E72-R2).
   *
   * <p>external call: not inside a transaction
   */
  EmbeddingResult embed(EmbeddingRequest request);

  /** The provider configuration with this key (DM-E-70). */
  Optional<ProviderView> provider(TenantId tenantId, String providerKey);

  /** DC-S09-02, DC-S09-03: the provider configurations, the tasks and the data routing rules. */
  AiSettingsView settings(TenantId tenantId);

  /**
   * DM-E-72, DC-S09-02: saves the task's provider keys in order, with one {@code
   * configuration_changed} event when they changed and, for a changed SL-T-3 provider, {@code
   * TaskProviderChanged} (DM-E72-R1); a key that is not a configured provider is an {@code
   * IllegalArgumentException}, the refusals of DC-TX-11 are {@code INVALID} with {@code
   * details.problems}. Returns the saved keys. The permission check is the caller's.
   */
  List<String> saveTaskAssignment(
      TenantId tenantId, UUID userId, AiTask task, List<String> providerKeys);

  /**
   * DM-E-73, DC-S09-03: saves the data routing rules (every category exactly once; every key a
   * configured provider, else {@code IllegalArgumentException}), with one {@code
   * configuration_changed} event for the changed categories. Returns every rule in DM-R-42's order
   * with its keys in code point order. The permission check is the caller's.
   */
  Map<DataCategory, List<String>> saveDataRouting(
      TenantId tenantId, UUID userId, Map<DataCategory, Set<String>> rules);

  /** DC-S09-04, PM-M18-04: the usage sums by provider, by task and in total. */
  UsageSummary usageSummary(TenantId tenantId);

  /**
   * DC-S09-05: the usage records newest first, all or only {@code requestGroupId}'s ({@code null}
   * for all), after {@code after} ({@code null} for the first page), at most {@code limit} (1 to
   * 50).
   */
  UsagePage usageRecords(TenantId tenantId, UUID requestGroupId, UsagePosition after, int limit);
}
