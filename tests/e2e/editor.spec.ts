// The suite editor (P-37 spec Sections 6.9 and 7): the workflow editor DC-S06 for viewing and editing, run by
// deploy/local.sh e2e editor, never in the run without a suite. It starts with a reset through the demo control panel
// (as control.spec.ts), so the tenant is at version 1 with no draft, then signs in as admin (and presenter where named).
import { mkdirSync, readFileSync } from "node:fs";
import {
  expect,
  test,
  type Browser,
  type Locator,
  type Page,
} from "@playwright/test";
import { SCREENS, screenshot, signIn } from "./helpers";

const CONTROL =
  process.env.VIGIL_CONTROL_URL ?? "http://control.vigil.test:8090";
const TAG = { tag: "@editor" };
const ACCENT = "rgb(47, 111, 237)";
const PALETTE = [
  "Trigger",
  "Condition",
  "Diagnostic",
  "AI task",
  "Approval",
  "Action",
  "Recovery check",
  "Escalation",
  "Notification",
  "Ticket",
  "Wait",
];
const BANNER =
  "Draft based on version 1. Version 1 stays active until you publish.";

interface Step {
  step_id: string;
  type: string;
  label: string;
  position: { x: number; y: number };
  parameters: Record<string, unknown>;
}
interface Connection {
  from_step_id: string;
  from_output: string;
  to_step_id: string;
}
interface Content {
  steps: Step[];
  connections: Connection[];
}
interface WorkflowAnswer {
  name: string;
  active_version: { number: number; content: Content };
  draft: {
    id: string;
    revision: number;
    base_version_number: number;
    content: Content;
  } | null;
}
type Point = { x: number; y: number };

test.describe.configure({ mode: "serial", timeout: 300_000 });

let page: Page;
/** Version 1 as AR-I-40 answered it before the suite changed anything. */
let version1: Content;
/** The step id of "DB Ops second approval". */
let secondApproval = "";

/** Resets through the demo control panel as control.spec.ts does (DC-S12-02). */
async function reset(browser: Browser): Promise<void> {
  const control = await browser.newPage({ baseURL: CONTROL });
  await control.goto("/");
  await control.getByLabel("Username").fill("operator");
  await control
    .getByLabel("Password")
    .fill(readFileSync("/run/secrets/vigil/control-password", "utf8"));
  await control.getByRole("button", { name: "Sign in" }).click();
  await expect(control.locator("#panel")).toBeVisible();
  await control
    .locator("#buttons")
    .getByRole("button", { name: "Reset", exact: true })
    .click();
  await control
    .locator("dialog#confirm")
    .getByRole("button", { name: "Reset" })
    .click();
  await expect(control.locator("#status")).toHaveText(/^Resetting… /, {
    timeout: 10_000,
  });
  await expect(control.locator("#status")).toHaveText(
    /^Reset completed in \d+ s$/,
    { timeout: 120_000 },
  );
  await control.close();
}

async function workflowAnswer(): Promise<WorkflowAnswer> {
  const answer = await page.request.get("/api/v1/workflow");
  expect(answer.status()).toBe(200);
  return (await answer.json()) as WorkflowAnswer;
}

const canvas = () => page.getByTestId("editor-canvas");
const palette = () => page.getByTestId("palette");
const panel = () => page.getByTestId("parameter-panel");
const topBar = () => page.getByTestId("top-bar");
const node = (id: string) => page.locator(`.react-flow__node[data-id="${id}"]`);
const handle = (id: string, output: string) =>
  node(id).locator(`.react-flow__handle[data-handleid="${output}"]`);
const edge = (id: string) => page.locator(`.react-flow__edge[data-id="${id}"]`);
const button = (name: string) =>
  page.getByRole("button", { name, exact: true });

async function nodeIds(): Promise<string[]> {
  return page
    .locator(".react-flow__node")
    .evaluateAll((nodes) => nodes.map((n) => n.getAttribute("data-id") ?? ""));
}

/** The canvas viewport: translate and zoom. */
async function viewport(): Promise<{ x: number; y: number; zoom: number }> {
  const transform = await page
    .locator(".react-flow__viewport")
    .evaluate((el) => getComputedStyle(el).transform);
  const m = transform.match(/matrix\(([^)]+)\)/);
  const [a, , , , e, f] = m![1].split(",").map(Number);
  return { x: e, y: f, zoom: Math.round(a * 100) / 100 };
}

/** The screen point of a flow point. */
async function screenOf(x: number, y: number): Promise<Point> {
  const box = (await page.locator(".react-flow").boundingBox())!;
  const v = await viewport();
  return { x: box.x + v.x + x * v.zoom, y: box.y + v.y + y * v.zoom };
}

async function centre(locator: Locator): Promise<Point> {
  const box = (await locator.boundingBox())!;
  return { x: box.x + box.width / 2, y: box.y + box.height / 2 };
}

