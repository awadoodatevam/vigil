package democontrol;

import static democontrol.Button.FAULT_NAMES;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.databind.JsonNode;

/**
 * The control panel's state (DC-S12-02 to DC-S12-06, DD-F-10 {@code fault_state}): the record of
 * active faults, the storm clock, the running operation, the reachability and the last result; the
 * guards and the texts of the page. The record, the storm clock and the last result are kept in the
 * state file (AR-X-04), and beside them the client names of DC-S12-08: the saved ones ({@code
 * client}) and those of the last completed Reset ({@code client_applied}).
 */
class Panel {

  private final Clock clock;
  private final String product;
  private final String vigilUrl;
  private final Path stateFile;
  private final ClientNames defaults;

  private final TreeMap<String, Instant> record = new TreeMap<>();
  private Instant stormStarted;
  private String stormLabel;
  private LastResult last;
  private ClientNames saved;
  private ClientNames applied;

  private Button running;
  private long generation;
  private Instant runStarted;
  private boolean labClear;
  private boolean vigilReady;

  private boolean labAnswered;
  private boolean vigilAnswered;
  private String labError;
  private String vigilError;
  private Lab.Counts counts = new Lab.Counts(0, 0);

  /** The panel with the default client names read from the JAR's DD-F-01 (DC-S12-08). */
  Panel(Clock clock, String product, String vigilUrl, Path stateFile) {
    this(clock, product, vigilUrl, stateFile, ClientNames.defaults());
  }

  Panel(Clock clock, String product, String vigilUrl, Path stateFile, ClientNames defaults) {
    this.clock = clock;
    this.product = product;
    this.vigilUrl = vigilUrl;
    this.stateFile = stateFile;
    this.defaults = defaults;
    this.saved = defaults;
    this.applied = defaults;
    load();
  }

  static String iso(Instant instant) {
    return instant.truncatedTo(ChronoUnit.MILLIS).toString();
  }

  String product() {
    return product;
  }

  synchronized boolean connected() {
    return labAnswered && vigilAnswered;
  }

  /** Counts the accepted "Clear all faults" and "Reset" presses (spec 6.4 item 3). */
  synchronized long generation() {
    return generation;
  }

  synchronized boolean operationRunning() {
    return running != null;
  }

  synchronized Instant runStarted() {
    return runStarted;
  }

  /** The guard text of DC-S12-03 that refuses the button now, or null. */
  synchronized String refusal(Button button) {
    if (running == Button.CLEAR) {
      return "Wait: Clear all faults is running.";
    }
    if (running == Button.RESET) {
      return "Wait: Reset is running.";
    }
    if (button.storm
        && (record.containsKey("SL-F-1")
            || record.containsKey("SL-F-2")
            || record.containsKey("SL-F-3"))) {
      return "Clear all faults first (active: " + String.join(", ", record.keySet()) + ").";
    }
    if (button == Button.CUT_CLOUD_AI && record.containsKey("SL-F-4")) {
      return "Already active.";
    }
    if (button == Button.CLEAR && record.isEmpty()) {
      return "No active faults.";
    }
    return null;
  }

  /**
   * Accepts the press of a button: null when it is accepted (its faults recorded, the storm clock
   * or the operation started), otherwise the reason it is refused.
   */
  synchronized String accept(Button button) {
    if (!connected()) {
      return "Connecting…";
    }
    String refusal = refusal(button);
    if (refusal != null) {
      return refusal;
    }
    Instant now = clock.instant();
    for (String fault : button.faults) {
      record.putIfAbsent(fault, now);
    }
    if (button.storm) {
      stormStarted = now;
      stormLabel = button.label;
    }
    if (button == Button.CLEAR || button == Button.RESET) {
      generation++;
      running = button;
      runStarted = now;
      labClear = false;
      vigilReady = false;
    }
    if (button == Button.RESET) {
      stormStarted = null;
      stormLabel = null;
    }
    save();
    return null;
  }

  synchronized void labRead(Lab.Counts read) {
    counts = read;
  }

  synchronized void branchADone() {
    labClear = true;
  }

  synchronized void branchBDone() {
    vigilReady = true;
  }

  /** Ends the running operation with its result; the record is emptied when asked. */
  synchronized void finish(LastResult result, boolean emptyRecord) {
    running = null;
    runStarted = null;
    last = result;
    if (emptyRecord) {
      record.clear();
    }
    save();
  }

  /** The saved client names (DC-S12-08). */
  synchronized ClientNames savedNames() {
    return saved;
  }

  /** Saves the client names; the next Reset uses them (DC-S12-08). */
  synchronized void saveNames(ClientNames names) {
    saved = names;
    save();
  }

  /** Ends a Reset; the names it started with become the applied ones when it completed. */
  synchronized void finishReset(LastResult result, boolean emptyRecord, ClientNames names) {
    if (result.completed()) {
      applied = names;
    }
    finish(result, emptyRecord);
  }

