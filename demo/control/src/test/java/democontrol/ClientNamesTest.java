package democontrol;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The client names of DC-S12-08 without a server: the defaults, the table, its counts. */
class ClientNamesTest {

  private static final Path DATA = Path.of("../../docs/31-demo-data");
  private static final List<String> VALUES =
      List.of("file:../../deploy/values/local.yaml", "classpath:test-values/derived.yaml");
  static final ClientNames OTHER =
      new ClientNames("Asiacell", "Ali Hassan", "Sara Karim Ahmed", "Noor Jabbar");

  @Test
  @DisplayName("DC-S12-08 the defaults are read from DD-F-01")
  void defaults() throws Exception {
    assertThat(ClientNames.defaults())
        .isEqualTo(new ClientNames("Jazz", "Hira Baig", "Usman Tariq", "Farah Naqvi"));
    assertThat(ClientNames.defaults().map())
        .containsExactly(
            Map.entry("client", "Jazz"),
            Map.entry("noc-l1", "Hira Baig"),
            Map.entry("dbops-engineer", "Usman Tariq"),
            Map.entry("dbops-lead", "Farah Naqvi"));
    // the JAR's DD-F-01 is the document's file.
    String identity = Files.readString(DATA.resolve("01-tenant-identity.yaml"));
    assertThat(Bundle.resource("01-tenant-identity.yaml")).isEqualTo(identity);
    assertThat(ClientNames.fromIdentity(identity)).isEqualTo(ClientNames.defaults());
    // a DD-F-01 without the customer name or one of the three users cannot start the panel.
    assertThatThrownBy(
            () -> ClientNames.fromIdentity(identity.replace("customer_name:", "customer:")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("customer_name");
    assertThatThrownBy(
            () ->
                ClientNames.fromIdentity(
                    identity.replace("{username: dbops-lead,", "{username: other,")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("dbops-lead");
  }

  private static Map<String, String> texts(Map<String, byte[]> entries) {
    Map<String, String> texts = new LinkedHashMap<>();
    entries.forEach((name, bytes) -> texts.put(name, new String(bytes, StandardCharsets.UTF_8)));
    return texts;
  }

  @Test
  @DisplayName(
      "DC-S12-08 other names replace exactly the texts of the table, and the defaults give the"
          + " unchanged bundle byte for byte")
  void table() throws Exception {
    Map<String, String> values = Values.read(VALUES);
    assertThat(Bundle.build(values, ClientNames.defaults())).isEqualTo(Bundle.build(values));

    Map<String, String> plain = texts(Bundle.entries(values));
    Map<String, String> other = texts(Bundle.entries(values, OTHER));
    assertThat(other.keySet()).containsExactlyElementsOf(plain.keySet());
    Map<String, String> expected = new LinkedHashMap<>(plain);
    expected.put(
        "01-tenant-identity.yaml",
        plain
            .get("01-tenant-identity.yaml")
            .replace("customer_name: \"Jazz\"", "customer_name: \"Asiacell\"")
            .replace("\"Hira Baig (NOC L1)\"", "\"Ali Hassan (NOC L1)\"")
            .replace("\"Usman Tariq (DB Ops)\"", "\"Sara Karim Ahmed (DB Ops)\"")
            .replace("\"Farah Naqvi (DB Ops Lead)\"", "\"Noor Jabbar (DB Ops Lead)\""));
    expected.put(
        "03-monitoring.yaml",
        plain.get("03-monitoring.yaml").replace("— Jazz lab\"", "— Asiacell lab\""));
    expected.put(
        "07-settings.yaml",
        plain
            .get("07-settings.yaml")
            .replace("— Jazz lab\"", "— Asiacell lab\"")
            .replace("Approvals — Usman\"", "Approvals — Sara\"")
            .replace("Approvals — Farah\"", "Approvals — Noor\""));
    assertThat(other).isEqualTo(expected);
    // the replaced lines, as the tenant will hold them.
    assertThat(other.get("01-tenant-identity.yaml"))
        .contains("customer_name: \"Asiacell\"")
        .contains("display_name: \"Sara Karim Ahmed (DB Ops)\"")
        .contains("display_name: \"Demo Presenter\"");
    assertThat(other.get("07-settings.yaml"))
        .contains("\"Zabbix — Asiacell lab\"")
        .contains("address: \"Techfinity Demo / Approvals — Noor\"");

    // a name that is another line's "from" text is not replaced again.
    ClientNames crossed =
        new ClientNames("Hira Baig (NOC L1)", "Usman Tariq (DB Ops)", "Farah", "Usman");
    Map<String, String> once = texts(Bundle.entries(values, crossed));
    assertThat(once.get("01-tenant-identity.yaml"))
        .contains("customer_name: \"Hira Baig (NOC L1)\"")
        .contains("display_name: \"Usman Tariq (DB Ops) (NOC L1)\"")
        .contains("display_name: \"Farah (DB Ops)\"")
        .contains("display_name: \"Usman (DB Ops Lead)\"");
    assertThat(once.get("07-settings.yaml"))
        .contains("Approvals — Farah\", credential_ref: cred-teams-dbops-engineer")
        .contains("Approvals — Usman\", credential_ref: cred-teams-dbops-lead");
  }

  @Test
  @DisplayName("DC-S12-08 a seed without one of the texts fails the Reset with its text")
  void missingText() throws Exception {
    Map<String, String> texts = texts(Bundle.entries(Values.read(VALUES)));
    Map<String, List<String>> lines =
        Map.of(
            "01-tenant-identity.yaml",
            List.of(
                "customer_name: \"Jazz\"",
                "\"Hira Baig (NOC L1)\"",
                "\"Usman Tariq (DB Ops)\"",
                "\"Farah Naqvi (DB Ops Lead)\""),
            "03-monitoring.yaml",
            List.of("— Jazz lab\""),
            "07-settings.yaml",
            List.of("— Jazz lab\"", "Approvals — Usman\"", "Approvals — Farah\""));
    for (Map.Entry<String, List<String>> entry : lines.entrySet()) {
      for (String from : entry.getValue()) {
        String text = texts.get(entry.getKey());
        int at = text.indexOf(from);
        for (String changed :
            List.of(
                text.substring(0, at) + text.substring(at + from.length()),
                text + "\n# " + from + "\n")) {
          Map<String, String> seed = new LinkedHashMap<>(texts);
          seed.put(entry.getKey(), changed);
          for (ClientNames names : List.of(ClientNames.defaults(), OTHER)) {
            assertThatThrownBy(() -> names.apply(seed))
                .as("%s in %s", from, entry.getKey())
                .isInstanceOf(Failed.class)
                .hasMessage("The seed no longer holds '" + from + "'.");
          }
        }
      }
    }
  }
}
