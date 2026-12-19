package democontrol;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import tools.jackson.databind.JsonNode;

/**
 * The client names of DC-S12-08 (CTX-D-115): the customer name and the display names of {@code
 * noc-l1}, {@code dbops-engineer} and {@code dbops-lead} without their role; the defaults from
 * DD-F-01, the check of a saved value and the replacements in the seed bundle.
 */
record ClientNames(String client, String nocL1, String dbopsEngineer, String dbopsLead) {

  /** The keys of {@code GET /api/state} and {@code PUT /api/client}, in DC-S12-08's order. */
  static final List<String> KEYS = List.of("client", "noc-l1", "dbops-engineer", "dbops-lead");

  /** The fields' labels by key (DC-S12-08). */
  static final Map<String, String> LABELS =
      Map.of(
          "client", "Client",
          "noc-l1", "NOC L1 engineer",
          "dbops-engineer", "DB Ops engineer",
          "dbops-lead", "DB Ops lead");

  private static final Pattern ROLE = Pattern.compile("^(.*) \\([^()]*\\)$");

  /** The outcome of {@link #check}: the trimmed names, or the problems by key. */
  record Checked(ClientNames names, Map<String, String> problems) {}

  /** One line of DC-S12-08's table: the entry, the text, how often it occurs, its replacement. */
  private record Replacement(String entry, String from, int count, String to) {}

  /** The names as a map of {@link #KEYS}. */
  Map<String, String> map() {
    Map<String, String> map = new LinkedHashMap<>();
    map.put("client", client);
    map.put("noc-l1", nocL1);
    map.put("dbops-engineer", dbopsEngineer);
    map.put("dbops-lead", dbopsLead);
    return map;
  }

  /** The names of a map of {@link #KEYS}, or null when one is missing or not a string. */
  static ClientNames of(JsonNode map) {
    List<String> values = new ArrayList<>();
    for (String key : KEYS) {
      if (map == null || !map.path(key).isString()) {
        return null;
      }
      values.add(map.get(key).stringValue());
    }
    return new ClientNames(values.get(0), values.get(1), values.get(2), values.get(3));
  }

  /** The defaults, read from the JAR's DD-F-01; a start that cannot read them fails. */
  static ClientNames defaults() {
    return fromIdentity(Bundle.resource("01-tenant-identity.yaml"));
  }

  /** The defaults of a DD-F-01 text. */
  static ClientNames fromIdentity(String yaml) {
    Object document = new Yaml(new SafeConstructor(new LoaderOptions())).load(yaml);
    Object settings = document instanceof Map<?, ?> top ? top.get("tenant_settings") : null;
    Object customer = settings instanceof Map<?, ?> map ? map.get("customer_name") : null;
    if (!(customer instanceof String client)) {
      throw new IllegalStateException(
          "demo-data/01-tenant-identity.yaml has no tenant_settings.customer_name");
    }
    Object users = ((Map<?, ?>) document).get("users");
    return new ClientNames(
        client,
        person(users, "noc-l1"),
        person(users, "dbops-engineer"),
        person(users, "dbops-lead"));
  }

  private static String person(Object users, String username) {
    if (users instanceof List<?> list) {
      for (Object user : list) {
        if (user instanceof Map<?, ?> map
            && username.equals(map.get("username"))
            && map.get("display_name") instanceof String name) {
          Matcher role = ROLE.matcher(name);
          return role.matches() ? role.group(1) : name;
        }
      }
    }
    throw new IllegalStateException(
        "demo-data/01-tenant-identity.yaml has no display_name of the user " + username);
  }

  /** The refusal text of a field (DC-S12-08). */
  static String problem(String key) {
    return LABELS.get(key) + ": 1 to 40 characters, without \" \\ $ { }";
  }