/** Drags from an output handle to a step's input handle (DC-S06-06). */
async function connectSteps(from: string, output: string, to: string) {
  const start = await centre(handle(from, output));
  const end = await centre(handle(to, "in"));
  await page.mouse.move(start.x, start.y);
  await page.mouse.down();
  await page.mouse.move((start.x + end.x) / 2, (start.y + end.y) / 2, {
    steps: 5,
  });
  await page.mouse.move(end.x, end.y, { steps: 5 });
  await page.mouse.up();
  await expect
    .poll(() =>
      page.locator(`.react-flow__edge[data-id="${from}--${output}"]`).count(),
    )
    .toBe(1);
}

/** The middle of a connection on screen. */
async function edgePoint(id: string): Promise<Point> {
  return edge(id)
    .locator("path.react-flow__edge-path")
    .evaluate((path: SVGPathElement) => {
      const point = path.getPointAtLength(path.getTotalLength() / 2);
      const m = path.getScreenCTM()!;
      return {
        x: point.x * m.a + point.y * m.c + m.e,
        y: point.x * m.b + point.y * m.d + m.f,
      };
    });
}

async function selectEdge(id: string) {
  const point = await edgePoint(id);
  await page.mouse.click(point.x, point.y);
  await expect(edge(id)).toHaveClass(/selected/);
}

/** Clicks a step's card near its top left corner (its label). */
async function selectStep(id: string, modifiers: "Shift"[] = []) {
  await node(id)
    .locator("[data-step-id]")
    .click({ modifiers, position: { x: 12, y: 6 } });
}

async function dragStep(id: string, dx: number, dy: number) {
  const box = (await node(id).boundingBox())!;
  const x = box.x + 12;
  const y = box.y + 6;
  await page.mouse.move(x, y);
  await page.mouse.down();
  await page.mouse.move(x + dx / 2, y + dy / 2, { steps: 5 });
  await page.mouse.move(x + dx, y + dy, { steps: 5 });
  await page.mouse.up();
}

/** Drags a palette item onto the canvas at a screen point (HTML drag and drop). */
async function dropAt(name: string, point: Point): Promise<string> {
  const before = await nodeIds();
  const box = (await canvas().boundingBox())!;
  await palette()
    .getByText(name, { exact: true })
    .dragTo(canvas(), {
      targetPosition: { x: point.x - box.x, y: point.y - box.y },
    });
  await expect(page.locator(".react-flow__node")).toHaveCount(
    before.length + 1,
  );
  const added = (await nodeIds()).filter((id) => !before.includes(id));
  expect(added).toHaveLength(1);
  return added[0];
}

/** A point of the canvas where the empty pane is (no card, no connection), searched from the bottom left. */
async function emptyPoint(): Promise<Point> {
  const box = (await canvas().boundingBox())!;
  const point = await page.evaluate((b) => {
    const pane = (x: number, y: number) =>
      document.elementFromPoint(x, y)?.classList.contains("react-flow__pane") ??
      false;
    for (let y = b.y + b.height - 30; y > b.y + 30; y -= 20) {
      for (let x = b.x + 30; x < b.x + b.width - 30; x += 20) {
        if (
          pane(x, y) &&
          pane(x - 25, y) &&
          pane(x + 25, y) &&
          pane(x, y - 25) &&
          pane(x, y + 25)
        ) {
          return { x, y };
        }
      }
    }
    return null;
  }, box);
  expect(point).not.toBeNull();
  return point!;
}

/** Zooms with the mouse wheel at a screen point, `steps` steps of 10 % (negative: out). */
async function wheelAt(point: Point, steps: number) {
  await page.mouse.move(point.x, point.y);
  for (let k = 0; k < Math.abs(steps); k++) {
    await page.mouse.wheel(0, steps > 0 ? -100 : 100);
    await page.waitForTimeout(50);
  }
}

/** Drags the empty canvas by (dx, dy). */
async function pan(dx: number, dy: number) {
  const from = await emptyPoint();
  await page.mouse.move(from.x, from.y);
  await page.mouse.down();
  await page.mouse.move(from.x + dx / 2, from.y + dy / 2, { steps: 4 });
  await page.mouse.move(from.x + dx, from.y + dy, { steps: 4 });
  await page.mouse.up();
}

async function fit() {
  await button("Fit").click();
  await page.waitForTimeout(500);
}

/** Opens the editor fresh (accepting the browser's leave warning) in Editing mode. */
async function openEditor(): Promise<void> {
  await page.goto("/workflow");
  await expect(topBar()).toBeVisible();
  await expect(topBar().getByRole("button").first()).toBeVisible();
  if (await button("Edit draft").isVisible()) {
    await button("Edit draft").click();
  }
  await expect(page.getByText(BANNER)).toBeVisible();
  await expect(page.locator(".react-flow__node").first()).toBeVisible();
  await page.waitForTimeout(300);
}

