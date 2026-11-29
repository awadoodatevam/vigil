package vigil.workflows.api;

import java.util.List;
import vigil.shared.StepCall.StepType;

/** The display names of a step type and its parameters, in catalogue order (DC-TX-05). */
public record StepTypeDisplay(
    StepType type, String displayName, List<ParameterDisplay> parameters) {

  public StepTypeDisplay {
    parameters = List.copyOf(parameters);
  }
}
