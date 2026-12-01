package vigil.aigateway;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import vigil.aigateway.AiGatewayRecords.ProviderConfiguration;
import vigil.aigateway.api.AiTask;
import vigil.aigateway.api.DataCategory;

/** The texts vigil-ai-gateway stores and refuses with (DC-TX-01, DC-TX-10, DC-TX-11). */
final class AiTexts {

  private AiTexts() {}

  /** The AI task display name (DC-TX-01). */
  static String taskName(AiTask task) {
    return switch (task) {
      case SL_T_1 -> "Incident investigation";
      case SL_T_2 -> "Incident summary";
      case SL_T_3 -> "Similar-incident search";
    };
  }

  /** The provider kind name (DC-TX-01). */
  static String kindName(String providerKind) {
    return switch (providerKind) {
      case "claude" -> "Claude";
      case "openai" -> "OpenAI";
      case "local_model" -> "Local model";
      case "local_embedding" -> "Local embedding model";
      default -> providerKind;
    };
  }

  /** The provider display name "{provider kind name} — {model_name}" (DC-TX-01). */
  static String displayName(ProviderConfiguration configuration) {
    return kindName(configuration.providerKind()) + " — " + configuration.modelName();
  }

  /** The audit summary of a changed task assignment (DC-TX-10). */
  static String assignmentSummary(
      AiTask task, List<String> keys, Map<String, ProviderConfiguration> configurations) {
    if (task == AiTask.SL_T_3) {
      return "AI settings: provider of Similar-incident search changed to "
          + kindName(configurations.get(keys.getFirst()).providerKind())
          + ".";
    }
    return "AI settings: provider order of "
        + taskName(task)
        + " changed to "
        + keys.stream()
            .map(key -> kindName(configurations.get(key).providerKind()))
            .collect(Collectors.joining(", "))
        + ".";
  }

  /** The audit summary of changed data routing rules, in DM-R-42's order (DC-TX-10). */
  static String routingSummary(List<DataCategory> changed) {
    return "AI settings: data routing of "
        + changed.stream().map(DataCategory::displayName).collect(Collectors.joining(", "))
        + " changed.";
  }
}