async function setField(label: string, value: string) {
  const input = panel().getByLabel(label, { exact: true });
  await input.fill(value);
  await input.press("Enter");
}

async function noHorizontalScroll(): Promise<void> {
  const widths = await page.evaluate(() => ({
    scroll: document.documentElement.scrollWidth,
    client: document.documentElement.clientWidth,
  }));
  expect(widths.scroll).toBeLessThanOrEqual(widths.client);
}

test.beforeAll(async ({ browser }) => {
  await reset(browser);
  page = await browser.newPage({ viewport: { width: 1280, height: 720 } });
  page.on("dialog", (dialog) => void dialog.accept());
  await signIn(page, "admin");
  const answer = await workflowAnswer();
  expect(answer.draft).toBeNull();
  version1 = answer.active_version.content;
});

test.afterAll(async () => {
  await page?.close();
});

test(
  "SL-A2-06 SB-D02 step 1 in the editor and the saved draft",
  TAG,
  async () => {
    // Workflow from the navigation; Viewing mode on version 1.
    await page
      .getByRole("banner")
      .getByRole("link", { name: "Workflow" })
      .click();
    await expect(page).toHaveURL(/\/workflow$/);
    await expect(page.getByRole("heading", { level: 1 })).toHaveText(
      "Workflow",
    );
    await expect(page).toHaveTitle("Workflow — Techfinity");
    await expect(topBar().getByRole("heading")).toHaveText(
      "Workflow: Incident handling",
    );
    await expect(topBar()).toContainText("Active: version 1");
    await expect(page.locator(".react-flow__node")).toHaveCount(
      version1.steps.length,
    );
    await expect(palette()).toHaveCount(0);
    await screenshot(page, "editor-viewing");

    // "Edit draft" starts the draft from version 1.
    await button("Edit draft").click();
    await expect(page.getByText(BANNER)).toBeVisible();
    await expect(topBar()).toContainText("Draft revision 1");
    await expect(palette()).toBeVisible();

    // Pan the approval area to the middle and zoom in on it with the wheel, then drag Approval from the palette
    // between "DB Ops approval" and "Run approved fix".
    await fit();
    const middle = await centre(canvas());
    const area = await screenOf(2300, 250);
    await pan(middle.x - area.x, middle.y - area.y);
    await wheelAt(middle, 6);
    await expect
      .poll(async () => (await viewport()).zoom)
      .toBeGreaterThanOrEqual(0.6);
    secondApproval = await dropAt("Approval", await screenOf(2090, 300));
    expect(secondApproval).toMatch(/^s-[0-9a-f]{8}$/);
    await expect(topBar()).toContainText("Unsaved changes");

    // Connect it: approved → Run approved fix; rejected and expired → Escalate with evidence; DB Ops approval's
    // approved now leads to the new step (replacing its connection).
    await connectSteps(secondApproval, "approved", "s-action");
    await connectSteps(secondApproval, "rejected", "s-escalate");
    await connectSteps(secondApproval, "expired", "s-escalate");
    await connectSteps("s-approve", "approved", secondApproval);
    await expect(page.locator(".react-flow__edge")).toHaveCount(
      version1.connections.length + 3,
    );

    // Eligible teams Database Operations, Expiry 900, Label "DB Ops second approval".
    await selectStep(secondApproval);
    await expect(panel()).toBeVisible();
    await panel()
      .getByRole("group", { name: "Eligible teams" })
      .getByLabel("Database Operations")
      .check();
    await setField("Expiry", "900");
    await setField("Label", "DB Ops second approval");
    await expect(node(secondApproval)).toContainText("DB Ops second approval");
    await expect(node(secondApproval)).toContainText(
      "Eligible: Database Operations; expires after 900 s",
    );
    await screenshot(page, "editor-editing-panel");

    // Zoom in, pan to the approval area, "Fit".
    const before = await viewport();
    await button("Zoom in").click();
    await expect
      .poll(async () => (await viewport()).zoom)
      .toBeGreaterThan(before.zoom);
    await page.waitForTimeout(300);
    const zoomed = await viewport();
    await pan(-120, -40);
    expect((await viewport()).x).not.toBe(zoomed.x);
    await fit();
    expect((await viewport()).zoom).toBeLessThan(0.5);

    // Select the new step and move it, then "Auto layout".
    await selectStep(secondApproval);
    const start = (await node(secondApproval).boundingBox())!;
    await dragStep(secondApproval, 30, 40);
    await expect
      .poll(async () => (await node(secondApproval).boundingBox())!.y)
      .toBeGreaterThan(start.y + 10);
    const moved = (await node(secondApproval).boundingBox())!;
    await button("Auto layout").click();
    await expect
      .poll(async () => (await node(secondApproval).boundingBox())!.y, {
        timeout: 10_000,
      })
      .not.toBe(moved.y);

    // Delete a connection by mistake, then Undo, Redo and Undo again.
    await fit();
    await selectEdge("s-wait-ack--next");
    await page.keyboard.press("Delete");
    await expect(edge("s-wait-ack--next")).toHaveCount(0);
    await button("Undo").click();
    await expect(edge("s-wait-ack--next")).toHaveCount(1);
    await button("Redo").click();
    await expect(edge("s-wait-ack--next")).toHaveCount(0);
    await button("Undo").click();
    await expect(edge("s-wait-ack--next")).toHaveCount(1);

    // "Wait for acknowledgement": Timer 600 → 120.
    await selectStep("s-wait-ack");
    await expect(panel().getByLabel("Timer")).toHaveValue("600");
    await setField("Timer", "120");
    await expect(node("s-wait-ack")).toContainText(
      "Escalates every 120 s until acknowledged",
    );

    // "Save draft".
    await button("Save draft").click();
    await expect(topBar()).toContainText("Draft saved (revision 2).");
    await expect(topBar()).toContainText("Draft revision 2");
    await expect(topBar()).not.toContainText("Unsaved changes");

    // The saved draft equals version 1 with draft_changes_for_version_2 (step id and positions aside).
    const answer = await workflowAnswer();
    expect(answer.active_version.number).toBe(1);
    expect(answer.draft?.revision).toBe(2);
    expect(answer.draft?.base_version_number).toBe(1);
    const expected = structuredClone(version1);
    expected.steps.push({
      step_id: secondApproval,
      type: "approval",
      label: "DB Ops second approval",
      position: { x: 0, y: 0 },
      parameters: { eligible_teams: ["db-ops"], expiry: 900 },
    });
    expected.connections = expected.connections.filter(
      (c) => !(c.from_step_id === "s-approve" && c.from_output === "approved"),
    );
    expected.connections.push(
      {
        from_step_id: "s-approve",
        from_output: "approved",
        to_step_id: secondApproval,
      },
      {
        from_step_id: secondApproval,
        from_output: "approved",
        to_step_id: "s-action",
      },
      {
        from_step_id: secondApproval,
        from_output: "rejected",
        to_step_id: "s-escalate",
      },
      {
        from_step_id: secondApproval,
        from_output: "expired",
        to_step_id: "s-escalate",
      },
    );
    expected.steps.find((s) => s.step_id === "s-wait-ack")!.parameters.timer =
      120;
    const withoutPositions = (content: Content) =>
      content.steps.map((s) => ({
        step_id: s.step_id,
        type: s.type,
        label: s.label,
        parameters: s.parameters,
      }));
    const sorted = (content: Content) =>
      content.connections
        .map((c) => `${c.from_step_id}/${c.from_output}/${c.to_step_id}`)
        .sort();
    expect(withoutPositions(answer.draft!.content)).toEqual(
      withoutPositions(expected),
    );
    expect(sorted(answer.draft!.content)).toEqual(sorted(expected));
    expect(answer.active_version.content).toEqual(version1);
  },
);

