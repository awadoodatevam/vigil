/// <reference types="node" />
// The validation display (P-45 spec Section 7): the Problems list, the outlines and the messages on the steps.
import { readFileSync } from "node:fs";
import { ReactFlowProvider } from "@xyflow/react";
import { renderToStaticMarkup } from "react-dom/server";
import { expect, it } from "vitest";
import { contentCardData } from "../canvas/graph";
import { StepCard } from "../canvas/StepCard";
import { CONTENT } from "../test/content";
import { elementButtons, REFERENCE, STEP_TYPES } from "../test/editor";
import { textOf } from "../test/render";
import { contentOf } from "./content";
import styles from "./editor.module.css";
import { EditorView } from "./EditorView";
import { problemLines, Problems, stepProblems, violationsOf } from "./Problems";
import type { Violation } from "./queries";
import type { TopBarProps } from "./TopBar";

const noop = () => {};
const content = contentOf(CONTENT as never);

const VIOLATIONS: Violation[] = [
  {
    rule: "condition_branch_connected",
    step_id: "s-severity",
    output: "p1",
    message: "Output 'p1' is not connected.",
  },
  {
    rule: "parameter_valid",
    step_id: "s-approve",
    output: null,
    message: "Expiry: a value is needed",
  },
  {
    rule: "no_unconnected_step",
    step_id: "s-gone",
    output: null,
    message: "This step has no incoming connection.",
  },
  {
    rule: "one_trigger",
    step_id: null,
    output: null,
    message: "A workflow needs exactly one Trigger step.",
  },
  {
    rule: "reachable_from_trigger",
    step_id: "s-approve",
    output: null,
    message: "This step cannot be reached from the Trigger.",
  },
];

const css = (file: string) =>
  readFileSync(new URL(file, import.meta.url), "utf8").replace(
    /\/\*[\s\S]*?\*\//g,
    "",
  );
const collapse = (text: string) => text.replace(/\s+/g, " ").trim();
function body(sheet: string, selector: string): string {
  const rule = [...sheet.matchAll(/([^{}]+)\{([^{}]*)\}/g)].find(
    (m) => collapse(m[1]) === selector,
  );
  expect(rule, selector).toBeDefined();
  return collapse(rule![2]);
}

const card = (stepId: string, problems = stepProblems(VIOLATIONS)) => {
  const step = content.steps.find((s) => s.step_id === stepId)!;
  const problem = problems.get(stepId);
  const data = contentCardData(step, REFERENCE.teams, true);
  return renderToStaticMarkup(
    <ReactFlowProvider>
      <StepCard
        data={
          problem
            ? {
                ...data,
                problem: problem.title,
                problemOutputs: problem.outputs,
              }
            : data
        }
      />
    </ReactFlowProvider>,
  );
};

it("DC-S06-12 the Problems list, its lines and a click that selects the step", () => {
  const lines = problemLines(VIOLATIONS, content);
  expect(lines).toEqual([
    { text: "Severity: Output 'p1' is not connected.", stepId: "s-severity" },
    { text: "DB Ops approval: Expiry: a value is needed", stepId: "s-approve" },
    { text: "This step has no incoming connection.", stepId: null },
    { text: "A workflow needs exactly one Trigger step.", stepId: null },
    {
      text: "DB Ops approval: This step cannot be reached from the Trigger.",
      stepId: "s-approve",
    },
  ]);
  const html = renderToStaticMarkup(<Problems lines={lines} onSelect={noop} />);
  expect(textOf(html)).toBe(
    "Problems (5)" + lines.map((line) => line.text).join(""),
  );
  // A line with a step on the canvas is a button; a click selects its step.
  const selected: string[] = [];
  const buttons = elementButtons(
    Problems({ lines, onSelect: (id) => selected.push(id) }),
  );
  expect(buttons.map((b) => b.text)).toEqual([
    "Severity: Output 'p1' is not connected.",
    "DB Ops approval: Expiry: a value is needed",
    "DB Ops approval: This step cannot be reached from the Trigger.",
  ]);
  buttons[1].onClick();
  buttons[0].onClick();
  expect(selected).toEqual(["s-approve", "s-severity"]);
  // The violations of a refused Publish (AR-I-45's details.violations).
  expect(violationsOf({ violations: VIOLATIONS })).toEqual(VIOLATIONS);
  expect(violationsOf(null)).toEqual([]);
  // The list and the publish refusal under the top bar, before the banner (VD-L-08).
  const bar: TopBarProps = {
    name: "Incident handling",
    activeNumber: 1,
    revision: 3,
    unsaved: false,
    canEdit: true,
    starting: false,
    editFailure: null,
    saving: false,
    savedRevision: null,
    saveFailure: null,
    canUndo: false,
    canRedo: false,
    onEditDraft: noop,
    onSave: noop,
    onUndo: noop,
    onRedo: noop,
    onAutoLayout: noop,
    onZoomIn: noop,
    onZoomOut: noop,
    onFit: noop,
  };
  const view = textOf(
    renderToStaticMarkup(
      <EditorView
        state="ready"
        failure={null}
        onTryAgain={noop}
        bar={bar}
        base={1}
        refused={false}
        typeNames={new Map(STEP_TYPES.map((t) => [t.type, t.display_name]))}
        canvas={null}
        panel={null}
        publishRefusal="The draft has 5 problems. Fix them to publish."
        problems={<Problems lines={lines} onSelect={noop} />}
      />,
    ),
  );
  expect(view).toContain(
    "FitThe draft has 5 problems. Fix them to publish.Problems (5)Severity: ",
  );
  expect(view).toContain(
    "the Trigger.Draft based on version 1. Version 1 stays active until you publish.",
  );
});

