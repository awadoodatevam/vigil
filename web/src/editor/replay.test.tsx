/// <reference types="node" />
// The test replay dialog and panel (P-45 spec Section 7).
import { readFileSync } from "node:fs";
import { QueryClient } from "@tanstack/react-query";
import { renderToStaticMarkup } from "react-dom/server";
import { expect, it } from "vitest";
import badges from "../badges/badges.module.css";
import { liveHandlers, topicQueries } from "../live/useLiveTopics";
import tags from "../tags/tags.module.css";
import { replayResult } from "../test/editor";
import { buttons } from "../test/markup";
import { textOf } from "../test/render";
import styles from "./editor.module.css";
import { editorTopics, testReplayQuery } from "./queries";
import {
  candidateText,
  firstSubject,
  NO_INCIDENT,
  ReplayDialog,
  type ReplayDialogProps,
} from "./ReplayDialog";
import {
  FOOTER,
  offsetText,
  ReplayPanel,
  replayHeading,
  replayState,
  routingLine,
} from "./ReplayPanel";

const noop = () => {};

const INCIDENTS = [
  {
    incident_id: "00000000-0000-4000-8000-000000000003",
    number: 3,
    title: "Report export job: Report export job failed — 1 service affected",
  },
  {
    incident_id: "00000000-0000-4000-8000-000000000002",
    number: 2,
    title: "Subscriber DB server: Disk full — 3 services affected",
  },
];

function dialog(over: Partial<ReplayDialogProps> = {}): string {
  return renderToStaticMarkup(
    <ReplayDialog
      state="ready"
      failure={null}
      onTryAgain={noop}
      incidents={INCIDENTS}
      draft={{ revision: 2, unsaved: false }}
      versions={[3, 2, 1]}
      active={3}
      starting={false}
      startFailure={null}
      onStart={noop}
      onCancel={noop}
      {...over}
    />,
  );
}

const options = (html: string, id: string) => {
  const select = html.match(
    new RegExp(`<select id="${id}"[^>]*>([\\s\\S]*?)</select>`),
  );
  return select === null
    ? []
    : [...select[1].matchAll(/<option([^>]*)>([^<]*)<\/option>/g)].map(
        (m) =>
          `${textOf(m[2])}${m[1].includes("disabled") ? " (disabled)" : ""}${m[1].includes("selected") ? " (chosen)" : ""}`,
      );
};

const panel = (result = replayResult(), state: "ready" | "loading" = "ready") =>
  renderToStaticMarkup(
    <ReplayPanel
      id={result.test_replay_id}
      state={state}
      failure={null}
      onTryAgain={noop}
      result={state === "ready" ? result : null}
      onClose={noop}
    />,
  );

/** The texts of each path line's cells. */
const lines = (html: string) =>
  [
    ...html.matchAll(
      new RegExp(`<li class="${styles.replayLine}">([\\s\\S]*?)</li>`, "g"),
    ),
  ].map((m) =>
    [...m[1].matchAll(/<span\b[^>]*>([^<]*)<\/span>|<span><\/span>/g)].map(
      (cell) => textOf(cell[1] ?? ""),
    ),
  );

const TEST_TAG = `<span class="${tags.tag}" data-kind="test">Test</span>`;

it("DC-S06-13 the dialog's incidents, workflows and the disabled draft", () => {
  const html = dialog();
  expect(textOf(html)).toMatch(/^IncidentINC-0003 Report export job/);
  expect(options(html, "replay-incident")).toEqual([
    "INC-0003 Report export job: Report export job failed — 1 service affected (chosen)",
    "INC-0002 Subscriber DB server: Disk full — 3 services affected",
  ]);
  expect(options(html, "replay-workflow")).toEqual([
    "Current draft (revision 2) (chosen)",
    "Version 3",
    "Version 2",
    "Version 1",
  ]);
  expect(buttons(html)).toEqual(["Cancel", "Start"]);
  expect(html).not.toMatch(/<button[^>]*disabled[^>]*>Start/);
  expect(candidateText(INCIDENTS[1])).toBe(
    "INC-0002 Subscriber DB server: Disk full — 3 services affected",
  );
  // With unsaved changes the draft cannot be chosen: the active version is chosen and the hint shown.
  const unsaved = dialog({ draft: { revision: 2, unsaved: true } });
  expect(options(unsaved, "replay-workflow")).toEqual([
    "Current draft (revision 2) (disabled)",
    "Version 3 (chosen)",
    "Version 2",
    "Version 1",
  ]);
  expect(textOf(unsaved)).toContain("Version 1Save the draft first.Cancel");
  expect(firstSubject({ revision: 2, unsaved: true }, 3)).toEqual({
    kind: "version",
    number: 3,
  });
  expect(firstSubject({ revision: 2, unsaved: false }, 3)).toEqual({
    kind: "draft",
    revision: 2,
  });
  // Without an open draft: the versions only, the active one chosen.
  expect(
    options(dialog({ draft: null, active: 2 }), "replay-workflow"),
  ).toEqual(["Version 3", "Version 2 (chosen)", "Version 1"]);
  // No incident can be replayed: the text in place of the select and "Start" disabled.
  const empty = dialog({ incidents: [] });
  expect(textOf(empty)).toMatch(new RegExp(`^Incident${NO_INCIDENT}Workflow`));
  expect(NO_INCIDENT).toBe("No incident can be replayed yet.");
  expect(empty).toMatch(/<button[^>]*disabled=""[^>]*>Start<\/button>/);
  // The refusal and the action-failed line under the buttons.
  expect(
    textOf(dialog({ startFailure: "Could not start. No connection." })),
  ).toMatch(/CancelStartCould not start\. No connection\.$/);
  expect(textOf(dialog({ state: "loading" }))).toBe("Loading…CancelStart");
});