test(
  "SL-WE-07 the saved draft leaves the active version unchanged",
  TAG,
  async () => {
    const answer = await workflowAnswer();
    expect(answer.active_version.number).toBe(1);
    expect(answer.active_version.content).toEqual(version1);
    expect(answer.draft?.revision).toBe(2);
    const versions = await page.request.get("/api/v1/workflow/versions");
    const list = (await versions.json()).versions as { number: number }[];
    expect(list.map((v) => v.number)).toEqual([1]);
  },
);

test("PM-M24-04 the editor saves through vigil-workflows", TAG, async () => {
  await openEditor();
  await selectStep("s-ticket");
  await setField("Label", "Create the Jira ticket");
  const request = page.waitForRequest(
    (r) => r.url().endsWith("/api/v1/workflow/draft") && r.method() === "PUT",
  );
  const response = page.waitForResponse(
    (r) =>
      r.url().endsWith("/api/v1/workflow/draft") &&
      r.request().method() === "PUT",
  );
  await button("Save draft").click();
  const sent = await request;
  const body = sent.postDataJSON() as { revision: number; content: Content };
  expect(body.revision).toBe(2);
  expect(body.content.steps.find((s) => s.step_id === "s-ticket")?.label).toBe(
    "Create the Jira ticket",
  );
  expect(sent.headers()["x-vigil-csrf"]).toBeTruthy();
  const answered = await response;
  expect(answered.status()).toBe(200);
  expect(await answered.json()).toEqual({ revision: 3 });
  await expect(topBar()).toContainText("Draft saved (revision 3).");
  // The label back, as SB-D02's draft.
  await setField("Label", "Create Jira ticket");
  await button("Save draft").click();
  await expect(topBar()).toContainText("Draft saved (revision 4).");
});

