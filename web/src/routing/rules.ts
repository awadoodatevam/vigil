// The routing rules screen's texts and form state (DC-S08, DC-TX-06, DC-TX-11; P-38 spec Section 6.6): the card lines
// of a rule, the form's copy of the rules with its changes, the request a save sends and the places of its problems.
import type { components } from "../api/generated/vigil-api";
import { listText } from "../format/names";
import { withField, type Comparison } from "../editor/Branches";
import {
  ROUTING_FIELDS,
  fieldValues,
  isListed,
  operatorText,
  type EditorReference,
} from "../editor/fields";

type Schemas = components["schemas"];
export type RuleSet = Schemas["RoutingRuleSet"];
export type Rule = Schemas["RoutingRule"];
export type Condition = Schemas["RoutingCondition"];
export type RulesSave = Schemas["RoutingRulesSave"];

export const EXPLANATION =
  "Rules are checked from top to bottom. The first rule whose conditions all match sets the severity, owner and" +
  " informed teams of a new incident. A change applies to incidents assigned after it is saved; incidents already" +
  " open keep their assignment.";

export const DEFAULT_RULE = "Always (default rule)";

/** A team's name from AR-I-50's teams; a key not among them is shown as the key. */
export function teamName(key: string, reference: EditorReference): string {
  return reference.teams.find((team) => team.team_key === key)?.name ?? key;
}

/** A condition as text (DC-TX-06): "{field} {operator} {value}", several values joined by ", ". */
export function conditionText(
  condition: Condition,
  reference: EditorReference,
): string {
  const field = ROUTING_FIELDS.find((f) => f.key === condition.field);
  if (field === undefined) {
    return `${condition.field} ${condition.operator} ${condition.values.join(", ")}`;
  }
  const offered = fieldValues(field, reference);
  const values = condition.values.map(
    (value) => offered.find((option) => option.value === value)?.text ?? value,
  );
  return `${field.name} ${operatorText(field.type, condition.operator)} ${values.join(", ")}`;
}

/** "When: …" of a rule, or "Always (default rule)" for the last rule. */
export function whenText(
  rule: Rule,
  last: boolean,
  reference: EditorReference,
): string {
  if (last) {
    return DEFAULT_RULE;
  }
  return rule.conditions
    .map((condition) => conditionText(condition, reference))
    .join(" and ");
}

/** The owner line's value (DC-S08-03). */
export function ownerText(rule: Rule, reference: EditorReference): string {
  const team = teamName(rule.owner_team_key, reference);
  return rule.owner_mode === "fixed_team"
    ? team
    : `owner of the hypothesis component; otherwise ${team}`;
}

/** The informed line's value (DC-S08-03). */
export function informedText(rule: Rule, reference: EditorReference): string {
  const teams = rule.informed_team_keys.map((key) => teamName(key, reference));
  if (teams.length === 0) {
    return rule.inform_affected_service_owners
      ? "owners of affected services"
      : "none";
  }
  const text = listText(teams);
  return rule.inform_affected_service_owners
    ? `${text} and the owners of affected services`
    : text;
}

/** A rule in the form (DC-S08-04): `ruleKey` null for a new rule, `ownerTeamKey` "" for no team. */
export interface FormRule {
  ruleKey: string | null;
  name: string;
  conditions: Comparison[];
  severity: string;
  ownerMode: "fixed_team" | "hypothesis_component_owner";
  ownerTeamKey: string;
  informedTeamKeys: string[];
  informOwners: boolean;
}

function toComparison(condition: Condition): Comparison {
  const field = ROUTING_FIELDS.find((f) => f.key === condition.field);
  const first = condition.values[0] ?? null;
  let value: unknown;
  if (isListed(condition.operator)) {
    value = [...condition.values];
  } else if (field?.type === "integer" && first !== null) {
    value = /^\d+$/.test(first) ? Number(first) : first;
  } else {
    value = first;
  }
  return { field: condition.field, operator: condition.operator, value };
}

/** The form's copy of the rules ("Edit rules"). */
export function toForm(rules: readonly Rule[]): FormRule[] {
  return rules.map((rule) => ({
    ruleKey: rule.rule_key,
    name: rule.name,
    conditions: rule.conditions.map(toComparison),
    severity: rule.severity,
    ownerMode: rule.owner_mode,
    ownerTeamKey: rule.owner_team_key,
    informedTeamKeys: [...rule.informed_team_keys],
    informOwners: rule.inform_affected_service_owners,
  }));
}

