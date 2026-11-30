import { renderToStaticMarkup } from "react-dom/server";
import { expect, it } from "vitest";
import type { StepType } from "../api/types";
import { CONTENT } from "../test/content";
import { REFERENCE, STEP_TYPES } from "../test/editor";
import { textOf } from "../test/render";
import { deleteSelection } from "./commands";
import { newStep, type ContentStep } from "./content";
import { escalationNote, Panel } from "./Panel";

const noop = () => {};

function panel(step: ContentStep, editable = true): string {
  return renderToStaticMarkup(
    <Panel
      step={step}
      definition={STEP_TYPES.find((t) => t.type === step.type)}
      reference={REFERENCE}
      editable={editable}
      onLabel={noop}
      onParameter={noop}
      onBranches={noop}
      onDelete={noop}
    />,
  );
}

const fresh = (type: StepType, parameters?: Record<string, unknown>) => {
  const step = newStep(type, "s-0000abcd", { x: 0, y: 0 });
  return parameters ? { ...step, parameters } : step;
};

/** The labels, legends and texts of the panel, in order, as one line. */
const texts = (html: string) =>
  [
    ...html.matchAll(
      /<(label|legend|span|p|option|button)\b[^>]*>([^<]*)(?=<)/g,
    ),
  ]
    .map((m) => m[2])
    .filter((t) => t !== "")
    .join("|");

const inputs = (html: string) =>
  [...html.matchAll(/<(input|select)\b([^>]*)>/g)].map((m) =>
    m[1] === "select" ? "select" : (m[2].match(/type="([^"]+)"/)?.[1] ?? ""),
  );

it("SL-WE-04 the panel shows the step type's parameters with their inputs and notes", () => {
  const trigger = panel(fresh("trigger"));
  expect(texts(trigger)).toBe(
    "Label|Event|Incident created or reopened|Delete",
  );
  expect(inputs(trigger)).toEqual(["text"]);
  expect(trigger).toContain('value="Incident created or reopened"');

  const condition = panel(fresh("condition"));
  expect(texts(condition)).toBe(
    "Label|Branches|Branch name|Conditions|Add condition|Move up|Move down|Remove|Add branch|Branches are tested from top to bottom; &#x27;otherwise&#x27; is taken when none matches.|Delete",
  );
  const severity = panel(CONTENT.steps[1]);
  expect(inputs(severity)).toEqual([
    "text",
    "text",
    "select",
    "select",
    "select",
  ]);
  expect(severity).toContain(
    '<option value="severity" selected="">Severity</option>',
  );
  expect(severity).toContain('<option value="equals" selected="">is</option>');
  expect(severity).toContain('<option value="P1" selected="">P1</option>');
  expect(severity).toContain('<option value="at_least">is at least</option>');

  const diagnostic = panel(CONTENT.steps[2]);
  expect(texts(diagnostic)).toBe(
    "Label|Diagnostics|Disk usage|Move up|Move down|Remove|Largest folders|Move up|Move down|Remove|Disk growth|Move up|Move down|Remove|Add|Target|Hypothesis component&#x27;s server|Delete",
  );
  const empty = panel(fresh("diagnostic"));
  expect(texts(empty)).toContain(
    "Diagnostics|Add|Disk growth|Disk usage|Largest folders|Target",
  );

  const ai = panel(fresh("ai_task"));
  expect(texts(ai)).toBe(
    "Label|Task|Incident investigation|Incident summary|Similar-incident search|Delete",
  );
  expect(inputs(ai)).toEqual(["text", "select"]);

  const approval = panel(fresh("approval"));
  expect(textOf(approval)).toBe(
    "LabelEligible teamsDatabase OperationsNOC ManagementNOC L1NOC Shift LeadExpirysThe approver must differ from the approvers of earlier Approval steps in the run.Delete",
  );
  expect(inputs(approval)).toEqual([
    "text",
    "checkbox",
    "checkbox",
    "checkbox",
    "checkbox",
    "number",
  ]);
  expect(approval).toContain('value="900"');

  const action = panel(fresh("action"));
  expect(textOf(action)).toBe(
    "LabelRuns the action proposed for this incident, only after an approval in this run, and checks the conditions again first.Delete",
  );
  const recovery = panel(fresh("recovery_check"));
  expect(textOf(recovery)).toBe(
    "LabelMaximum waitsUses the recovery check linked to the action that ran, or the default recovery check when no action ran.Delete",
  );

  const escalation = panel(fresh("escalation"));
  expect(textOf(escalation)).toBe(
    "LabelModeWait for acknowledgementEscalate nowTimersEscalation levels (routing configuration): level 1: NOC Shift Lead; level 2: NOC ManagementDelete",
  );
  expect(escalationNote(REFERENCE)).toBe(
    "Escalation levels (routing configuration): level 1: NOC Shift Lead; level 2: NOC Management",
  );
  // Timer only for "Wait for acknowledgement"; a hidden value is kept.
  const now = panel(fresh("escalation", { mode: "escalate_now", timer: 600 }));
  expect(textOf(now)).not.toContain("Timer");

  const notification = panel(fresh("notification"));
  expect(textOf(notification)).toBe(
    "LabelRecipientsOwner teamInformed teamsNamed teamsThe message carries a link to the Acknowledge page.Delete",
  );
  const named = panel(CONTENT.steps.find((s) => s.step_id === "s-notify")!);
  expect(textOf(named)).toContain(
    "Named teamsDatabase OperationsNOC ManagementNOC L1NOC Shift Lead",
  );
  expect(named.match(/checked=""/g)).toHaveLength(4);

  const ticket = panel(fresh("ticket"));
  expect(texts(ticket)).toBe("Label|Operation|Create|Resolve|Delete");

  const wait = panel(fresh("wait"));
  expect(textOf(wait)).toBe(
    "LabelModeFor a durationUntil an eventDurationsDelete",
  );
  const until = panel(
    fresh("wait", {
      mode: "until_event",
      duration: 60,
      event: "incident_acknowledged",
      timeout: 600,
    }),
  );
  expect(textOf(until)).toBe(
    "LabelModeFor a durationUntil an eventEventIncident acknowledgedTimeoutsDelete",
  );
});

it("DC-S06-08 every input is read-only in Viewing mode", () => {
  for (const step of [...CONTENT.steps, fresh("wait"), fresh("condition")]) {
    const html = panel(step, false);
    const controls = [...html.matchAll(/<(input|select)\b([^>]*)>/g)];
    expect(controls.length, step.step_id).toBeGreaterThan(0);
    for (const control of controls) {
      expect(control[2], step.step_id).toContain('disabled=""');
    }
    expect(html, step.step_id).not.toContain("<button");
  }
});

it("DC-S06-07 the panel's Delete deletes the step and its connections", () => {
  const html = panel(CONTENT.steps.find((s) => s.step_id === "s-approve")!);
  expect(html.match(/<button[^>]*>Delete<\/button>/g)).toHaveLength(1);
  const after = deleteSelection(CONTENT, new Set(["s-approve"]), new Set());
  expect(after.steps.some((s) => s.step_id === "s-approve")).toBe(false);
  expect(
    after.connections.filter(
      (c) => c.from_step_id === "s-approve" || c.to_step_id === "s-approve",
    ),
  ).toEqual([]);
  expect(after.connections).toHaveLength(CONTENT.connections.length - 5);
});