test(
  "SL-WE-01 the palette lists the eleven step types and a drop adds a step",
  TAG,
  async () => {
    await openEditor();
    await expect(palette().locator("[data-step-type]")).toHaveText(PALETTE);
    await fit();
    const id = await dropAt("Wait", await emptyPoint());
    await expect(node(id)).toContainText("Wait");
    await expect(node(id)).toContainText("Wait 60 s");
    await expect(node(id).locator(".react-flow__handle")).toHaveCount(3);
    const trigger = await dropAt("Trigger", await emptyPoint());
    await expect(node(trigger).locator(".react-flow__handle")).toHaveCount(1);
    await expect(node(trigger)).toContainText(
      "On incident created or reopened",
    );
  },
);

test(
  "SL-WE-02 a Condition has one output per branch and otherwise",
  TAG,
  async () => {
    await openEditor();
    await fit();
    const id = await dropAt("Condition", await emptyPoint());
    await expect(node(id)).toContainText("1 branch and otherwise");
    await selectStep(id);
    await panel().getByRole("button", { name: "Add branch" }).click();
    await expect(node(id)).toContainText("2 branches and otherwise");
    const outputs = await node(id)
      .locator(".react-flow__handle.source")
      .evaluateAll((h) => h.map((e) => e.getAttribute("data-handleid")));
    expect(outputs).toEqual(["branch-1", "branch-2", "otherwise"]);
    await expect(node(id)).toContainText("branch-1branch-2otherwise");
    await wheelAt(await centre(node(id)), 4);
    await screenshot(page, "editor-branches");
    // Close the panel (a click on the empty canvas) and connect branch-2 to a new step.
    const empty = await emptyPoint();
    await page.mouse.click(empty.x, empty.y);
    await expect(panel()).toHaveCount(0);
    const ticket = await dropAt("Ticket", await emptyPoint());
    await connectSteps(id, "branch-2", ticket);
  },
);

test(
  "SL-WE-03 select several steps, move them together and delete",
  TAG,
  async () => {
    await openEditor();
    await fit();
    await selectStep("s-resolve-2");
    await selectStep("s-recover-2", ["Shift"]);
    await expect(node("s-resolve-2")).toHaveClass(/selected/);
    await expect(node("s-recover-2")).toHaveClass(/selected/);
    await expect(panel()).toHaveCount(0);
    const a = (await node("s-resolve-2").boundingBox())!;
    const b = (await node("s-recover-2").boundingBox())!;
    await dragStep("s-resolve-2", 40, 30);
    const a2 = (await node("s-resolve-2").boundingBox())!;
    const b2 = (await node("s-recover-2").boundingBox())!;
    expect(a2.y - a.y).toBeGreaterThan(10);
    expect(Math.abs(a2.x - a.x - (b2.x - b.x))).toBeLessThan(2);
    expect(Math.abs(a2.y - a.y - (b2.y - b.y))).toBeLessThan(2);
    await page.keyboard.press("Delete");
    await expect(node("s-resolve-2")).toHaveCount(0);
    await expect(node("s-recover-2")).toHaveCount(0);
    await expect(edge("s-notify-2--sent")).toHaveCount(0);
    await expect(edge("s-recover-2--recovered")).toHaveCount(0);
    await button("Undo").click();
    await expect(node("s-resolve-2")).toHaveCount(1);
    await expect(edge("s-notify-2--sent")).toHaveCount(1);
  },
);

test(
  "SL-WE-04 a refused value shows its message and is not applied",
  TAG,
  async () => {
    await openEditor();
    await selectStep("s-approve");
    await setField("Expiry", "10");
    await expect(panel()).toContainText("Expiry: must be from 60 to 86,400");
    await expect(panel().getByLabel("Expiry")).toHaveValue("10");
    await expect(node("s-approve")).toContainText("expires after 900 s");
    await setField("Expiry", "");
    await expect(panel()).toContainText("Expiry: a value is needed");
    await setField("Label", "");
    await expect(panel()).toContainText("Label: must be 1 to 60 characters.");
    await expect(node("s-approve")).toContainText("DB Ops approval");
    await expect(topBar()).not.toContainText("Unsaved changes");
    await selectStep("s-severity");
    await setField("Branch name", "p 1");
    await expect(panel()).toContainText(
      "Branch name: must be 1 to 64 letters, digits, '.', '_' or '-'.",
    );
    await setField("Branch name", "otherwise");
    await expect(panel()).toContainText(
      "Branches: branch names must be different and must not be 'otherwise'",
    );
    await expect(node("s-severity")).toContainText("p1otherwise");
    await expect(topBar()).not.toContainText("Unsaved changes");
  },
);