/** "Add condition": the first routing field, its first operator and no value. */
export function newCondition(): Comparison {
  return withField(ROUTING_FIELDS[0].key, ROUTING_FIELDS);
}

/** "Add rule": above the default rule (CTX-D-109 (7)). */
export function addRule(rules: readonly FormRule[]): FormRule[] {
  const rule: FormRule = {
    ruleKey: null,
    name: "New rule",
    conditions: [newCondition()],
    severity: "P4",
    ownerMode: "fixed_team",
    ownerTeamKey: "",
    informedTeamKeys: [],
    informOwners: false,
  };
  return [...rules.slice(0, -1), rule, ...rules.slice(-1)];
}

/** Moves the rule at `index` by `by` (-1 up, +1 down), never onto or below the default rule. */
export function moveRule(
  rules: readonly FormRule[],
  index: number,
  by: -1 | 1,
): FormRule[] {
  const target = index + by;
  if (target < 0 || target >= rules.length - 1 || index >= rules.length - 1) {
    return [...rules];
  }
  const moved = [...rules];
  [moved[index], moved[target]] = [moved[target], moved[index]];
  return moved;
}

export function removeRule(
  rules: readonly FormRule[],
  index: number,
): FormRule[] {
  return rules.filter((_, k) => k !== index);
}

export function changeRule(
  rules: readonly FormRule[],
  index: number,
  change: Partial<FormRule>,
): FormRule[] {
  return rules.map((rule, k) => (k === index ? { ...rule, ...change } : rule));
}

function values(comparison: Comparison): string[] {
  const value = comparison.value;
  if (value === null || value === undefined || value === "") {
    return [];
  }
  if (Array.isArray(value)) {
    return value.map(String);
  }
  return [String(value)];
}

/** AR-I-56's body (P-38 spec Section 6.6 item 4). */
export function saveRequest(
  base: number,
  rules: readonly FormRule[],
): RulesSave {
  return {
    base_revision: base,
    rules: rules.map((rule) => ({
      rule_key: rule.ruleKey,
      name: rule.name,
      conditions: rule.conditions.map((comparison) => ({
        field: comparison.field,
        operator: comparison.operator,
        values: values(comparison),
      })),
      severity: rule.severity,
      owner_mode: rule.ownerMode,
      owner_team_key: rule.ownerTeamKey,
      informed_team_keys: rule.informedTeamKeys,
      inform_affected_service_owners: rule.informOwners,
    })),
  };
}

/** The places of the form where problems are shown (DC-S08-04, VD-C-47). */
export type Place =
  | { kind: "list" }
  | { kind: "name"; rule: number }
  | { kind: "condition"; rule: number; condition: number }
  | { kind: "conditions"; rule: number }
  | { kind: "team"; rule: number }
  | { kind: "informed"; rule: number };

export function placeKey(place: Place): string {
  switch (place.kind) {
    case "list":
      return "list";
    case "condition":
      return `${place.rule}:condition:${place.condition}`;
    default:
      return `${place.rule}:${place.kind}`;
  }
}

interface Spot {
  rule: number | null;
  field: string | null;
  condition: number | null;
}

function placeOf(spot: Spot | undefined): Place {
  if (spot === undefined || spot.rule === null) {
    return { kind: "list" };
  }
  switch (spot.field) {
    case "name":
      return { kind: "name", rule: spot.rule };
    case "conditions":
      return spot.condition === null
        ? { kind: "conditions", rule: spot.rule }
        : { kind: "condition", rule: spot.rule, condition: spot.condition };
    case "owner_team_key":
      return { kind: "team", rule: spot.rule };
    case "informed_team_keys":
      return { kind: "informed", rule: spot.rule };
    default:
      return { kind: "list" };
  }
}

/** The problems of a 422 answer by place key, each place's lines in the answer's order. */
export function problemsByPlace(
  details: Record<string, unknown> | null,
): Map<string, string[]> {
  const problems = Array.isArray(details?.problems)
    ? (details.problems as unknown[]).map(String)
    : [];
  const places = Array.isArray(details?.places)
    ? (details.places as Spot[])
    : [];
  const shown = new Map<string, string[]>();
  problems.forEach((problem, index) => {
    const key = placeKey(placeOf(places[index]));
    shown.set(key, [...(shown.get(key) ?? []), problem]);
  });
  return shown;
}
