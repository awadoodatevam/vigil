package vigil.workflows;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The Condition fields of DM-R-25 with their value types and the operators of DM-R-26 (complete
 * lists), and their display names (DC-TX-06).
 */
final class ConditionFields {

  static final List<String> LISTED = List.of("in", "not_in");
  private static final List<String> EQUALITY = List.of("equals", "not_equals", "in", "not_in");
  private static final List<String> SET = List.of("contains", "not_contains");
  private static final List<String> CRITICALITIES = List.of("critical", "high", "medium", "low");

  /** The JSON form of a value. */
  enum Form {
    VALUE,
    KEY,
    INTEGER,
    BOOLEAN
  }

  /** The value types of DM-R-26 with their operators. */
  enum ValueType {
    ORDERED_ENUM(
        List.of("equals", "not_equals", "in", "not_in", "at_least", "at_most"), Form.VALUE),
    ENUM(EQUALITY, Form.VALUE),
    KEY(EQUALITY, Form.KEY),
    KEY_SET(SET, Form.KEY),
    ENUM_SET(SET, Form.VALUE),
    INTEGER(
        List.of(
            "equals",
            "not_equals",
            "greater_than",
            "greater_or_equal",
            "less_than",
            "less_or_equal"),
        Form.INTEGER),
    BOOLEAN(List.of("is"), Form.BOOLEAN);

    final List<String> operators;
    final Form form;

    ValueType(List<String> operators, Form form) {
      this.operators = operators;
      this.form = form;
    }
  }

  /** What a key field's values name (the validation's reference). */
  enum Reference {
    NONE,
    TEAM,
    COMPONENT,
    SERVICE,
    ALERT_TYPE
  }

  /** A field: value type, allowed values (empty for any), reference and display name. */
  record Field(ValueType type, List<String> values, Reference reference, String displayName) {}

  /** The fields in the order of DM-R-25. */
  static final Map<String, Field> FIELDS = fields();

  private ConditionFields() {}

  private static Map<String, Field> fields() {
    Map<String, Field> fields = new LinkedHashMap<>();
    fields.put(
        "severity",
        new Field(
            ValueType.ORDERED_ENUM, List.of("P1", "P2", "P3", "P4"), Reference.NONE, "Severity"));
    fields.put("owner_team", new Field(ValueType.KEY, List.of(), Reference.TEAM, "Owner team"));
    fields.put(
        "informed_teams",
        new Field(ValueType.KEY_SET, List.of(), Reference.TEAM, "Informed teams"));
    fields.put(
        "hypothesis_component",
        new Field(ValueType.KEY, List.of(), Reference.COMPONENT, "Hypothesis component"));
    fields.put(
        "hypothesis_component_kind",
        new Field(
            ValueType.ENUM,
            List.of("server", "application", "database", "queue", "check"),
            Reference.NONE,
            "Hypothesis component kind"));
    fields.put(
        "hypothesis_criticality",
        new Field(ValueType.ORDERED_ENUM, CRITICALITIES, Reference.NONE, "Hypothesis criticality"));
    fields.put(
        "affected_services",
        new Field(ValueType.KEY_SET, List.of(), Reference.SERVICE, "Affected services"));
    fields.put(
        "affected_service_count",
        new Field(ValueType.INTEGER, List.of(), Reference.NONE, "Number of affected services"));
    fields.put(
        "highest_service_criticality",
        new Field(
            ValueType.ORDERED_ENUM, CRITICALITIES, Reference.NONE, "Highest service criticality"));
    fields.put(
        "alert_count", new Field(ValueType.INTEGER, List.of(), Reference.NONE, "Number of alerts"));
    fields.put(
        "alert_types",
        new Field(ValueType.KEY_SET, List.of(), Reference.ALERT_TYPE, "Alert types"));
    fields.put(
        "alert_sources",
        new Field(
            ValueType.ENUM_SET,
            List.of("zabbix", "alertmanager"),
            Reference.NONE,
            "Alert sources"));
    fields.put(
        "acknowledged", new Field(ValueType.BOOLEAN, List.of(), Reference.NONE, "Acknowledged"));
    fields.put(
        "escalation_level",
        new Field(ValueType.INTEGER, List.of(), Reference.NONE, "Escalation level"));
    fields.put(
        "ai_investigation_available",
        new Field(ValueType.BOOLEAN, List.of(), Reference.NONE, "AI investigation available"));
    fields.put(
        "reopen_count", new Field(ValueType.INTEGER, List.of(), Reference.NONE, "Times reopened"));
    return Collections.unmodifiableMap(fields);
  }
}