test("SL-WE-05 50 changes undone and redone", TAG, async () => {
  await openEditor();
  await expect(button("Undo")).toBeDisabled();
  await selectStep("s-trigger");
  for (let k = 1; k <= 50; k++) {
    await setField("Label", `Label ${k}`);
  }
  await expect(node("s-trigger")).toContainText("Label 50");
  for (let k = 0; k < 50; k++) {
    await button("Undo").click();
  }
  await expect(node("s-trigger")).toContainText("Incident created or reopened");
  await expect(button("Undo")).toBeDisabled();
  await expect(topBar()).not.toContainText("Unsaved changes");
  for (let k = 0; k < 50; k++) {
    await button("Redo").click();
  }
  await expect(node("s-trigger")).toContainText("Label 50");
  await expect(button("Redo")).toBeDisabled();
  const empty = await emptyPoint();
  await page.mouse.click(empty.x, empty.y);
  await page.keyboard.press("Control+z");
  await expect(node("s-trigger")).toContainText("Label 49");
  await page.keyboard.press("Control+Shift+z");
  await expect(node("s-trigger")).toContainText("Label 50");
});

test("SL-WE-06 zoom, pan, Fit and Auto layout", TAG, async () => {
  await openEditor();
  await fit();
  const fitted = await viewport();
  await button("Zoom in").click();
  await expect
    .poll(async () => (await viewport()).zoom)
    .toBe(Math.min(2, (Math.floor(fitted.zoom * 10 + 1e-6) + 1) / 10));
  await page.waitForTimeout(300);
  const zoomed = await viewport();
  await wheelAt(await centre(canvas()), 1);
  await expect
    .poll(async () => (await viewport()).zoom)
    .toBe(Math.round((zoomed.zoom + 0.1) * 100) / 100);
  const before = await viewport();
  await pan(100, -50);
  const panned = await viewport();
  expect(Math.round(panned.x - before.x)).toBe(100);
  expect(Math.round(panned.y - before.y)).toBe(-50);
  await fit();
  expect((await viewport()).zoom).toBe(fitted.zoom);
  // The saved draft is laid out already: move a step away, then "Auto layout" puts it back as one change.
  const laid = (await node("s-severity").boundingBox())!;
  await dragStep("s-severity", 0, 60);
  await expect(topBar()).toContainText("Unsaved changes");
  await button("Auto layout").click();
  await expect(topBar()).not.toContainText("Unsaved changes", {
    timeout: 10_000,
  });
  const back = (await node("s-severity").boundingBox())!;
  expect(Math.abs(back.y - laid.y)).toBeLessThan(1);
  await button("Undo").click();
  await expect(topBar()).toContainText("Unsaved changes");
  await button("Redo").click();
  for (const [from, to] of [
    ["s-trigger", "s-severity"],
    ["s-severity", "s-diagnose"],
    ["s-approve", secondApproval],
    [secondApproval, "s-action"],
  ]) {
    const a = (await node(from).boundingBox())!;
    const b = (await node(to).boundingBox())!;
    expect(b.x, `${from} -> ${to}`).toBeGreaterThan(a.x);
  }
});

test("DC-S06-10 the zoom is held between 25 % and 200 %", TAG, async () => {
  await openEditor();
  for (let k = 0; k < 25; k++) {
    await button("Zoom in").click();
  }
  await expect.poll(async () => (await viewport()).zoom).toBe(2);
  await wheelAt(await centre(canvas()), 2);
  expect((await viewport()).zoom).toBe(2);
  for (let k = 0; k < 25; k++) {
    await button("Zoom out").click();
  }
  await expect.poll(async () => (await viewport()).zoom).toBe(0.25);
  await wheelAt(await centre(canvas()), -3);
  expect((await viewport()).zoom).toBe(0.25);
});

test(
  "DC-S06-05 the cards show label, type, summary and output handles",
  TAG,
  async () => {
    await openEditor();
    await expect(node("s-approve").locator("[data-step-id]")).toHaveText(
      "DB Ops approvalApprovalEligible: Database Operations; expires after 900 sapprovedrejectedexpired",
    );
    const handles = await node("s-approve")
      .locator(".react-flow__handle")
      .evaluateAll((h) => h.map((e) => e.getAttribute("data-handleid")));
    expect(handles).toEqual(["in", "approved", "rejected", "expired"]);
    await expect(node("s-trigger").locator(".react-flow__handle")).toHaveCount(
      1,
    );
    await expect(node("s-severity").locator("[data-step-id]")).toHaveText(
      "SeverityCondition1 branch and otherwisep1otherwise",
    );
    await expect(node("s-notify").locator("[data-step-id]")).toContainText(
      "To Owner team, Informed teams, NOC L1",
    );
  },
);

