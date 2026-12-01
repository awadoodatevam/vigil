import { renderToStaticMarkup } from "react-dom/server";
import { describe, expect, it } from "vitest";
import { ApiFailure } from "../api/client";
import type { AiSettings, AiUsageRecords, AiUsageSummary } from "../api/types";
import { buttons } from "../test/markup";
import { textOf, texts } from "../test/render";
import { SAVED_FOR_MS, failedSave } from "./AiSettingsPage";
import {
  AiSettingsView,
  IDLE_SAVE,
  type AiSettingsViewProps,
} from "./AiSettingsView";
import styles from "./ai.module.css";
import { recordsParams } from "./queries";
import {
  allowedText,
  checksOf,
  moved,
  offered,
  orderRequest,
  removed,
  routingRequest,
} from "./texts";

const ALL = ["claude", "local-embed", "local-llm", "openai", "openai-embed"];

const SETTINGS: AiSettings = {
  providers: [
    {
      provider_key: "claude",
      provider_kind: "claude",
      model_name: "claude-sonnet-5-5",
      location: "external",
      active: true,
    },
    {
      provider_key: "local-embed",
      provider_kind: "local_embedding",
      model_name: "embeddinggemma",
      location: "in_house",
      active: true,
    },
    {
      provider_key: "local-llm",
      provider_kind: "local_model",
      model_name: "gemma4:12b",
      location: "in_house",
      active: true,
    },
    {
      provider_key: "openai",
      provider_kind: "openai",
      model_name: "gpt-6.1-sol",
      location: "external",
      active: true,
    },
    {
      provider_key: "openai-embed",
      provider_kind: "openai",
      model_name: "text-embedding-3-small",
      location: "external",
      active: true,
    },
  ],
  tasks: [
    {
      task: "SL-T-1",
      allowed_kinds: ["claude", "local_model", "openai"],
      provider_keys: ["claude", "openai", "local-llm"],
    },
    {
      task: "SL-T-2",
      allowed_kinds: ["claude", "local_model", "openai"],
      provider_keys: ["claude", "openai"],
    },
    {
      task: "SL-T-3",
      allowed_kinds: ["local_embedding", "openai"],
      provider_keys: ["local-embed"],
    },
  ],
  data_routing: [
    "alert_data",
    "service_context",
    "diagnostic_output",
    "runbook_text",
    "incident_history",
    "incident_record",
  ].map((category) => ({
    data_category:
      category as AiSettings["data_routing"][number]["data_category"],
    allowed_provider_keys:
      category === "incident_history" ? ["local-llm"] : ALL,
  })),
  embedding: { state: "ready", past_incidents: 50 },
};

const COUNTS = {
  requests: 0,
  succeeded: 0,
  unreachable: 0,
  provider_errors: 0,
  not_sent: 0,
  input_units: 0,
  output_units: 0,
  cost: "0.000000",
  units_not_reported: false,
};

const SUMMARY: AiUsageSummary = {
  by_provider: SETTINGS.providers.map((p) => ({
    provider_key: p.provider_key,
    provider_kind: p.provider_kind,
    model_name: p.model_name,
    location: p.location,
    ...COUNTS,
    ...(p.provider_key === "claude"
      ? {
          requests: 3,
          succeeded: 3,
          input_units: 12345,
          output_units: 1200,
          cost: "0.036690",
        }
      : {}),
    ...(p.provider_key === "openai" ? { requests: 2, unreachable: 2 } : {}),
    ...(p.provider_key === "local-llm"
      ? { requests: 1, succeeded: 1, units_not_reported: true }
      : {}),
  })),
  by_task: (["SL-T-1", "SL-T-2", "SL-T-3"] as const).map((task) => ({
    task,
    ...COUNTS,
    ...(task === "SL-T-1"
      ? { requests: 6, succeeded: 4, unreachable: 2, not_sent: 1 }
      : {}),
  })),
  total: {
    ...COUNTS,
    requests: 6,
    succeeded: 4,
    unreachable: 2,
    not_sent: 1,
    input_units: 12345,
    output_units: 1200,
    cost: "0.036690",
  },
};

