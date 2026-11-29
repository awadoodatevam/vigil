package vigil.workflows;

import java.util.Map;
import java.util.Set;

/**
 * What the validation and the change list read from other modules, read before they run: every team
 * and every diagnostic definition by key (name and whether active), the current service map
 * generation's component and service keys, and the alert types.
 */
record References(
    Map<String, Named> teams,
    Map<String, Named> diagnostics,
    Set<String> componentKeys,
    Set<String> serviceKeys,
    Set<String> alertTypes) {

  /** A team or diagnostic definition: its name and whether it is active. */
  record Named(String name, boolean active) {}

  References {
    teams = Map.copyOf(teams);
    diagnostics = Map.copyOf(diagnostics);
    componentKeys = Set.copyOf(componentKeys);
    serviceKeys = Set.copyOf(serviceKeys);
    alertTypes = Set.copyOf(alertTypes);
  }

  /** The team's name when it exists, else the key. */
  String teamName(String key) {
    Named team = teams.get(key);
    return team == null ? key : team.name();
  }

  /** The definition's name when it exists, else the key. */
  String diagnosticName(String key) {
    Named diagnostic = diagnostics.get(key);
    return diagnostic == null ? key : diagnostic.name();
  }

  boolean activeTeam(String key) {
    Named team = teams.get(key);
    return team != null && team.active();
  }

  boolean activeDiagnostic(String key) {
    Named diagnostic = diagnostics.get(key);
    return diagnostic != null && diagnostic.active();
  }
}
