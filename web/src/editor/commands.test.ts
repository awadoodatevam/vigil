import { expect, it } from "vitest";
import { CONTENT } from "../test/content";
import {
  addStep,
  connect,
  deleteSelection,
  moveSteps,
  setBranches,
  setLabel,
  setParameter,
  STACK_SIZE,
  type ChangeKind,
} from "./commands";
import { newStep, type EditorContent } from "./content";
import {
  changed,
  hasUnsavedChanges,
  opened,
  redone,
  saved,
  undone,
} from "./session";

const START = opened("d-1", 1, structuredClone(CONTENT));

const CHANGES: [ChangeKind, (c: EditorContent) => EditorContent][] = [
  [
    "add_step",
    (c) => addStep(c, newStep("approval", "s-0000abcd", { x: 5, y: 6 })),
  ],
  [
    "delete_selection",
    (c) =>
      deleteSelection(c, new Set(["s-action"]), new Set(["s-trigger--next"])),
  ],
  [
    "move",
    (c) =>
      moveSteps(
        c,
        new Map([
          ["s-trigger", { x: 10.2, y: 20.7 }],
          ["s-severity", { x: 300, y: 300 }],
        ]),
      ),
  ],
  [
    "connect",
    (c) =>
      connect(c, {
        from_step_id: "s-resolve",
        from_output: "done",
        to_step_id: "s-escalate",
      }).content,
  ],
  [
    "replace_connection",
    (c) =>
      connect(c, {
        from_step_id: "s-approve",
        from_output: "approved",
        to_step_id: "s-escalate",
      }).content,
  ],
  ["label", (c) => setLabel(c, "s-wait-ack", "Wait")],
  ["parameter", (c) => setParameter(c, "s-wait-ack", "timer", 120)],
  [
    "auto_layout",
    (c) =>
      moveSteps(
        c,
        new Map(c.steps.map((step, k) => [step.step_id, { x: k * 260, y: 0 }])),
      ),
  ],
];

it("SL-WE-05 each kind of change is one undo step and redo restores it", () => {
  for (const [kind, change] of CHANGES) {
    const after = changed(START, kind, change(START.content));
    expect(after.stack.done, kind).toHaveLength(1);
    expect(after.stack.done[0].kind).toBe(kind);
    expect(hasUnsavedChanges(after), kind).toBe(true);
    const back = undone(after);
    expect(back.content, kind).toEqual(CONTENT);
    expect(hasUnsavedChanges(back), kind).toBe(false);
    expect(back.stack.undone).toHaveLength(1);
    const again = redone(back);
    expect(again.content, kind).toEqual(after.content);
  }
  // Deleting a step deletes its connections.
  const deleted = deleteSelection(CONTENT, new Set(["s-action"]), new Set());
  expect(
    deleted.connections.some(
      (c) => c.from_step_id === "s-action" || c.to_step_id === "s-action",
    ),
  ).toBe(false);
  // Moves are whole numbers.
  const moved = changed(START, "move", CHANGES[2][1](START.content));
  expect(moved.content.steps[0].position).toEqual({ x: 10, y: 21 });
  // A new change after an Undo drops the changes that could be redone.
  const two = changed(
    changed(START, "label", setLabel(START.content, "s-trigger", "A")),
    "label",
    setLabel(setLabel(START.content, "s-trigger", "A"), "s-trigger", "B"),
  );
  const back = undone(two);
  const other = changed(
    back,
    "label",
    setLabel(back.content, "s-trigger", "C"),
  );
  expect(other.stack.undone).toHaveLength(0);
  expect(redone(other)).toBe(other);
  // No change: no command.
  expect(changed(START, "move", moveSteps(START.content, new Map()))).toBe(
    START,
  );
  // Renaming a branch moves its connection; removing it removes the connection.
  const renamed = setBranches(CONTENT, "s-severity", [{ label: "critical" }], {
    from: "p1",
    to: "critical",
  });
  expect(renamed.connections).toContainEqual({
    from_step_id: "s-severity",
    from_output: "critical",
    to_step_id: "s-diagnose",
  });
  const removed = setBranches(CONTENT, "s-severity", []);
  expect(
    removed.connections.filter((c) => c.from_step_id === "s-severity"),
  ).toEqual([
    {
      from_step_id: "s-severity",
      from_output: "otherwise",
      to_step_id: "s-summarise-2",
    },
  ]);
});

it("AR-W-05 the stack keeps the latest 100 changes and 50 can be undone", () => {
  let session = START;
  for (let k = 1; k <= 120; k++) {
    session = changed(
      session,
      "label",
      setLabel(session.content, "s-trigger", `Label ${k}`),
    );
  }
  expect(STACK_SIZE).toBe(100);
  expect(session.stack.done).toHaveLength(100);
  for (let k = 0; k < 50; k++) {
    session = undone(session);
  }
  expect(session.content.steps[0].label).toBe("Label 70");
  for (let k = 0; k < 50; k++) {
    session = undone(session);
  }
  expect(session.content.steps[0].label).toBe("Label 20");
  expect(undone(session)).toBe(session);
  for (let k = 0; k < 100; k++) {
    session = redone(session);
  }
  expect(session.content.steps[0].label).toBe("Label 120");
});

it("DC-S06-09 saving keeps the undo history", () => {
  const after = changed(
    START,
    "parameter",
    setParameter(START.content, "s-wait-ack", "timer", 120),
  );
  const stored = saved(after, 2, after.content);
  expect(stored.revision).toBe(2);
  expect(stored.stack).toBe(after.stack);
  expect(hasUnsavedChanges(stored)).toBe(false);
  const back = undone(stored);
  expect(
    back.content.steps.find((s) => s.step_id === "s-wait-ack")!.parameters
      .timer,
  ).toBe(600);
  expect(hasUnsavedChanges(back)).toBe(true);
  expect(hasUnsavedChanges(redone(back))).toBe(false);
});

it("DC-S06-06 connecting from an output with a connection replaces it as one change", () => {
  const result = connect(START.content, {
    from_step_id: "s-approve",
    from_output: "approved",
    to_step_id: "s-0000abcd",
  });
  expect(result.kind).toBe("replace_connection");
  const from = result.content.connections.filter(
    (c) => c.from_step_id === "s-approve" && c.from_output === "approved",
  );
  expect(from).toEqual([
    {
      from_step_id: "s-approve",
      from_output: "approved",
      to_step_id: "s-0000abcd",
    },
  ]);
  expect(result.content.connections).toHaveLength(CONTENT.connections.length);
  const session = changed(START, result.kind, result.content);
  expect(session.stack.done).toHaveLength(1);
  expect(undone(session).content).toEqual(CONTENT);
  const fresh = connect(START.content, {
    from_step_id: "s-resolve",
    from_output: "done",
    to_step_id: "s-resolve",
  });
  expect(fresh.kind).toBe("connect");
  expect(fresh.content.connections).toHaveLength(
    CONTENT.connections.length + 1,
  );
});
