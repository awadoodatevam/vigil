import { renderToStaticMarkup } from "react-dom/server";
import { describe, expect, it } from "vitest";
import type { EditorReference } from "../editor/fields";
import { buttons } from "../test/markup";
import { textOf } from "../test/render";
import styles from "./routing.module.css";
import {
  EXPLANATION,
  addRule,
  conditionText,
  informedText,
  moveRule,
  newCondition,
  ownerText,
  problemsByPlace,
  removeRule,
  saveRequest,
  toForm,
  type Rule,
  type RuleSet,
} from "./rules";
import { RulesView, type RulesViewProps } from "./RulesView";

const team = (team_key: string, name: string) => ({ team_key, name });

/** The active teams of DD-F-01 as AR-I-50 gives them, by name. */
const REFERENCE: EditorReference = {
  teams: [
    team("customer-care", "Customer Care"),
    team("db-ops", "Database Operations"),
    team("it-apps", "IT Applications"),
    team("it-infra", "IT Infrastructure"),
    team("noc-l1", "NOC L1"),
    team("noc-management", "NOC Management"),
    team("noc-shift-lead", "NOC Shift Lead"),
    team("vas-ops", "VAS Operations"),
    team("vas-service-owners", "VAS Service Owners"),
  ],
  diagnostics: [],
  escalation_levels: [],
  services: [
    { service_key: "svc-balance-check", name: "Balance Check (USSD)" },
  ],
  components: [{ component_key: "srv-db-01", name: "Subscriber DB server" }],
  alert_types: [{ alert_type: "disk_full", display_name: "Disk full" }],
};

function rule(over: Partial<Rule>): Rule {
  return {
    rule_key: "r",
    name: "R",
    conditions: [],
    severity: "P4",
    owner_mode: "hypothesis_component_owner",
    owner_team_key: "noc-l1",
    informed_team_keys: [],
    inform_affected_service_owners: false,
    ...over,
  };
}

/** The seeded rules of DD-F-05 (revision 1). */
const SEEDED: RuleSet = {
  revision: 1,
  saved_by: { kind: "module", user_id: null, display_name: null },
  saved_at: "2026-10-10T09:00:00.000Z",
  rules: [
    rule({
      rule_key: "critical-service",
      name: "Critical service affected",
      conditions: [
        {
          field: "highest_service_criticality",
          operator: "at_least",
          values: ["critical"],
        },
      ],
      severity: "P1",
      inform_affected_service_owners: true,
    }),
    rule({
      rule_key: "high-service",
      name: "High-criticality service affected",
      conditions: [
        {
          field: "highest_service_criticality",
          operator: "at_least",
          values: ["high"],
        },
      ],
      severity: "P2",
      inform_affected_service_owners: true,
    }),
    rule({ rule_key: "default", name: "Default" }),
  ],
};

function render(over: Partial<RulesViewProps> = {}): string {
  return renderToStaticMarkup(
    <RulesView
      data={SEEDED}
      reference={REFERENCE}
      fetching={false}
      failure={null}
      onRefresh={() => {}}
      product="Techfinity"
      canEdit
      form={null}
      onEdit={() => {}}
      onChange={() => {}}
      onSave={() => {}}
      onCancel={() => {}}
      saving={false}
      savedRevision={null}
      problems={new Map()}
      saveFailure={null}
      now={new Date("2026-10-10T12:00:00Z")}
      zone="UTC"
      {...over}
    />,
  );
}

/** The text blocks (p) of each rule card. */
function cards(html: string): string[][] {
  return [
    ...html.matchAll(
      /<section[^>]*data-testid="rule-card"[^>]*>([\s\S]*?)<\/section>/g,
    ),
  ].map((match) =>
    [
      ...match[1].matchAll(
        /<div class="[^"]*first[^"]*">([\s\S]*?)<\/div>|<p\b[^>]*>([\s\S]*?)<\/p>/g,
      ),
    ].map((block) =>
      textOf((block[1] ?? block[2]).replace(/<\/span><span/g, "</span> <span")),
    ),
  );
}

