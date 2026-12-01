import { expect, it } from "vitest";
import { at, investigation } from "../test/fixtures";
import { render, texts } from "../test/render";
import { renderToStaticMarkup } from "react-dom/server";
import { ApiFailure } from "../api/client";
import { ConfirmDialog } from "../dialog/ConfirmDialog";
import { buttons } from "../test/markup";
import { textOf } from "../test/render";
import {
  InvestigationContent,
  usagePath,
  type RerunControl,
} from "./Investigation";
import { rerunInterval } from "./queries";
import { rerunFailure, rerunQuestion, rerunShown } from "./WorkspacePage";

const lines = (over: Parameters<typeof investigation>[0] = {}) =>
  texts(render(<InvestigationContent section={investigation(over)} />), "p");
const result = investigation().result!;

it("DC-S03-09 the result lines in order", () => {
  expect(lines()).toEqual([
    "AI analysis",
    "Likely cause: Archive catch-up filled /data on the Subscriber DB server.",
    "Hypothesis: Confirms",
    "Evidence used:",
    "/data is 100% full (15.9 of 15.9 GiB used, 0.1 GiB free)",
    "Still uncertain: Whether the database is read-only.",
    "Runbooks given: RB-API-01, RB-DB-01, RB-USSD-01",
    "Runbooks cited: RB-DB-01, RB-USSD-01",
    "Provider: Claude — claude-sonnet-5-5",
    "10:01:30 · From the workflow",
    "Summary (AI): Subscriber DB /data is full.",
  ]);
});

it("DC-S03-09 the unavailable warning, no result, a re-run, no verdict, the summary sources and No summary yet.", () => {
  expect(
    lines({
      ai_status: "unavailable",
      ai_unavailable_reason: "no_provider_reachable",
      ai_status_changed_at: at("10:01:20"),
      result: null,
      summary: { text: "Template summary.", source: "template" },
    }),
  ).toEqual([
    "AI analysis",
    "AI investigation unavailable — no allowed AI provider was reachable. 10:01:20",
    "Summary (template): Template summary.",
  ]);
  expect(lines({ ai_status: "not_run", result: null, summary: null })).toEqual([
    "AI analysis",
    "No AI investigation yet.",
    "No summary yet.",
  ]);
  const rerun = lines({
    result: {
      ...result,
      origin: "rerun",
      requested_by: { user_id: "u", display_name: "Admin (Demo)" },
      verdict: null,
      likely_cause: null,
      uncertainty: null,
      runbooks_supplied: [],
      runbooks_cited: [],
      provider_kind: null,
      model_name: "qwen3",
    },
  });
  expect(rerun).toEqual([
    "AI analysis",
    "Likely cause: ",
    "Evidence used:",
    "/data is 100% full (15.9 of 15.9 GiB used, 0.1 GiB free)",
    "Still uncertain: ",
    "Runbooks given: none",
    "Runbooks cited: none",
    "Provider: qwen3",
    "10:01:30 · Re-run by Admin (Demo)",
    "Summary (AI): Subscriber DB /data is full.",
  ]);
  expect(lines({ result: { ...result, verdict: "disputes" } })).toContain(
    "Hypothesis: Disputes",
  );
});

const RERUN: RerunControl = {
  shown: true,
  requesting: false,
  failure: null,
  onRerun: () => {},
  onOpenUsage: () => {},
};

const withRerun = (
  over: Parameters<typeof investigation>[0] = {},
  control: Partial<RerunControl> = {},
) =>
  render(
    <InvestigationContent
      section={investigation(over)}
      rerun={{ ...RERUN, ...control }}
    />,
  );

it("DC-S03-09 the re-run control only with rerun_ai_investigation and an open, resolved or closed incident; Re-running… while rerun_running; the link with the request group", () => {
  const html = withRerun();
  expect(buttons(html)).toEqual(["Re-run AI investigation"]);
  expect(html).toContain(
    `href="/ai?request_group_id=${investigation().ai_last_request_group_id}"`,
  );
  expect(textOf(html)).toMatch(
    /Summary \(AI\): Subscriber DB \/data is full\.Re-run AI investigationAI usage of the latest investigation$/,
  );
  expect(buttons(withRerun({ rerun_running: true }))).toEqual(["Re-running…"]);
  expect(withRerun({ rerun_running: true })).toMatch(
    /disabled=""[^>]*>Re-running…/,
  );
  expect(buttons(withRerun({}, { requesting: true }))).toEqual(["Re-running…"]);
  expect(buttons(withRerun({}, { shown: false }))).toEqual([]);
  expect(textOf(withRerun({}, { shown: false }))).toContain(
    "AI usage of the latest investigation",
  );
  expect(
    textOf(withRerun({ ai_last_request_group_id: null }, { shown: false })),
  ).not.toContain("AI usage of the latest investigation");
  expect(textOf(withRerun({ ai_last_request_group_id: null }))).not.toContain(
    "AI usage of the latest investigation",
  );
  expect(
    textOf(
      withRerun({}, { failure: "You do not have permission to do this." }),
    ),
  ).toContain("You do not have permission to do this.");
  expect(rerunShown(["view", "rerun_ai_investigation"], "open")).toBe(true);
  expect(rerunShown(["view", "rerun_ai_investigation"], "resolved")).toBe(true);
  expect(rerunShown(["view", "rerun_ai_investigation"], "closed")).toBe(true);
  expect(rerunShown(["view"], "open")).toBe(false);
  expect(rerunShown(undefined, "open")).toBe(false);
  expect(usagePath("g 1")).toBe("/ai?request_group_id=g%201");
  expect(rerunInterval(investigation({ rerun_running: true }))).toBe(3000);
  expect(rerunInterval(investigation())).toBe(false);
  expect(
    rerunFailure(
      new ApiFailure(422, "refused", "This incident is forming.", {
        refusal: "not_rerunnable",
      }),
    ),
  ).toBe("This incident is forming.");
  expect(rerunFailure(new ApiFailure(403, "forbidden", "x"))).toBe(
    "You do not have permission to do this.",
  );
  expect(rerunFailure(new ApiFailure(0, null, "No connection."))).toBe(
    "Could not re-run AI investigation. No connection.",
  );
});

it("DC-U-11 the re-run confirmation's text and buttons", () => {
  expect(rerunQuestion(2)).toBe(
    "Re-run the AI investigation of INC-0002? This calls the AI providers of the current AI settings.",
  );
  const html = renderToStaticMarkup(
    <ConfirmDialog
      question={rerunQuestion(2)}
      confirmLabel="Re-run"
      tone="primary"
      open={false}
      onConfirm={() => {}}
      onCancel={() => {}}
    />,
  );
  expect(buttons(html)).toEqual(["Cancel", "Re-run"]);
});
