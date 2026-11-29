package vigil.api;

import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

/** The answers of AR-I-40 to AR-I-46 and AR-I-50 (P-35 spec Section 6.7). */
final class WorkflowAnswers {

  private WorkflowAnswers() {}

  /** AR-I-40. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Workflow(String name, ActiveVersion activeVersion, Draft draft) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record ActiveVersion(long number, JsonNode content) {}

  /** The open draft (AR-I-40, AR-I-43). */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Draft(String id, long revision, long baseVersionNumber, JsonNode content) {}

  /** AR-I-41. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record StepTypes(List<StepType> stepTypes) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record StepType(
      String type, String displayName, List<Parameter> parameters, List<Output> outputs) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Parameter(
      String name,
      String displayName,
      String valueType,
      boolean required,
      RequiredWhen requiredWhen,
      List<AllowedValue> allowedValues,
      Long min,
      Long max,
      int minItems) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record RequiredWhen(String parameter, String value) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record AllowedValue(String value, String displayText) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Output(String key, String displayText) {}

  /** AR-I-42. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Versions(List<Version> versions) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Version(
      long number,
      boolean active,
      String origin,
      Long rollbackOfNumber,
      ActorName publishedBy,
      String publishedAt,
      JsonNode changeList) {}

  /** AR-I-44. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Revision(long revision) {}

  /** AR-I-45, AR-I-46. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record VersionNumber(long versionNumber) {}

  /** AR-I-50. */
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record EditorReference(
      List<TeamName> teams,
      List<Diagnostic> diagnostics,
      List<EscalationLevel> escalationLevels,
      List<Service> services,
      List<Component> components,
      List<AlertType> alertTypes) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Diagnostic(String diagnosticKey, String name) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record EscalationLevel(long level, List<TeamName> teams) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Service(String serviceKey, String name) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record Component(String componentKey, String name) {}

  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  record AlertType(String alertType, String displayName) {}
}