it("DC-S06-05 a step with a problem has a red outline and its messages on hover, a named output a red handle", () => {
  const problems = stepProblems(VIOLATIONS);
  expect([...problems.keys()]).toEqual(["s-severity", "s-approve", "s-gone"]);
  expect(problems.get("s-approve")).toEqual({
    title:
      "Expiry: a value is needed\nThis step cannot be reached from the Trigger.",
    outputs: [],
  });
  const approve = card("s-approve");
  expect(approve).toContain('data-problem="true"');
  expect(approve).toContain(
    'title="Expiry: a value is needed\nThis step cannot be reached from the Trigger."',
  );
  expect(approve.match(/data-problem="true"/g)).toHaveLength(1);
  const severity = card("s-severity");
  expect(severity).toContain('title="Output &#x27;p1&#x27; is not connected."');
  expect(
    [
      ...severity.matchAll(/data-handleid="([^"]+)"[^>]*data-problem="true"/g),
    ].map((m) => m[1]),
  ).toEqual(["p1"]);
  // A step without a problem: no outline, no title.
  const trigger = card("s-trigger");
  expect(trigger).not.toContain("data-problem");
  expect(trigger).not.toContain("title=");
});

it("VD-C-36 the Problems list's parts", () => {
  const sheet = css("./editor.module.css");
  expect(body(sheet, ".problems")).toBe(
    "margin-top: var(--vd-space-4); padding: var(--vd-space-3) var(--vd-space-4); background: var(--vd-surface); border: 1px solid var(--vd-red-200); border-radius: var(--vd-radius); box-shadow: var(--vd-shadow-1);",
  );
  expect(body(sheet, ".problemsHeading")).toBe(
    "margin: 0 0 var(--vd-space-2); font-size: var(--vd-size-14); font-weight: 650; color: var(--vd-red-700);",
  );
  expect(body(sheet, ".problemLines")).toContain("gap: var(--vd-space-1);");
  expect(body(sheet, ".problemLine")).toBe(
    "font-size: var(--vd-size-14); line-height: 20px; color: var(--vd-text);",
  );
  expect(body(sheet, "button.problemLine")).toBe(
    "padding: 2px 0; font-family: inherit; text-align: left; background: transparent; border: none; cursor: pointer;",
  );
  expect(
    body(sheet, "button.problemLine:hover, button.problemLine:focus"),
  ).toBe("text-decoration: underline;");
  const html = renderToStaticMarkup(
    <Problems
      lines={[
        { text: "A", stepId: "s-a" },
        { text: "B", stepId: null },
      ]}
      onSelect={noop}
    />,
  );
  expect(html).toContain(
    `<h3 class="${styles.problemsHeading}">Problems (2)</h3>`,
  );
  expect(html).toContain(
    `<button type="button" class="${styles.problemLine}">A</button>`,
  );
  expect(html).toContain(`<span class="${styles.problemLine}">B</span>`);
});

it("VD-C-37 the outlines", () => {
  const sheet = css("../canvas/canvas.module.css");
  expect(body(sheet, '.editing .card[data-problem="true"]')).toBe(
    "box-shadow: 0 0 0 2px var(--vd-red-600);",
  );
  expect(
    body(sheet, '.editing :global(.react-flow__handle)[data-problem="true"]'),
  ).toBe("background: var(--vd-red-600); border-color: var(--vd-red-600);");
  // The selected step keeps its accent outline outside the ring.
  expect(
    body(sheet, ".editing :global(.react-flow__node.selected) > .card"),
  ).toBe("outline: 2px solid var(--vd-accent-500); outline-offset: 1px;");
});
