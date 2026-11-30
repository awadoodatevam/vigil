package vigil.workflows.api;

import java.util.Arrays;
import java.util.Optional;

/** What a test replay runs (DM-E-49 {@code subject_kind}, complete list). */
public enum TestReplaySubject {
  VERSION("version"),
  DRAFT("draft");

  private final String key;

  TestReplaySubject(String key) {
    this.key = key;
  }

  public String key() {
    return key;
  }

  /** The value with exactly this key; empty for {@code null} or an unknown key. */
  public static Optional<TestReplaySubject> fromKey(String key) {
    return Arrays.stream(values()).filter(value -> value.key.equals(key)).findFirst();
  }
}