test(
  "AR-W-03 the editing canvas and the run band share their cards",
  TAG,
  async () => {
    await openEditor();
    const card = node("s-approve").locator("[data-step-id]");
    await expect(card).toHaveAttribute("data-state", "none");
    await expect(node("s-approve")).toHaveClass(/react-flow__node-approval/);
    await expect(card).toHaveCSS("width", "180px");
    await expect(card).toHaveCSS("border-top-width", "1px");
    await expect(card).toHaveCSS("border-top-left-radius", "6px");
    await expect(handle("s-approve", "approved")).toHaveClass(/connectable/);
    await expect(handle("s-approve", "in")).toHaveClass(/connectable/);
  },
);

test(
  "DC-S06-09 the leave warning: Stay keeps the screen, Leave goes",
  TAG,
  async () => {
    await openEditor();
    await selectStep("s-trigger");
    await setField("Label", "Changed");
    await expect(topBar()).toContainText("Unsaved changes");
    const nav = page
      .getByRole("banner")
      .getByRole("link", { name: "Incidents" });
    await nav.click();
    const dialog = page.locator("dialog[open]");
    await expect(dialog).toContainText(
      "You have unsaved changes. Leave without saving?",
    );
    await expect(dialog.getByRole("button")).toHaveText(["Stay", "Leave"]);
    mkdirSync(SCREENS, { recursive: true });
    await page.screenshot({ path: `${SCREENS}/editor-leave-dialog.png` });
    await dialog.getByRole("button", { name: "Stay" }).click();
    await expect(dialog).toHaveCount(0);
    await expect(page).toHaveURL(/\/workflow$/);
    await expect(topBar()).toContainText("Unsaved changes");
    // Escape stays too.
    await nav.click();
    await expect(dialog).toBeVisible();
    await page.keyboard.press("Escape");
    await expect(dialog).toHaveCount(0);
    await expect(page).toHaveURL(/\/workflow$/);
    // Reloading the tab: the browser's own warning.
    const warnings: string[] = [];
    const onDialog = (d: { type: () => string }) => warnings.push(d.type());
    page.on("dialog", onDialog);
    await page.reload();
    page.off("dialog", onDialog);
    expect(warnings).toEqual(["beforeunload"]);
    await expect(topBar()).toBeVisible();
    await expect(topBar()).not.toContainText("Unsaved changes");
    await selectStep("s-trigger");
    await setField("Label", "Changed");
    await nav.click();
    await page
      .locator("dialog[open]")
      .getByRole("button", { name: "Leave" })
      .click();
    await expect(page).toHaveURL(/\/incidents$/);
    // Without unsaved changes nothing asks.
    await page.goto("/workflow");
    await expect(topBar()).toBeVisible();
    await nav.click();
    await expect(page).toHaveURL(/\/incidents$/);
  },
);

test("DC-S06-02 presenter sees Viewing mode only", TAG, async ({ browser }) => {
  const viewer = await browser.newPage({
    viewport: { width: 1280, height: 720 },
  });
  await signIn(viewer, "presenter");
  await viewer.goto("/workflow");
  await expect(viewer.getByTestId("top-bar")).toContainText(
    "Workflow: Incident handlingActive: version 1",
  );
  await expect(viewer.getByTestId("top-bar").getByRole("button")).toHaveText([
    "+",
    "−",
    "Fit",
  ]);
  await expect(viewer.getByTestId("palette")).toHaveCount(0);
  await expect(viewer.getByText(BANNER)).toHaveCount(0);
  await expect(viewer.locator(".react-flow__node")).toHaveCount(
    version1.steps.length,
  );
  await viewer
    .locator('.react-flow__node[data-id="s-approve"] [data-step-id]')
    .click({ position: { x: 12, y: 6 } });
  const viewPanel = viewer.getByTestId("parameter-panel");
  await expect(viewPanel).toBeVisible();
  for (const input of await viewPanel.locator("input, select").all()) {
    await expect(input).toBeDisabled();
  }
  await expect(viewPanel.getByRole("button")).toHaveCount(0);
  await expect(
    viewer.locator(
      '.react-flow__node[data-id="s-approve"] .react-flow__handle.connectable',
    ),
  ).toHaveCount(0);
  await viewer.close();
});

test("SL-A4-06 the editor screen", TAG, async () => {
  await openEditor();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Workflow");
  await expect(topBar()).toBeVisible();
  await expect(palette()).toBeVisible();
  await expect(canvas()).toBeVisible();
  await selectStep("s-wait-ack");
  await expect(panel()).toBeVisible();
  await expect(panel()).toContainText(
    "Escalation levels (routing configuration): level 1: NOC Shift Lead; level 2: NOC Management",
  );
});

test(
  "VD-S-10 the editor at 1280 × 720 without horizontal scrolling",
  TAG,
  async () => {
    await openEditor();
    await noHorizontalScroll();
    await selectStep("s-severity");
    await expect(panel()).toBeVisible();
    await noHorizontalScroll();
    await screenshot(page, "editor-condition-panel");
  },
);

