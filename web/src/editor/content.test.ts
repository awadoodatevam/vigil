import { expect, it } from "vitest";
import { CONTENT } from "../test/content";
import {
  newStep,
  newStepId,
  PALETTE,
  sameContent,
  storedForm,
  usedStepIds,
  type EditorContent,
} from "./content";

const AT = { x: 10.4, y: 20.6 };

it("DC-TX-05 the defaults and default label of each step type", () => {
  const steps = PALETTE.map((type) => newStep(type, `s-${type}`, AT));
  expect(steps.map((step) => [step.type, step.label, step.parameters])).toEqual(
    [
      [
        "trigger",
        "Incident created or reopened",
        { event: "incident_created_or_reopened" },
      ],
      [
        "condition",
        "Condition",
        { branches: [{ label: "branch-1", comparisons: [] }] },
      ],
      ["diagnostic", "Diagnostics", { target: "hypothesis_component" }],
      ["ai_task", "Incident investigation", { task: "SL-T-1" }],
      ["approval", "Approval", { expiry: 900 }],
      ["action", "Run approved action", {}],
      ["recovery_check", "Verify recovery", { max_wait: 300 }],
      [
        "escalation",
        "Escalation",
        { mode: "wait_for_acknowledgement", timer: 600 },
      ],
      ["notification", "Notify", { recipients: ["owner_team"] }],
      ["ticket", "Ticket", { operation: "create" }],
      [
        "wait",
        "Wait",
        {
          mode: "duration",
          duration: 60,
          event: "incident_acknowledged",
          timeout: 600,
        },
      ],
    ],
  );
  expect(
    steps.every((step) => step.position.x === 10 && step.position.y === 21),
  ).toBe(true);
  // Each new step has its own parameters.
  const a = newStep("condition", "s-a", AT);
  const b = newStep("condition", "s-b", AT);
  expect(a.parameters.branches).not.toBe(b.parameters.branches);
});

it("DC-S06-04 a new step id is s- and 8 hex characters and never one of the draft, the active version or a change list", () => {
  const draft: EditorContent = {
    steps: [newStep("action", "s-00000001", AT)],
    connections: [],
  };
  const used = usedStepIds(draft, CONTENT, [
    { change_list: [{ step_id: "s-00000002" }] },
  ]);
  expect(used.has("s-trigger")).toBe(true);
  expect(used.has("s-00000001")).toBe(true);
  expect(used.has("s-00000002")).toBe(true);
  const draws = [1, 2, 0xab];
  const ids: string[] = [];
  const random = (bytes: Uint8Array) => {
    const n = draws.shift()!;
    ids.push(String(n));
    bytes.set([0, 0, 0, n]);
  };
  expect(newStepId(used, random)).toBe("s-000000ab");
  expect(ids).toHaveLength(3);
  for (let k = 0; k < 50; k++) {
    expect(newStepId(used)).toMatch(/^s-[0-9a-f]{8}$/);
  }
});

it("DM-V-05 the content is kept in the stored form", () => {
  const content: EditorContent = {
    steps: [
      {
        step_id: "s-x",
        type: "escalation",
        label: "Escalation",
        position: { x: 1.6, y: -2.2 },
        parameters: { mode: "escalate_now", timer: null },
      },
    ],
    connections: [
      { from_step_id: "s-x", from_output: "next", to_step_id: "s-x" },
    ],
  };
  expect(storedForm(content)).toEqual({
    steps: [
      {
        step_id: "s-x",
        type: "escalation",
        label: "Escalation",
        position: { x: 2, y: -2 },
        parameters: { mode: "escalate_now" },
      },
    ],
    connections: [
      { from_step_id: "s-x", from_output: "next", to_step_id: "s-x" },
    ],
  });
  const approval = newStep("approval", "s-y", AT);
  expect(Object.keys(approval.parameters)).toEqual(["expiry"]);
  expect(sameContent(content, storedForm(content))).toBe(true);
  const reordered = structuredClone(CONTENT);
  reordered.steps[0].parameters = { ...reordered.steps[0].parameters };
  expect(sameContent(CONTENT, reordered)).toBe(true);
  reordered.steps[0].label = "Other";
  expect(sameContent(CONTENT, reordered)).toBe(false);
});