const GROUP_PAGE: AiUsageRecords = {
  items: [
    {
      started_at: "2026-10-10T11:58:03.000Z",
      task: "SL-T-1",
      provider_key: "local-llm",
      provider_kind: "local_model",
      model_name: "gemma4:12b",
      location: "in_house",
      fallback_position: 3,
      outcome: "succeeded",
      input_units: 2100,
      output_units: 300,
      cost: "0.000000",
      incident_number: 2,
    },
    {
      started_at: "2026-10-10T11:58:01.000Z",
      task: "SL-T-1",
      provider_key: "openai",
      provider_kind: "openai",
      model_name: "gpt-6.1-sol",
      location: "external",
      fallback_position: 2,
      outcome: "unreachable",
      input_units: 0,
      output_units: 0,
      cost: "0.000000",
      incident_number: 2,
    },
    {
      started_at: "2026-10-10T11:58:00.000Z",
      task: "SL-T-1",
      provider_key: "claude",
      provider_kind: "claude",
      model_name: "claude-sonnet-5-5",
      location: "external",
      fallback_position: 1,
      outcome: "unreachable",
      input_units: 0,
      output_units: 0,
      cost: "0.000000",
      incident_number: 2,
    },
    {
      started_at: "2026-10-10T11:57:00.000Z",
      task: "SL-T-1",
      provider_key: "openai",
      provider_kind: "openai",
      model_name: "gpt-6.1-sol",
      location: "external",
      fallback_position: 2,
      outcome: "refused_by_data_routing",
      input_units: 0,
      output_units: 0,
      cost: "0.000000",
      incident_number: null,
    },
    {
      started_at: "2026-10-10T11:56:00.000Z",
      task: "SL-T-2",
      provider_key: "claude",
      provider_kind: "claude",
      model_name: "claude-sonnet-5-5",
      location: "external",
      fallback_position: 1,
      outcome: "provider_error",
      input_units: 0,
      output_units: 0,
      cost: "0.000000",
      incident_number: null,
    },
  ],
  next_cursor: null,
  group: {
    incident_number: 2,
    started_at: "2026-10-10T11:58:00.000Z",
    external_requests: 2,
  },
};

const NOW = new Date("2026-10-10T12:00:00.000Z");

function props(over: Partial<AiSettingsViewProps> = {}): AiSettingsViewProps {
  return {
    settings: { data: SETTINGS, failure: null, onTryAgain: () => {} },
    summary: { data: SUMMARY, failure: null, onTryAgain: () => {} },
    log: {
      pages: [{ ...GROUP_PAGE, group: null }],
      failure: null,
      onTryAgain: () => {},
      filtered: false,
      hasMore: false,
      loadingMore: false,
      moreFailure: null,
      onShowMore: () => {},
      onShowAll: () => {},
    },
    fetching: false,
    onRefresh: () => {},
    product: "Techfinity",
    canManage: true,
    lists: {
      "SL-T-1": SETTINGS.tasks[0].provider_keys,
      "SL-T-2": SETTINGS.tasks[1].provider_keys,
    },
    orderSaves: { "SL-T-1": IDLE_SAVE, "SL-T-2": IDLE_SAVE },
    onMove: () => {},
    onRemove: () => {},
    onAdd: () => {},
    onSaveOrder: () => {},
    similarity: "local-embed",
    similaritySave: IDLE_SAVE,
    confirming: false,
    onSelectSimilarity: () => {},
    onSaveSimilarity: () => {},
    onConfirmSimilarity: () => {},
    onCancelSimilarity: () => {},
    checks: checksOf(SETTINGS.data_routing, SETTINGS.providers),
    routingSave: IDLE_SAVE,
    onToggle: () => {},
    onSaveRouting: () => {},
    now: NOW,
    zone: "UTC",
    ...over,
  };
}