  /**
   * The trimmed names of a {@code PUT /api/client} body, or the problems by key when a value is
   * missing or refused (DC-S12-08: 1 to 40 characters, no control character, none of {@code " \ $ {
   * }}).
   */
  static Checked check(JsonNode body) {
    Map<String, String> problems = new LinkedHashMap<>();
    List<String> values = new ArrayList<>();
    for (String key : KEYS) {
      JsonNode value = body == null || !body.isObject() ? null : body.get(key);
      String trimmed = value != null && value.isString() ? value.stringValue().strip() : null;
      if (trimmed == null || !allowed(trimmed)) {
        problems.put(key, problem(key));
      }
      values.add(trimmed);
    }
    if (!problems.isEmpty()) {
      return new Checked(null, problems);
    }
    return new Checked(
        new ClientNames(values.get(0), values.get(1), values.get(2), values.get(3)), Map.of());
  }

  private static boolean allowed(String value) {
    int length = value.codePointCount(0, value.length());
    return length >= 1
        && length <= 40
        && value
            .codePoints()
            .noneMatch(c -> Character.getType(c) == Character.CONTROL || "\"\\${}".indexOf(c) >= 0);
  }

  private static String firstWord(String name) {
    return name.split("\\s+", 2)[0];
  }

  private List<Replacement> table() {
    String settings = "07-settings.yaml";
    String identity = "01-tenant-identity.yaml";
    return List.of(
        new Replacement(
            identity, "customer_name: \"Jazz\"", 1, "customer_name: \"" + client + "\""),
        new Replacement(identity, "\"Hira Baig (NOC L1)\"", 1, "\"" + nocL1 + " (NOC L1)\""),
        new Replacement(
            identity, "\"Usman Tariq (DB Ops)\"", 1, "\"" + dbopsEngineer + " (DB Ops)\""),
        new Replacement(
            identity, "\"Farah Naqvi (DB Ops Lead)\"", 1, "\"" + dbopsLead + " (DB Ops Lead)\""),
        new Replacement("03-monitoring.yaml", "— Jazz lab\"", 2, "— " + client + " lab\""),
        new Replacement(settings, "— Jazz lab\"", 2, "— " + client + " lab\""),
        new Replacement(
            settings, "Approvals — Usman\"", 1, "Approvals — " + firstWord(dbopsEngineer) + "\""),
        new Replacement(
            settings, "Approvals — Farah\"", 1, "Approvals — " + firstWord(dbopsLead) + "\""));
  }

  /**
   * The bundle's texts with DC-S12-08's table applied: each "from" text is counted in the text as
   * it was before any replacement and replaced where it was found, so a name never meets another
   * line of the table. A count that differs fails the Reset with DC-S12-08's text.
   */
  Map<String, String> apply(Map<String, String> texts) throws Failed {
    Map<String, List<Replacement>> byEntry = new LinkedHashMap<>();
    for (Replacement line : table()) {
      String text = texts.get(line.entry());
      int count = 0;
      for (int at = text.indexOf(line.from()); at >= 0; at = text.indexOf(line.from(), at + 1)) {
        count++;
      }
      if (count != line.count()) {
        throw new Failed("The seed no longer holds '" + line.from() + "'.");
      }
      byEntry.computeIfAbsent(line.entry(), entry -> new ArrayList<>()).add(line);
    }
    Map<String, String> replaced = new LinkedHashMap<>(texts);
    byEntry.forEach((entry, lines) -> replaced.put(entry, replace(texts.get(entry), lines)));
    return replaced;
  }

  private static String replace(String text, List<Replacement> lines) {
    StringBuilder out = new StringBuilder();
    int at = 0;
    while (true) {
      int next = -1;
      Replacement found = null;
      for (Replacement line : lines) {
        int index = text.indexOf(line.from(), at);
        if (index >= 0 && (next < 0 || index < next)) {
          next = index;
          found = line;
        }
      }
      if (found == null) {
        return out.append(text, at, text.length()).toString();
      }
      out.append(text, at, next).append(found.to());
      at = next + found.from().length();
    }
  }
}
