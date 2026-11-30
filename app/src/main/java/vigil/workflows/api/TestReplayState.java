package vigil.workflows.api;

import java.util.Arrays;
import java.util.Optional;

/** The states of a test replay result (DM-E-49, DM-SM-16; complete list). */
public enum TestReplayState {
  RUNNING("running"),
  COMPLETED("completed"),
  FAILED("failed");

  private final String key;

  TestReplayState(String key) {
    this.key = key;
  }

  public String key() {
    return key;
  }

  /** The value with exactly this key; empty for {@code null} or an unknown key. */
  public static Optional<TestReplayState> fromKey(String key) {
    return Arrays.stream(values()).filter(value -> value.key.equals(key)).findFirst();
  }
}
