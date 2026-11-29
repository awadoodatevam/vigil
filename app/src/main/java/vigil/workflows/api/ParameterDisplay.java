package vigil.workflows.api;

import java.util.List;

/**
 * The display name of a step parameter and the display texts of its allowed values, in catalogue
 * order (DC-TX-05, DC-TX-01).
 */
public record ParameterDisplay(String name, String displayName, List<ValueText> allowedValues) {

  public ParameterDisplay {
    allowedValues = List.copyOf(allowedValues);
  }
}
