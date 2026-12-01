// The Condition fields and operators of the branches editor (DM-R-25, DM-R-26, DC-TX-06; P-37 spec Section 6.6 item 5).
import type { components } from "../api/generated/vigil-api";
import {
  componentKindName,
  criticalityName,
  severityName,
  sourceKindName,
} from "../format/names";

export type EditorReference = components["schemas"]["EditorReference"];

/** The value type of a field (DM-R-26). */
export type FieldType =
  | "ordered_enum"
  | "enum"
  | "key"
  | "key_set"
  | "enum_set"
  | "integer"
  | "boolean";

/** Where a field's values come from (DC-TX-06 "Value inputs"). */
type Values =
  | "severities"
  | "criticalities"
  | "component_kinds"
  | "alert_sources"
  | "teams"
  | "components"
  | "services"
  | "alert_types"
  | "none";

export interface Field {
  key: string;
  name: string;
  type: FieldType;
  values: Values;
}

/** The fields in DC-TX-06's order (complete list). */
export const FIELDS: readonly Field[] = [
  {
    key: "severity",
    name: "Severity",
    type: "ordered_enum",
    values: "severities",
  },
  { key: "owner_team", name: "Owner team", type: "key", values: "teams" },
  {
    key: "informed_teams",
    name: "Informed teams",
    type: "key_set",
    values: "teams",
  },
  {
    key: "hypothesis_component",
    name: "Hypothesis component",
    type: "key",
    values: "components",
  },
  {
    key: "hypothesis_component_kind",
    name: "Hypothesis component kind",
    type: "enum",
    values: "component_kinds",
  },
  {
    key: "hypothesis_criticality",
    name: "Hypothesis criticality",
    type: "ordered_enum",
    values: "criticalities",
  },
  {
    key: "affected_services",
    name: "Affected services",
    type: "key_set",
    values: "services",
  },
  {
    key: "affected_service_count",
    name: "Number of affected services",
    type: "integer",
    values: "none",
  },
  {
    key: "highest_service_criticality",
    name: "Highest service criticality",
    type: "ordered_enum",
    values: "criticalities",
  },
  {
    key: "alert_count",
    name: "Number of alerts",
    type: "integer",
    values: "none",
  },
  {
    key: "alert_types",
    name: "Alert types",
    type: "key_set",
    values: "alert_types",
  },
  {
    key: "alert_sources",
    name: "Alert sources",
    type: "enum_set",
    values: "alert_sources",
  },
  {
    key: "acknowledged",
    name: "Acknowledged",
    type: "boolean",
    values: "none",
  },
  {
    key: "escalation_level",
    name: "Escalation level",
    type: "integer",
    values: "none",
  },
  {
    key: "ai_investigation_available",
    name: "AI investigation available",
    type: "boolean",
    values: "none",
  },
  {
    key: "reopen_count",
    name: "Times reopened",
    type: "integer",
    values: "none",
  },
];

/** The fields marked "routing: yes" in DM-R-25, in FIELDS' order (DC-TX-06; P-38 spec Section 6.7 item 1). */
export const ROUTING_FIELDS: readonly Field[] = FIELDS.filter((field) =>
  [
    "hypothesis_component",
    "hypothesis_component_kind",
    "hypothesis_criticality",
    "affected_services",
    "affected_service_count",
    "highest_service_criticality",
    "alert_count",
    "alert_types",
    "alert_sources",
  ].includes(field.key),
);

const EQUALITY = ["equals", "not_equals", "in", "not_in"];

/** The operators of each value type in DM-R-26's order (complete list). */
export const OPERATORS: Record<FieldType, readonly string[]> = {
  ordered_enum: [...EQUALITY, "at_least", "at_most"],
  enum: EQUALITY,
  key: EQUALITY,
  key_set: ["contains", "not_contains"],
  enum_set: ["contains", "not_contains"],
  integer: [
    "equals",
    "not_equals",
    "greater_than",
    "greater_or_equal",
    "less_than",
    "less_or_equal",
  ],
  boolean: ["is"],
};

const ENUM_OPERATORS: Record<string, string> = {
  equals: "is",
  not_equals: "is not",
  in: "is one of",
  not_in: "is not one of",
  at_least: "is at least",
  at_most: "is at most",
  contains: "includes",
  not_contains: "does not include",
  is: "is",
};

const INTEGER_OPERATORS: Record<string, string> = {
  equals: "=",
  not_equals: "≠",
  greater_than: ">",
  greater_or_equal: "≥",
  less_than: "<",
  less_or_equal: "≤",
};

/** An operator's display text for a field's value type (DC-TX-06). */
export function operatorText(type: FieldType, operator: string): string {
  return (
    (type === "integer" ? INTEGER_OPERATORS : ENUM_OPERATORS)[operator] ??
    operator
  );
}

export function fieldOf(key: string): Field | undefined {
  return FIELDS.find((field) => field.key === key);
}

/** Whether the operator takes several values (`in`, `not_in`; DM-V-03). */
export function isListed(operator: string): boolean {
  return operator === "in" || operator === "not_in";
}

/** The values offered for a field, as value and display text (DC-TX-06 "Value inputs"). */
export function fieldValues(
  field: Field,
  reference: EditorReference,
): { value: string; text: string }[] {
  const keyed = (key: string, name: string) => ({
    value: key,
    text: `${name} (${key})`,
  });
  switch (field.values) {
    case "severities":
      return ["P1", "P2", "P3", "P4"].map((value) => ({
        value,
        text: severityName(value),
      }));
    case "criticalities":
      return ["critical", "high", "medium", "low"].map((value) => ({
        value,
        text: criticalityName(value),
      }));
    case "component_kinds":
      return ["server", "application", "database", "queue", "check"].map(
        (value) => ({ value, text: componentKindName(value) }),
      );
    case "alert_sources":
      return ["zabbix", "alertmanager"].map((value) => ({
        value,
        text: sourceKindName(value),
      }));
    case "teams":
      return reference.teams.map((team) => ({
        value: team.team_key,
        text: team.name,
      }));
    case "components":
      return reference.components.map((c) => keyed(c.component_key, c.name));
    case "services":
      return reference.services.map((s) => keyed(s.service_key, s.name));
    case "alert_types":
      return reference.alert_types.map((type) => ({
        value: type.alert_type,
        text: type.display_name,
      }));
    case "none":
      return [];
  }
}