  /** A fault button that failed: its result becomes the last result; the record is kept. */
  synchronized void faultButtonFailed(LastResult result) {
    last = result;
    save();
  }

  /** The result of a lab reachability check: null when it succeeded. */
  synchronized void labChecked(String error, Lab.Counts read) {
    labAnswered = true;
    labError = error;
    if (read != null) {
      counts = read;
    }
  }

  /** The result of a Vigil reachability check: null when it succeeded. */
  synchronized void vigilChecked(String error) {
    vigilAnswered = true;
    vigilError = error;
  }

  /** The status line of DC-S12-05. */
  synchronized String status() {
    if (running == Button.CLEAR) {
      return "Clearing faults… %d s — firing lab alerts: Zabbix %d, Alertmanager %d"
          .formatted(elapsed(), counts.zabbix(), counts.alertmanager());
    }
    if (running == Button.RESET) {
      return "Resetting… %d s — lab: %s, %s: %s"
          .formatted(
              elapsed(),
              labClear ? "Clear" : "Clearing",
              product,
              vigilReady ? "Ready" : "Resetting");
    }
    if (labError != null) {
      return "Cannot reach the lab: " + labError + ".";
    }
    if (vigilError != null) {
      return "Cannot reach " + product + ": " + vigilError + ".";
    }
    return last == null ? "Idle" : last.line();
  }

  /** The storm clock line of DC-S12-06, or null. */
  synchronized String stormClock() {
    if (stormStarted == null) {
      return null;
    }
    long seconds = Math.max(0, Duration.between(stormStarted, clock.instant()).toSeconds());
    return "T+%d:%02d since '%s'".formatted(seconds / 60, seconds % 60, stormLabel);
  }

  private long elapsed() {
    return Math.max(0, Duration.between(runStarted, clock.instant()).toSeconds());
  }

  /** The answer of GET /api/state (spec 6.3 item 4). */
  synchronized Map<String, Object> view() {
    Map<String, Object> view = new LinkedHashMap<>();
    view.put("product", product);
    view.put("vigil_url", vigilUrl);
    view.put("connected", connected());
    List<Map<String, Object>> active = new ArrayList<>();
    record.forEach(
        (fault, since) ->
            active.add(
                Map.of("fault", fault, "name", FAULT_NAMES.get(fault), "since", iso(since))));
    view.put("active", active);
    List<Map<String, Object>> buttons = new ArrayList<>();
    for (Button button : Button.values()) {
      Map<String, Object> entry = new LinkedHashMap<>();
      entry.putAll(Map.of("key", button.key, "label", button.label));
      entry.put("description", button.description(product));
      entry.put("refused", refusal(button));
      buttons.add(entry);
    }
    view.put("buttons", buttons);
    view.put("status", status());
    view.put("storm_clock", stormClock());
    view.put("last_result", last);
    Map<String, Object> client = new LinkedHashMap<>();
    client.put("defaults", defaults.map());
    client.put("saved", saved.map());
    client.put("applied", applied.map());
    view.put("client", client);
    return view;
  }

  private static Instant instant(JsonNode node) {
    return Instant.parse(node.asString());
  }

  private void load() {
    if (!Files.exists(stateFile)) {
      return;
    }
    JsonNode json;
    try {
      json = Http.JSON.readTree(Files.readString(stateFile));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    json.path("record").properties().forEach(e -> record.put(e.getKey(), instant(e.getValue())));
    JsonNode storm = json.path("storm_clock");
    stormStarted = storm.isObject() ? instant(storm.path("started")) : null;
    stormLabel = storm.isObject() ? storm.path("label").asString() : null;
    last =
        json.path("last_result").isObject()
            ? Http.JSON.treeToValue(json.get("last_result"), LastResult.class)
            : null;
    ClientNames savedNames = ClientNames.of(json.get("client"));
    saved = savedNames == null ? defaults : savedNames;
    ClientNames appliedNames = ClientNames.of(json.get("client_applied"));
    applied = appliedNames == null ? defaults : appliedNames;
  }

  private void save() {
    Map<String, Object> state = new LinkedHashMap<>();
    Map<String, String> lines = new TreeMap<>();
    record.forEach((fault, since) -> lines.put(fault, iso(since)));
    state.put("record", lines);
    state.put(
        "storm_clock",
        stormStarted == null ? null : Map.of("started", iso(stormStarted), "label", stormLabel));
    state.put("last_result", last);
    state.put("client", saved.map());
    state.put("client_applied", applied.map());
    try {
      Path folder = stateFile.toAbsolutePath().getParent();
      Files.createDirectories(folder);
      Path temporary = Files.createTempFile(folder, ".state-", ".json");
      Files.writeString(temporary, Http.JSON.writeValueAsString(state));
      Files.move(
          temporary,
          stateFile,
          StandardCopyOption.ATOMIC_MOVE,
          StandardCopyOption.REPLACE_EXISTING);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