const render = (over: Partial<AiSettingsViewProps> = {}) =>
  renderToStaticMarkup(<AiSettingsView {...props(over)} />);

/** The markup of the block of a task. */
function block(html: string, task: string): string {
  const start = html.indexOf(`data-task="${task}"`);
  const next = html.indexOf("data-task=", start + 1);
  return html.slice(
    start,
    next === -1 ? html.indexOf("<section", start) : next,
  );
}

/** The rows of the first table after `after`, as lists of cell texts. */
function rows(html: string, after: string): string[][] {
  const from = html.indexOf(after);
  const table = html.slice(from, html.indexOf("</table>", from));
  return [...table.matchAll(/<tr\b[^>]*>([\s\S]*?)<\/tr>/g)].map((row) =>
    [...row[1].matchAll(/<t[hd]\b[^>]*>([\s\S]*?)<\/t[hd]>/g)].map((cell) =>
      textOf(cell[1]),
    ),
  );
}

describe("AI settings screen", () => {
  it("DC-S09-01 the sections in order and the controls only with manage_ai_settings", () => {
    const html = render();
    expect(texts(html, "h1")).toEqual(["AI settings"]);
    expect(texts(html, "h2")).toEqual([
      "Providers per task",
      "Data routing",
      "Usage and cost",
      "Usage log",
    ]);
    expect(buttons(html)).toContain("Refresh");
    expect(buttons(html)).toContain("Save");
    const viewer = render({ canManage: false });
    for (const control of ["Move up", "Move down", "Remove", "Save"]) {
      expect(buttons(viewer)).not.toContain(control);
    }
    expect(viewer).not.toContain("Add provider");
    expect(viewer).not.toContain("<select");
    expect(textOf(block(viewer, "SL-T-3"))).toContain(
      "Provider: Local embedding model — embeddinggemma",
    );
    expect(viewer.match(/type="checkbox"/g)).toHaveLength(30);
    expect(viewer.match(/type="checkbox"[^>]*disabled=""/g)).toHaveLength(30);
    expect(buttons(viewer)).toEqual(["Refresh"]);
    const loading = render({
      settings: { data: undefined, failure: null, onTryAgain: () => {} },
      summary: {
        data: undefined,
        failure: "No connection.",
        onTryAgain: () => {},
      },
    });
    expect(textOf(loading)).toContain("Providers per taskLoading…");
    expect(textOf(loading)).toContain("Data routingLoading…");
    expect(textOf(loading)).toContain(
      "Usage and costCould not load this part. No connection.Try again",
    );
    expect(render({ fetching: true })).toMatch(
      /<button[^>]*disabled=""[^>]*>Refresh/,
    );
  });

  it("DC-S09-02 the provider lines, chosen and fallback, Move up, Move down, Remove, Add provider and the request a save sends", () => {
    const html = block(render(), "SL-T-1");
    expect(texts(html, "p")).toEqual([
      "Incident investigation",
      "Allowed: Claude, Local model, OpenAI",
    ]);
    expect(texts(html, "li")).toEqual([
      "1. Claude — claude-sonnet-5-5ExternalchosenMove upMove downRemove",
      "2. OpenAI — gpt-6.1-solExternalfallback 1Move upMove downRemove",
      "3. Local model — gemma4:12bIn-housefallback 2Move upMove downRemove",
    ]);
    expect(html).toMatch(/disabled=""[^>]*>Move up/);
    expect(html.match(/disabled=""[^>]*>Move up/g)).toHaveLength(1);
    expect(html.match(/disabled=""[^>]*>Move down/g)).toHaveLength(1);
    expect(
      [...html.matchAll(/<option[^>]*>([^<]*)<\/option>/g)].map((m) => m[1]),
    ).toEqual(["", "OpenAI — text-embedding-3-small"]);
    const two = block(render(), "SL-T-2");
    expect(textOf(two)).toContain("Add provider");
    expect(
      [...two.matchAll(/<option[^>]*>([^<]*)<\/option>/g)].map((m) => m[1]),
    ).toEqual([
      "",
      "Local model — gemma4:12b",
      "OpenAI — text-embedding-3-small",
    ]);
    expect(
      offered(SETTINGS.tasks[0], ["claude"], SETTINGS.providers).map(
        (p) => p.provider_key,
      ),
    ).toEqual(["local-llm", "openai", "openai-embed"]);
    expect(
      offered(
        SETTINGS.tasks[0],
        ["claude", "openai", "local-llm", "openai-embed"],
        SETTINGS.providers,
      ),
    ).toEqual([]);
    expect(
      textOf(
        block(
          render({
            lists: {
              "SL-T-1": ["claude", "openai", "local-llm", "openai-embed"],
              "SL-T-2": [],
            },
          }),
          "SL-T-1",
        ),
      ),
    ).not.toContain("Add provider");
    expect(moved(["a", "b", "c"], 2, -1)).toEqual(["a", "c", "b"]);
    expect(moved(["a", "b", "c"], 0, 1)).toEqual(["b", "a", "c"]);
    expect(moved(["a", "b"], 0, -1)).toEqual(["a", "b"]);
    expect(removed(["claude", "openai", "local-llm"], 2)).toEqual([
      "claude",
      "openai",
    ]);
    const added = [...removed(SETTINGS.tasks[0].provider_keys, 2), "local-llm"];
    expect(orderRequest(moved(added, 2, -1))).toEqual({
      provider_keys: ["claude", "local-llm", "openai"],
    });
    expect(recordsParams(null, null)).toEqual({ limit: "50" });
  });

  it("DC-S09-02 the SL-T-3 block, its confirmation and Save disabled while unchanged", () => {
    const html = block(render(), "SL-T-3");
    expect(texts(html, "p").slice(0, 2)).toEqual([
      "Similar-incident search",
      "Allowed: Local embedding model, OpenAI",
    ]);
    expect(
      [...html.matchAll(/<option[^>]*>([^<]*)<\/option>/g)].map((m) => m[1]),
    ).toEqual([
      "Local embedding model — embeddinggemma",
      "OpenAI — gpt-6.1-sol",
      "OpenAI — text-embedding-3-small",
    ]);
    expect(textOf(html)).toContain(
      "Similarity scores compare only within one provider. Changing it embeds all 50 past incidents again, and similar-incident search is unavailable until that finishes.",
    );
    expect(textOf(html)).toContain("Embeddings: Ready");
    expect(html).toMatch(/disabled=""[^>]*>Save/);
    const changed = block(render({ similarity: "openai-embed" }), "SL-T-3");
    expect(changed).not.toMatch(/disabled=""[^>]*>Save/);
    expect(textOf(changed)).toContain(
      "Change the similar-incident search provider to OpenAI — text-embedding-3-small? All 50 past incidents are embedded again, and similar-incident search is unavailable until that finishes.",
    );
    expect(buttons(changed)).toEqual(["Save", "Cancel", "Change provider"]);
    const busy = render({
      settings: {
        data: {
          ...SETTINGS,
          embedding: { state: "reembedding", past_incidents: 50 },
        },
        failure: null,
        onTryAgain: () => {},
      },
    });
    expect(textOf(block(busy, "SL-T-3"))).toContain("Embeddings: Re-embedding");
  });

  it("DC-TX-11 the refusals under the block", () => {
    const html = block(
      render({
        orderSaves: {
          "SL-T-1": {
            ...IDLE_SAVE,
            problems: [
              "Incident investigation: at least one provider is needed.",
            ],
          },
          "SL-T-2": IDLE_SAVE,
        },
      }),
      "SL-T-1",
    );
    expect(texts(html, "p", ' role="alert"')).toEqual([
      "Incident investigation: at least one provider is needed.",
    ]);
    const refused = failedSave(
      new ApiFailure(422, "invalid", "The AI settings were not saved.", {
        problems: [
          "Similar-incident search needs exactly one provider.",
          "Claude — claude-sonnet-5-5 appears twice.",
        ],
      }),
    );
    expect(refused.problems).toEqual([
      "Similar-incident search needs exactly one provider.",
      "Claude — claude-sonnet-5-5 appears twice.",
    ]);
    expect(failedSave(new ApiFailure(403, "forbidden", "x")).failure).toBe(
      "You do not have permission to do this.",
    );
    expect(failedSave(new ApiFailure(0, null, "No connection.")).failure).toBe(
      "Could not save. No connection.",
    );
  });

  it("DC-U-16 Saved. for 5 s", () => {
    expect(SAVED_FOR_MS).toBe(5000);
    const html = block(
      render({
        orderSaves: {
          "SL-T-1": { ...IDLE_SAVE, saved: true },
          "SL-T-2": IDLE_SAVE,
        },
      }),
      "SL-T-1",
    );
    expect(textOf(html)).toContain("SaveSaved.");
    expect(textOf(block(render(), "SL-T-1"))).not.toContain("Saved.");
  });

  it("DC-S09-03 the data routing table and the request a save sends, with inactive providers kept", () => {
    const html = render();
    expect(textOf(html)).toContain(
      "A request goes to a provider only if every kind of data in it is allowed for that provider.",
    );
    const table = rows(html, "A request goes");
    expect(table[0]).toEqual([
      "",
      "Claude — claude-sonnet-5-5External",
      "Local embedding model — embeddinggemmaIn-house",
      "Local model — gemma4:12bIn-house",
      "OpenAI — gpt-6.1-solExternal",
      "OpenAI — text-embedding-3-smallExternal",
    ]);
    expect(table.slice(1).map((row) => row[0])).toEqual([
      "Alert dataAlert types, titles, sources and times",
      "Service contextNames and relations from the service map",
      "Diagnostic outputValues and text returned from servers",
      "Runbook textRunbook content",
      "Incident historyContent of past incidents",
      "Incident recordWhat Techfinity recorded about the incident",
    ]);
    const inactive = SETTINGS.providers.map((p) =>
      p.provider_key === "openai-embed" ? { ...p, active: false } : p,
    );
    const rules = SETTINGS.data_routing.map((rule) =>
      rule.data_category === "incident_history"
        ? { ...rule, allowed_provider_keys: ["local-llm", "openai-embed"] }
        : rule,
    );
    const checks = checksOf(rules, inactive);
    checks.get("incident_history")!.add("local-embed");
    checks.get("alert_data")!.delete("claude");
    const request = routingRequest(rules, inactive, checks);
    expect(request.rules.map((r) => r.data_category)).toEqual(
      SETTINGS.data_routing.map((r) => r.data_category),
    );
    expect(request.rules[4].allowed_provider_keys).toEqual([
      "local-embed",
      "local-llm",
      "openai-embed",
    ]);
    expect(request.rules[0].allowed_provider_keys).toEqual([
      "local-embed",
      "local-llm",
      "openai",
      "openai-embed",
    ]);
    const columns = rows(
      renderToStaticMarkup(
        <AiSettingsView
          {...props({
            settings: {
              data: { ...SETTINGS, providers: inactive },
              failure: null,
              onTryAgain: () => {},
            },
          })}
        />,
      ),
      "A request goes",
    )[0];
    expect(columns).toHaveLength(5);
  });

  it("DC-S09-04 the usage tables, the total, not reported and 4-place costs, and No AI usage yet.", () => {
    const html = render();
    const byProvider = rows(html, "By provider");
    expect(byProvider[0]).toEqual([
      "Provider",
      "Requests",
      "Succeeded",
      "Unreachable",
      "Provider errors",
      "Not sent by data routing",
      "Input units",
      "Output units",
      "Cost (USD)",
    ]);
    expect(byProvider[1]).toEqual([
      "Claude — claude-sonnet-5-5 External",
      "3",
      "3",
      "0",
      "0",
      "0",
      "12,345",
      "1,200",
      "0.0367",
    ]);
    expect(byProvider[3]).toEqual([
      "Local model — gemma4:12b In-house",
      "1",
      "1",
      "0",
      "0",
      "0",
      "not reported",
      "not reported",
      "0.0000",
    ]);
    expect(byProvider.at(-1)).toEqual([
      "Total",
      "6",
      "4",
      "2",
      "0",
      "1",
      "12,345",
      "1,200",
      "0.0367",
    ]);
    const byTask = rows(html, "By task");
    expect(byTask.map((row) => row[0])).toEqual([
      "Task",
      "Incident investigation",
      "Incident summary",
      "Similar-incident search",
      "Total",
    ]);
    const empty = render({
      summary: {
        data: { ...SUMMARY, total: COUNTS },
        failure: null,
        onTryAgain: () => {},
      },
    });
    expect(textOf(empty)).toContain("Usage and costNo AI usage yet.");
  });

  it("DC-S09-05 the log lines, the positions, the outcomes, the filtered header and Show all", () => {
    const html = render();
    const log = rows(html, "Usage log");
    expect(log[0]).toEqual([
      "Time",
      "Task",
      "Provider",
      "Position",
      "Outcome",
      "Input units",
      "Output units",
      "Cost",
      "Incident",
    ]);
    expect(log[1]).toEqual([
      "11:58:03",
      "Incident investigation",
      "Local model — gemma4:12b In-house",
      "fallback 2",
      "Succeeded",
      "2,100",
      "300",
      "0.0000",
      "INC-0002",
    ]);
    expect(log.slice(1).map((row) => row[3])).toEqual([
      "fallback 2",
      "fallback 1",
      "chosen",
      "fallback 1",
      "chosen",
    ]);
    expect(log.slice(1).map((row) => row[4])).toEqual([
      "Succeeded",
      "Unreachable",
      "Unreachable",
      "Not sent (data routing)",
      "Provider error",
    ]);
    expect(log[4][8]).toBe("");
    expect(textOf(html)).not.toContain("Show all");
    const filtered = render({
      log: {
        ...props().log,
        pages: [GROUP_PAGE],
        filtered: true,
        hasMore: true,
      },
    });
    expect(textOf(filtered)).toContain(
      "One investigation of INC-0002, started 11:58:00Requests to external providers: 2Show all",
    );
    expect(buttons(filtered)).toContain("Show more");
    const none = render({
      log: {
        ...props().log,
        pages: [{ items: [], next_cursor: null, group: null }],
        filtered: true,
      },
    });
    expect(textOf(none)).toContain("Usage logShow allNo AI usage yet.");
    expect(recordsParams("g-1", "c-2")).toEqual({
      limit: "50",
      request_group_id: "g-1",
      after: "c-2",
    });
    expect(allowedText(SETTINGS.tasks[2])).toBe(
      "Allowed: Local embedding model, OpenAI",
    );
  });

  it("VD-C-50 the table's checkboxes", () => {
    const html = render();
    const boxes = [...html.matchAll(/<input[^>]*type="checkbox"[^>]*>/g)].map(
      (m) => m[0],
    );
    expect(boxes).toHaveLength(30);
    expect(boxes.every((box) => box.includes('aria-label="allowed"'))).toBe(
      true,
    );
    expect(boxes.every((box) => box.includes(styles.checkbox))).toBe(true);
    const history = rows(html, "A request goes")[5];
    expect(history[0]).toBe("Incident historyContent of past incidents");
    const historyRow = html.slice(
      html.indexOf("Incident history"),
      html.indexOf("Incident record"),
    );
    expect(historyRow.match(/checked=""/g)).toHaveLength(1);
  });

  it("VD-C-52 the log's outcome words", () => {
    const html = render();
    for (const outcome of [
      "succeeded",
      "unreachable",
      "refused_by_data_routing",
      "provider_error",
    ]) {
      expect(html).toContain(
        `class="${styles.outcome}" data-outcome="${outcome}"`,
      );
    }
    expect(html).toContain(`class="${styles.chosen}">chosen`);
    expect(html).toContain(`class="${styles.fallback}">fallback 1`);
  });
});
