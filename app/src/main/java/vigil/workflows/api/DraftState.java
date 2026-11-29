package vigil.workflows.api;

import java.util.Arrays;
import java.util.Optional;

/** The state of a workflow draft (DM-E-46 {@code state}, DM-SM-06; complete list). */
public enum DraftState {
  OPEN("open"),
  PUBLISHED("published");

  private final String key;

  DraftState(String key) {
    this.key = key;
  }

  public String key() {
    return key;
  }

  /** The value with exactly this key; empty for {@code null} or an unknown key. */
  public static Optional<DraftState> fromKey(String key) {
    return Arrays.stream(values()).filter(value -> value.key.equals(key)).findFirst();
  }
}