test("VD-L-07 the editor's columns", TAG, async () => {
  await openEditor();
  await selectStep("s-approve");
  const p = (await palette().boundingBox())!;
  const c = (await canvas().boundingBox())!;
  const q = (await panel().boundingBox())!;
  expect(p.width).toBe(168);
  expect(q.width).toBe(320);
  expect(Math.round(c.width)).toBe(712);
  expect(Math.round(c.x - (p.x + p.width))).toBe(16);
  expect(Math.round(q.x - (c.x + c.width))).toBe(16);
  expect(Math.round(c.height)).toBe(490);
  const top = (await topBar().boundingBox())!;
  const banner = (await page.getByText(BANNER).boundingBox())!;
  expect(Math.round(banner.y - (top.y + top.height))).toBe(16);
  expect(Math.round(c.y - (banner.y + banner.height))).toBe(16);
});

test("VD-C-32 the selected step and connection", TAG, async () => {
  await openEditor();
  await fit();
  await selectEdge("s-wait-ack--next");
  const path = edge("s-wait-ack--next").locator("path.react-flow__edge-path");
  await expect(path).toHaveCSS("stroke", ACCENT);
  await expect(path).toHaveCSS("stroke-width", "2px");
  await expect(
    edge("s-similar--done").locator("path.react-flow__edge-path"),
  ).toHaveCSS("stroke-width", "1.5px");
  await selectStep("s-approve");
  await expect(edge("s-wait-ack--next")).not.toHaveClass(/selected/);
  const card = node("s-approve").locator("[data-step-id]");
  await expect(card).toHaveCSS("outline-color", ACCENT);
  await expect(card).toHaveCSS("outline-width", "2px");
  await expect(card).toHaveCSS("outline-offset", "1px");
});

test("VD-R-01 the editor's texts", TAG, async () => {
  await openEditor();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Workflow");
  await expect(palette().locator("[data-step-type]")).toHaveText(PALETTE);
  await expect(topBar().getByRole("button")).toHaveText([
    "Save draft",
    "Undo",
    "Redo",
    "Auto layout",
    "+",
    "−",
    "Fit",
  ]);
  await expect(page.getByText(BANNER)).toBeVisible();
  await selectStep("s-notify");
  await expect(panel()).toHaveText(
    /^LabelRecipientsOwner teamInformed teamsNamed teamsNamed teams.*The message carries a link to the Acknowledge page\.Delete$/,
  );
});

test("VD-R-05 the editor's text pairs", TAG, async () => {
  await openEditor();
  // "Draft saved (revision {r})." and "Unsaved changes" shown together.
  await selectStep("s-wait-ack");
  await setField("Label", "Wait for acknowledgement!");
  await button("Save draft").click();
  await expect(topBar()).toContainText("Draft saved");
  await setField("Label", "Wait for acknowledgement");
  await expect(topBar()).toContainText("Unsaved changes");
  const pairs = await page.evaluate(() => {
    const parse = (c: string) =>
      c
        .match(/\d+(\.\d+)?/g)!
        .slice(0, 3)
        .map(Number);
    const lum = (c: string) => {
      const [r, g, b] = parse(c).map((v) => {
        const s = v / 255;
        return s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4;
      });
      return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    };
    const background = (el: Element): string => {
      for (let e: Element | null = el; e; e = e.parentElement) {
        const bg = getComputedStyle(e).backgroundColor;
        if (bg !== "rgba(0, 0, 0, 0)" && bg !== "transparent") {
          return bg;
        }
      }
      return "rgb(255, 255, 255)";
    };
    const ratio = (el: Element) => {
      const a = lum(getComputedStyle(el).color);
      const b = lum(background(el));
      return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    };
    const texts = [
      ...document.querySelectorAll(
        "[data-testid=top-bar] *, [data-testid=palette] *, [data-testid=parameter-panel] *, main > p, main h1",
      ),
    ].filter(
      (el) =>
        [...el.childNodes].some(
          (n) => n.nodeType === Node.TEXT_NODE && n.textContent!.trim() !== "",
        ) &&
        !(el as HTMLButtonElement).disabled &&
        !el.closest("label:has(input:disabled)"),
    );
    return texts.map((el) => ({
      text: el.textContent!.slice(0, 40),
      ratio: ratio(el),
    }));
  });
  expect(pairs.length).toBeGreaterThan(10);
  for (const pair of pairs) {
    expect(pair.ratio, pair.text).toBeGreaterThanOrEqual(4.5);
  }
  await button("Save draft").click();
  await expect(topBar()).not.toContainText("Unsaved changes");
});

test("VD-R-10 nothing scrolls sideways at 1280 px", TAG, async () => {
  await page.goto("/workflow");
  await expect(topBar()).toBeVisible();
  await noHorizontalScroll();
  await selectStep("s-severity");
  await noHorizontalScroll();
  await selectStep("s-notify");
  await noHorizontalScroll();
});