describe("routing rules screen", () => {
  it("DC-S08-02 the explanation and the revision line", () => {
    const html = render();
    expect(textOf(html)).toContain(
      `${EXPLANATION}Revision 1, saved by Techfinity (automatic) at 09:00:00.`,
    );
    expect(EXPLANATION).toBe(
      "Rules are checked from top to bottom. The first rule whose conditions all match sets the severity, owner and informed teams of a new incident. A change applies to incidents assigned after it is saved; incidents already open keep their assignment.",
    );
    const user = render({
      data: {
        ...SEEDED,
        revision: 2,
        saved_by: {
          kind: "user",
          user_id: "u",
          display_name: "Platform Administrator",
        },
        saved_at: "2026-10-09T16:20:00.000Z",
      },
    });
    expect(textOf(user)).toContain(
      "Revision 2, saved by Platform Administrator at 9 Oct 2026, 16:20.",
    );
    expect(textOf(render())).toMatch(/^Routing rulesRefresh/);
  });

  it("DC-S08-03 the card lines of the seeded rules and of each owner and informed form", () => {
    expect(cards(render())).toEqual([
      [
        "1 Critical service affected",
        "When: Highest service criticality is at least Critical",
        "Severity: P1",
        "Owner: owner of the hypothesis component; otherwise NOC L1",
        "Informed: owners of affected services",
      ],
      [
        "2 High-criticality service affected",
        "When: Highest service criticality is at least High",
        "Severity: P2",
        "Owner: owner of the hypothesis component; otherwise NOC L1",
        "Informed: owners of affected services",
      ],
      [
        "3 Default",
        "Always (default rule)",
        "Severity: P4",
        "Owner: owner of the hypothesis component; otherwise NOC L1",
        "Informed: none",
      ],
    ]);
    const fixed = rule({ owner_mode: "fixed_team", owner_team_key: "it-apps" });
    expect(ownerText(fixed, REFERENCE)).toBe("IT Applications");
    expect(ownerText({ ...fixed, owner_team_key: "gone" }, REFERENCE)).toBe(
      "gone",
    );
    const informed = rule({
      informed_team_keys: ["vas-service-owners", "customer-care"],
    });
    expect(informedText(informed, REFERENCE)).toBe(
      "Customer Care, VAS Service Owners",
    );
    expect(
      informedText(
        { ...informed, inform_affected_service_owners: true },
        REFERENCE,
      ),
    ).toBe(
      "Customer Care, VAS Service Owners and the owners of affected services",
    );
    expect(
      informedText(rule({ inform_affected_service_owners: true }), REFERENCE),
    ).toBe("owners of affected services");
    expect(informedText(rule({}), REFERENCE)).toBe("none");
  });

  it("DC-TX-06 the comparison texts of every routing field's value type", () => {
    const text = (field: string, operator: string, values: string[]) =>
      conditionText({ field, operator, values }, REFERENCE);
    expect(text("hypothesis_component", "equals", ["srv-db-01"])).toBe(
      "Hypothesis component is Subscriber DB server (srv-db-01)",
    );
    expect(text("hypothesis_component", "not_in", ["srv-db-01", "x-1"])).toBe(
      "Hypothesis component is not one of Subscriber DB server (srv-db-01), x-1",
    );
    expect(
      text("hypothesis_component_kind", "in", ["server", "database"]),
    ).toBe("Hypothesis component kind is one of Server, Database");
    expect(text("hypothesis_criticality", "at_most", ["medium"])).toBe(
      "Hypothesis criticality is at most Medium",
    );
    expect(text("affected_services", "contains", ["svc-balance-check"])).toBe(
      "Affected services includes Balance Check (USSD) (svc-balance-check)",
    );
    expect(text("affected_service_count", "greater_than", ["1"])).toBe(
      "Number of affected services > 1",
    );
    expect(text("highest_service_criticality", "not_equals", ["low"])).toBe(
      "Highest service criticality is not Low",
    );
    expect(text("alert_count", "greater_or_equal", ["100"])).toBe(
      "Number of alerts ≥ 100",
    );
    expect(text("alert_count", "less_or_equal", ["5"])).toBe(
      "Number of alerts ≤ 5",
    );
    expect(text("alert_types", "not_contains", ["disk_full"])).toBe(
      "Alert types does not include Disk full",
    );
    expect(text("alert_sources", "contains", ["alertmanager"])).toBe(
      "Alert sources includes Alertmanager",
    );
    const two = rule({
      conditions: [
        { field: "alert_count", operator: "equals", values: ["3"] },
        { field: "alert_sources", operator: "contains", values: ["zabbix"] },
      ],
    });
    expect(
      cards(
        render({ data: { ...SEEDED, rules: [two, SEEDED.rules[2]] } }),
      )[0][1],
    ).toBe("When: Number of alerts = 3 and Alert sources includes Zabbix");
  });

  it("DC-S08-04 the form's fields, Add rule, Add condition, Move up, Move down, Remove and the request a save sends", () => {
    const form = toForm(SEEDED.rules);
    const html = render({ form });
    expect(buttons(html).filter((b) => b !== "Remove")).toEqual([
      "Add rule",
      "Save",
      "Cancel",
      "Add condition",
      "Move up",
      "Move down",
      "Add condition",
      "Move up",
      "Move down",
    ]);
    expect(html).not.toContain(">Refresh<");
    expect(html).not.toContain(">Edit rules<");
    const labels = [
      ...html.matchAll(/<(?:label|legend|span)[^>]*fieldLabel[^>]*>([^<]*)</g),
    ].map((m) => m[1]);
    expect(labels.slice(0, 7)).toEqual([
      "Name",
      "Conditions",
      "Severity",
      "Owner",
      "Fallback team",
      "Informed teams",
      "Name",
    ]);
    expect(textOf(html)).toContain(
      "Also inform the owners of affected services",
    );
    const forms = html.split('data-testid="rule-form"');
    expect(forms[3]).toContain("Always (default rule)");
    expect(forms[3]).not.toContain("Add condition");
    expect(forms[3]).not.toContain("Move up");
    expect(forms[1]).toMatch(/<button[^>]*disabled=""[^>]*>Move up</);
    expect(forms[2]).toMatch(/<button[^>]*disabled=""[^>]*>Move down</);
    expect(textOf(forms[1])).toContain("Owner of the hypothesis component");
    expect(html).toContain('maxLength="100"');

    const added = addRule(form);
    expect(added.map((r) => r.name)).toEqual([
      "Critical service affected",
      "High-criticality service affected",
      "New rule",
      "Default",
    ]);
    expect(added[2]).toEqual({
      ruleKey: null,
      name: "New rule",
      conditions: [
        { field: "hypothesis_component", operator: "equals", value: null },
      ],
      severity: "P4",
      ownerMode: "fixed_team",
      ownerTeamKey: "",
      informedTeamKeys: [],
      informOwners: false,
    });
    expect(
      textOf(render({ form: added }).split('data-testid="rule-form"')[3]),
    ).toContain("Team");
    expect(newCondition()).toEqual(added[2].conditions[0]);
    const moved = moveRule(moveRule(added, 2, -1), 1, -1);
    expect(moved.map((r) => r.name)).toEqual([
      "New rule",
      "Critical service affected",
      "High-criticality service affected",
      "Default",
    ]);
    expect(moveRule(moved, 2, 1)).toEqual(moved);
    expect(moveRule(moved, 0, -1)).toEqual(moved);
    expect(removeRule(moved, 1).map((r) => r.name)).toEqual([
      "New rule",
      "High-criticality service affected",
      "Default",
    ]);

    const filled = moved.map((r, index) =>
      index === 0
        ? {
            ...r,
            conditions: [
              {
                field: "alert_count",
                operator: "greater_or_equal",
                value: 100,
              },
              {
                field: "hypothesis_component_kind",
                operator: "in",
                value: ["server"],
              },
              { field: "alert_sources", operator: "contains", value: null },
            ],
            ownerTeamKey: "it-apps",
          }
        : index === 1
          ? { ...r, informedTeamKeys: ["customer-care"] }
          : r,
    );
    expect(saveRequest(1, filled)).toEqual({
      base_revision: 1,
      rules: [
        {
          rule_key: null,
          name: "New rule",
          conditions: [
            {
              field: "alert_count",
              operator: "greater_or_equal",
              values: ["100"],
            },
            {
              field: "hypothesis_component_kind",
              operator: "in",
              values: ["server"],
            },
            { field: "alert_sources", operator: "contains", values: [] },
          ],
          severity: "P4",
          owner_mode: "fixed_team",
          owner_team_key: "it-apps",
          informed_team_keys: [],
          inform_affected_service_owners: false,
        },
        {
          ...SEEDED.rules[0],
          informed_team_keys: ["customer-care"],
        },
        SEEDED.rules[1],
        SEEDED.rules[2],
      ],
    });
    expect(saveRequest(1, toForm(SEEDED.rules))).toEqual({
      base_revision: 1,
      rules: SEEDED.rules,
    });
  });

  it("DC-S08-04 problems under their places", () => {
    const form = addRule(toForm(SEEDED.rules));
    const problems = problemsByPlace({
      problems: [
        "Rule 'New rule': complete or remove the empty condition.",
        "Rule 'New rule': choose a team.",
        "Rule '1': a name is needed.",
        "Rule '2': 'x' is not an active team.",
        "Rule '2': add at least one condition.",
        "The last rule must be the only rule without conditions.",
      ],
      places: [
        { rule: 2, field: "conditions", condition: 0 },
        { rule: 2, field: "owner_team_key", condition: null },
        { rule: 0, field: "name", condition: null },
        { rule: 1, field: "informed_team_keys", condition: null },
        { rule: 1, field: "conditions", condition: null },
        { rule: null, field: null, condition: null },
      ],
    });
    const html = render({
      form,
      problems,
      saveFailure:
        "Could not save. This was changed meanwhile. Reload and try again.",
    });
    const forms = html.split('data-testid="rule-form"');
    const header = textOf(forms[0]);
    expect(header).toContain(
      "SaveCancelThe last rule must be the only rule without conditions.Could not save. This was changed meanwhile. Reload and try again.",
    );
    expect(textOf(forms[1])).toMatch(
      /^>1NameRule '1': a name is needed\.Conditions/,
    );
    expect(textOf(forms[2])).toContain(
      "Add conditionRule '2': add at least one condition.Severity",
    );
    expect(textOf(forms[2])).toContain(
      "VAS Service OwnersRule '2': 'x' is not an active team.Also inform",
    );
    expect(textOf(forms[3])).toContain(
      "RemoveRule 'New rule': complete or remove the empty condition.Add condition",
    );
    expect(textOf(forms[3])).toContain(
      "VAS Service OwnersRule 'New rule': choose a team.Informed teams",
    );
    expect(html.match(new RegExp(styles.problem, "g"))).toHaveLength(7);
  });

  it("DC-S08-01 Edit rules only with manage_routing", () => {
    expect(buttons(render())).toEqual(["Refresh", "Edit rules"]);
    expect(buttons(render({ canEdit: false }))).toEqual(["Refresh"]);
    expect(textOf(render({ savedRevision: 2 }))).toContain(
      "Edit rulesSaved as revision 2.",
    );
    expect(render({ fetching: true })).toMatch(
      /<button[^>]*disabled=""[^>]*>Refresh</,
    );
    expect(textOf(render({ data: undefined, fetching: true }))).toBe(
      "Routing rulesRefreshLoading…",
    );
    expect(textOf(render({ failure: "No connection." }))).toBe(
      "Could not load this page. No connection.Try again",
    );
  });

  it("VD-C-46 the card's parts", () => {
    const html = render();
    const card = html.split('data-testid="rule-card"')[1];
    expect(card).toContain(
      `<div class="${styles.first}"><span class="${styles.position}">1</span><span class="${styles.name}">Critical service affected</span></div>`,
    );
    expect(card).toContain(
      `<span class="${styles.label}">Severity:</span> <span`,
    );
    expect(card).toMatch(/data-severity="P1">P1<\/span>/);
    for (const label of ["When:", "Owner:", "Informed:"]) {
      expect(card).toContain(`<span class="${styles.label}">${label}</span>`);
    }
    const last = html.split('data-testid="rule-card"')[3];
    expect(last).toContain(
      `<p class="${styles.always}">Always (default rule)</p>`,
    );
  });
});