it("DC-S06-13 the panel's heading, states, routing line, lines and footer", () => {
  const html = panel();
  expect(textOf(html)).toMatch(
    /^TestTest replay of INC-0002 on draft revision 2CompletedClose/,
  );
  expect(replayHeading(replayResult())).toBe(
    "Test replay of INC-0002 on draft revision 2",
  );
  expect(
    replayHeading(
      replayResult({
        subject_kind: "version",
        version_number: 1,
        draft_revision: null,
      }),
    ),
  ).toBe("Test replay of INC-0002 on version 1");
  expect(replayState(replayResult({ state: "running" }))).toBe("Running");
  expect(routingLine(replayResult())).toBe(
    "Routing (dry run, rules revision 1): P1, owner Database Operations, informed VAS Service Owners",
  );
  // Informed teams in AR-I-49's order; none as 'none'; no dry run, no line.
  const routing = replayResult().routing!;
  expect(
    routingLine(
      replayResult({
        routing: {
          ...routing,
          informed_teams: [
            { team_key: "vas-service-owners", name: "VAS Service Owners" },
            { team_key: "customer-care", name: "Customer Care" },
          ],
        },
      }),
    ),
  ).toBe(
    "Routing (dry run, rules revision 1): P1, owner Database Operations, informed VAS Service Owners, Customer Care",
  );
  expect(
    routingLine(replayResult({ routing: { ...routing, informed_teams: [] } })),
  ).toMatch(/informed none$/);
  expect(routingLine(replayResult({ routing: null }))).toBeNull();
  expect(lines(html)).toEqual([
    [
      "Test",
      "1",
      "Incident created or reopened",
      "Trigger",
      "next",
      "+0:00",
      "",
    ],
    [
      "Test",
      "7",
      "Notify teams",
      "Notification",
      "sent",
      "+0:00",
      "Simulated: would notify Database Operations, NOC L1, VAS Service Owners.",
    ],
    [
      "Test",
      "8",
      "Wait for acknowledgement",
      "Escalation",
      "next",
      "+0:00",
      "Simulated escalation to level 1: NOC Shift Lead (not acknowledged within 120 s). Acknowledged at +3:20.",
    ],
    [
      "Test",
      "10",
      "DB Ops approval",
      "Approval",
      "approved",
      "+3:25",
      "Simulated approval. Eligible: Database Operations.",
    ],
    [
      "Test",
      "11",
      "DB Ops second approval",
      "Approval",
      "approved",
      "+3:25",
      "Simulated approval. Eligible: Database Operations. The approver must differ from the approvers of earlier Approval steps.",
    ],
  ]);
  expect(offsetText(605)).toBe("+10:05");
  expect(offsetText(59)).toBe("+0:59");
  expect(textOf(html)).toMatch(new RegExp(`${FOOTER}$`));
  expect(FOOTER).toBe(
    "Test only. No ticket, message, AI call or command was made.",
  );
  // The output as a stage chip.
  expect(html).toContain(`<span class="${badges.stage}">approved</span>`);
  // Loading in the card's body.
  expect(textOf(panel(replayResult(), "loading"))).toBe("TestCloseLoading…");
});

it("DC-U-10 Test on the panel and on every line", () => {
  const html = panel();
  expect(html.split(TEST_TAG)).toHaveLength(1 + 1 + 5);
  expect(html.indexOf(TEST_TAG)).toBeLessThan(html.indexOf("<h2"));
  for (const line of lines(html)) {
    expect(line[0]).toBe("Test");
  }
});

it("DM-E49-R1 every result and line is labelled Test", () => {
  for (const result of [
    replayResult(),
    replayResult({ state: "running", path: replayResult().path.slice(0, 2) }),
    replayResult({
      state: "failed",
      failure_reason: "The draft has 2 problems.",
      routing: null,
      path: [],
    }),
    replayResult({ subject_kind: "version", version_number: 2 }),
  ]) {
    const html = panel(result);
    expect(html.startsWith(`<section class="${styles.replay}"`)).toBe(true);
    expect(html.split(TEST_TAG)).toHaveLength(1 + 1 + result.path.length);
  }
});

it("DC-TX-09 the notes as answered", () => {
  const notes = lines(panel()).map((line) => line[6]);
  expect(notes).toEqual(replayResult().path.map((line) => line.note ?? ""));
  // A line without a note shows none.
  expect(notes[0]).toBe("");
});

it("DC-TX-11 Failed with the failure reason", () => {
  for (const reason of [
    "The draft has 1 problem.",
    "This incident cannot be replayed: it has no workflow run.",
    "This incident cannot be replayed while it is forming or merged.",
    "The test run failed: step 'Run approved fix' did not answer after 3 attempts.",
    "The test run stopped after 1,000 steps.",
  ]) {
    const result = replayResult({
      state: "failed",
      failure_reason: reason,
      routing: null,
      path: [],
    });
    expect(replayState(result)).toBe(`Failed: ${reason}`);
    const html = panel(result);
    expect(html).toContain(
      `<span class="${styles.replayState}" data-state="failed">Failed: ${reason.replace(/'/g, "&#x27;")}</span>`,
    );
    expect(textOf(html)).toBe(
      `TestTest replay of INC-0002 on draft revision 2Failed: ${reason}Close${FOOTER}`,
    );
  }
});

it("AR-I-04 the panel subscribes to test-replay:{id} and re-reads on a notice", () => {
  const id = replayResult().test_replay_id;
  expect(editorTopics(null)).toEqual(["workflow"]);
  expect(editorTopics(id)).toEqual(["workflow", `test-replay:${id}`]);
  expect(topicQueries(`test-replay:${id}`)).toEqual([["test-replay", id]]);
  expect(testReplayQuery(id).queryKey).toEqual(["test-replay", id]);
  const client = new QueryClient();
  client.setQueryData(["test-replay", id], replayResult({ state: "running" }));
  client.setQueryData(["test-replay", "other"], replayResult());
  client.setQueryData(["workflow"], {});
  liveHandlers(client, editorTopics(id), noop).invalidate(`test-replay:${id}`);
  const invalidated = client
    .getQueryCache()
    .findAll()
    .filter((query) => query.state.isInvalidated)
    .map((query) => query.queryKey);
  expect(invalidated).toEqual([["test-replay", id]]);
});

it("VD-C-39 the panel's parts", () => {
  const sheet = readFileSync(
    new URL("./editor.module.css", import.meta.url),
    "utf8",
  ).replace(/\/\*[\s\S]*?\*\//g, "");
  const collapse = (text: string) => text.replace(/\s+/g, " ").trim();
  const body = (selector: string) => {
    const rule = [...sheet.matchAll(/([^{}]+)\{([^{}]*)\}/g)].find(
      (m) => collapse(m[1]) === selector,
    );
    expect(rule, selector).toBeDefined();
    return collapse(rule![2]);
  };
  expect(body(".replay")).toBe(
    "margin-top: var(--vd-space-4); padding: var(--vd-space-4) var(--vd-space-5); background: var(--vd-surface); border: 1px solid var(--vd-border); border-radius: var(--vd-radius); box-shadow: var(--vd-shadow-1);",
  );
  expect(body(".replayHeader")).toContain(
    "gap: var(--vd-space-2) var(--vd-space-3);",
  );
  // One grid for all the lines; each line a subgrid row (v1.7).
  expect(body(".replayLines")).toBe(
    "display: grid; grid-template-columns: auto 32px minmax(140px, 1.2fr) minmax(100px, 0.8fr) auto 56px minmax(200px, 2fr); column-gap: 10px; margin: var(--vd-space-3) 0 0; padding: 0; list-style: none;",
  );
  expect(body(".replayLine")).toBe(
    "display: grid; grid-template-columns: subgrid; grid-column: 1 / -1; align-items: start; padding: var(--vd-space-2) 0;",
  );
  expect(body(".replayLine + .replayLine")).toBe(
    "border-top: 1px solid var(--vd-border-2);",
  );
  expect(body('.replayState[data-state="running"]')).toBe(
    "color: var(--vd-accent-700);",
  );
  expect(body('.replayState[data-state="completed"]')).toBe(
    "color: var(--vd-green-700);",
  );
  expect(body('.replayState[data-state="failed"]')).toBe(
    "color: var(--vd-red-700);",
  );
  expect(body(".routing")).toBe(
    "margin: 10px 0 0; font-size: var(--vd-size-14); color: var(--vd-text);",
  );
  expect(body(".footer")).toBe(
    "margin: var(--vd-space-3) 0 0; padding-top: var(--vd-space-3); font-size: var(--vd-size-13); color: var(--vd-text-2); border-top: 1px solid var(--vd-border-2);",
  );
  expect(body(".replayClose")).toBe("margin-left: auto;");
  // "Close" is a small secondary button pushed right.
  expect(panel()).toContain(
    `<button type="button" class="${styles.small} ${styles.replayClose}">Close</button>`,
  );
});
