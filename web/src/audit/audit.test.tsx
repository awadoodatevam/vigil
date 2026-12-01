import { renderToStaticMarkup } from "react-dom/server";
import { describe, expect, it } from "vitest";
import type { AuditEvent, AuditEvents, AuditFilters } from "../api/types";
import { buttons } from "../test/markup";
import { textOf } from "../test/render";
import { localInstant } from "../format/time";
import { timeFilter } from "./AuditPage";
import { AuditView, type AuditViewProps } from "./AuditView";
import styles from "./audit.module.css";
import {
  EVENT_NAMES,
  NO_FILTERS,
  changeLines,
  detailLines,
  eventName,
  eventsParams,
} from "./texts";

const FILTERS: AuditFilters = {
  users: [
    { user_id: "u-5", display_name: "Demo Presenter" },
    { user_id: "u-2", display_name: "Hira Baig (NOC L1)" },
    { user_id: "u-1", display_name: "Platform Administrator" },
  ],
  incidents: [
    { incident_id: "i-3", number: 3 },
    { incident_id: "i-2", number: 2 },
  ],
  event_types: EVENT_NAMES.map(([key]) => key),
};

function event(over: Partial<AuditEvent>): AuditEvent {
  return {
    id: "e-1",
    occurred_at: "2026-10-10T09:12:05.120Z",
    actor: { kind: "module", user_id: null, display_name: null },
    event_type: "alert_grouped",
    subject: { kind: "incident", incident_number: 2, area: null },
    summary: "Alert 'Disk /data full' (Zabbix) joined the incident.",
    details: null,
    ...over,
  };
}

const CHANGE = event({
  id: "e-4",
  occurred_at: "2026-10-10T09:30:00.000Z",
  actor: {
    kind: "user",
    user_id: "u-1",
    display_name: "Platform Administrator",
  },
  event_type: "configuration_changed",
  subject: { kind: "area", incident_number: null, area: "ai_settings" },
  summary:
    "AI settings: provider order of Incident investigation changed to Claude, OpenAI.",
  details: {
    area: "ai_settings",
    before: {
      task: "SL-T-1",
      provider_keys: ["claude", "openai", "local-llm"],
    },
    after: { task: "SL-T-1", provider_keys: ["claude", "openai"] },
  },
});

const PAGE: AuditEvents = {
  total: 126,
  items: [
    CHANGE,
    event({
      id: "e-3",
      actor: {
        kind: "user",
        user_id: "u-2",
        display_name: "Hira Baig (NOC L1)",
      },
      event_type: "incident_acknowledged",
      summary: "Acknowledged by Hira Baig (NOC L1).",
    }),
    event({
      id: "e-2",
      subject: { kind: "merged", incident_number: 2, area: null },
      event_type: "incident_state_changed",
      summary: "Forming → Merged.",
      details: { from: "forming", to: "merged" },
    }),
    event({
      id: "e-5",
      occurred_at: "2026-10-09T23:59:59.000Z",
      subject: { kind: "forming", incident_number: null, area: null },
      event_type: "incident_created",
      summary: "Incident created from alert 'Disk /data full' (Zabbix).",
    }),
    event({
      id: "e-6",
      subject: { kind: "none", incident_number: null, area: null },
      event_type: "notification_sent",
      summary: "incident notification to NOC L1 by email: sent.",
    }),
  ],
  next_cursor: "c",
};

function props(over: Partial<AuditViewProps> = {}): AuditViewProps {
  return {
    filters: FILTERS,
    filtersFailure: null,
    onTryAgainFilters: () => {},
    pages: [PAGE],
    eventsFailure: null,
    onTryAgainEvents: () => {},
    hasMore: true,
    loadingMore: false,
    moreFailure: null,
    onShowMore: () => {},
    values: NO_FILTERS,
    fromInput: "",
    toInput: "",
    onChange: () => {},
    onFrom: () => {},
    onTo: () => {},
    open: new Set(),
    onToggle: () => {},
    fetching: false,
    onRefresh: () => {},
    product: "Techfinity",
    zone: "UTC",
    ...over,
  };
}

const render = (over: Partial<AuditViewProps> = {}) =>
  renderToStaticMarkup(<AuditView {...props(over)} />);

function options(html: string, label: string): string[] {
  const from = html.indexOf(`>${label}</label>`);
  const select = html.slice(from, html.indexOf("</select>", from));
  return [...select.matchAll(/<option[^>]*>([^<]*)<\/option>/g)].map(
    (m) => m[1],
  );
}

function rows(html: string): string[][] {
  const body = html.slice(html.indexOf("<tbody>"), html.indexOf("</tbody>"));
  return [...body.matchAll(/<tr\b[^>]*>([\s\S]*?)<\/tr>/g)].map((row) =>
    [...row[1].matchAll(/<td\b[^>]*>([\s\S]*?)<\/td>/g)].map((cell) =>
      textOf(cell[1]),
    ),
  );
}

describe("audit trail screen", () => {
  it("DC-S11-02 the filters, their options and the request each change sends", () => {
    const html = render();
    expect(
      [...html.matchAll(/<label[^>]*>([^<]*)<\/label>/g)].map((m) => m[1]),
    ).toEqual(["Incident", "Event", "Who", "From", "To"]);
    expect(options(html, "Incident")).toEqual(["All", "INC-0003", "INC-0002"]);
    expect(options(html, "Event")).toEqual([
      "All",
      ...EVENT_NAMES.map(([, name]) => name),
    ]);
    expect(options(html, "Who")).toEqual([
      "All",
      "Demo Presenter",
      "Hira Baig (NOC L1)",
      "Platform Administrator",
      "Techfinity (automatic)",
    ]);
    expect(html.match(/type="datetime-local"[^>]*step="1"/g)).toHaveLength(2);
    expect(textOf(html)).toContain("126 events");
    expect(
      textOf(render({ pages: [{ ...PAGE, total: 1, items: [CHANGE] }] })),
    ).toContain("1 event");
    expect(eventsParams(NO_FILTERS, null)).toEqual({ limit: "50" });
    expect(
      eventsParams(
        {
          incident: "i-2",
          event: "alert_grouped",
          who: "automatic",
          from: "2026-10-10T09:00:00.000Z",
          to: "2026-10-10T10:00:00.000Z",
        },
        "c",
      ),
    ).toEqual({
      limit: "50",
      incident_id: "i-2",
      event_type: "alert_grouped",
      actor: "automatic",
      from: "2026-10-10T09:00:00.000Z",
      to: "2026-10-10T10:00:00.000Z",
      after: "c",
    });
    expect(timeFilter("2026-10-10T14:00:05", "Asia/Karachi")).toBe(
      "2026-10-10T09:00:05.000Z",
    );
    expect(timeFilter("2026-10-10T14:00", "Asia/Karachi")).toBe(
      "2026-10-10T09:00:00.000Z",
    );
    expect(timeFilter("", "UTC")).toBe("");
    expect(timeFilter("2026-10-10T1", "UTC")).toBeUndefined();
    expect(localInstant("2026-10-10T09:00:00", "UTC")?.toISOString()).toBe(
      "2026-10-10T09:00:00.000Z",
    );
  });

  it("DC-S11-03 the row texts: times with seconds, who, event names, the four subjects", () => {
    const html = render();
    const head = html.slice(html.indexOf("<thead>"), html.indexOf("</thead>"));
    expect(
      [...head.matchAll(/<th[^>]*>([^<]*)<\/th>/g)].map((m) => m[1]),
    ).toEqual(["Time", "Who", "Event", "Subject", "Summary"]);
    expect(rows(html)).toEqual([
      [
        "10 Oct 2026, 09:30:00",
        "Platform Administrator",
        "Configuration changed",
        "AI settings",
        "AI settings: provider order of Incident investigation changed to Claude, OpenAI.",
      ],
      [
        "10 Oct 2026, 09:12:05",
        "Hira Baig (NOC L1)",
        "Incident acknowledged",
        "INC-0002",
        "Acknowledged by Hira Baig (NOC L1).",
      ],
      [
        "10 Oct 2026, 09:12:05",
        "Techfinity (automatic)",
        "Incident state changed",
        "Merged into INC-0002",
        "Forming → Merged.",
      ],
      [
        "9 Oct 2026, 23:59:59",
        "Techfinity (automatic)",
        "Incident created",
        "Forming incident",
        "Incident created from alert 'Disk /data full' (Zabbix).",
      ],
      [
        "10 Oct 2026, 09:12:05",
        "Techfinity (automatic)",
        "Notification sent",
        "",
        "incident notification to NOC L1 by email: sent.",
      ],
    ]);
    expect(
      textOf(
        render({
          pages: [{ total: 0, items: [], next_cursor: null }],
          hasMore: false,
        }),
      ),
    ).toContain("0 eventsNo events match the filters.");
    expect(
      textOf(render({ eventsFailure: "No connection.", pages: undefined })),
    ).toContain("Could not load this part. No connection.Try again");
    expect(textOf(render({ filtersFailure: "No connection." }))).toBe(
      "Could not load this page. No connection.Try again",
    );
    expect(textOf(render({ filters: undefined }))).toBe(
      "Audit trailRefreshLoading…",
    );
  });

  it("DC-S11-04 the details lines of a configuration change with the differing lines marked, and of another event", () => {
    const html = render({ open: new Set(["e-4", "e-2"]) });
    const details = rows(html)[1][0];
    expect(details).toBe(
      "AI settingsBeforetask: SL-T-1provider_keys: claude, openai, local-llmAftertask: SL-T-1provider_keys: claude, openai",
    );
    expect(html).toMatch(/aria-expanded="true"/);
    expect(rows(html)[4][0]).toBe("from: formingto: merged");
    const nested = changeLines(
      {
        revision: 1,
        rules: [
          { name: "Default", conditions: [], informed: null, inform: false },
        ],
      },
      {
        revision: 2,
        rules: [
          { name: "Default", conditions: [], informed: null, inform: true },
          { name: "New" },
        ],
      },
    );
    expect(nested.before.map((l) => [l.depth, l.text, l.marked])).toEqual([
      [0, "revision: 1", true],
      [0, "rules:", false],
      [1, "1:", false],
      [2, "name: Default", false],
      [2, "conditions: none", false],
      [2, "informed: none", false],
      [2, "inform: false", true],
    ]);
    expect(nested.after.map((l) => [l.depth, l.text, l.marked])).toEqual([
      [0, "revision: 2", true],
      [0, "rules:", false],
      [1, "1:", false],
      [2, "name: Default", false],
      [2, "conditions: none", false],
      [2, "informed: none", false],
      [2, "inform: true", true],
      [1, "2:", true],
      [2, "name: New", true],
    ]);
    expect(detailLines({ a: { b: 1, c: [1, 2] } }).map((l) => l.text)).toEqual([
      "a:",
      "b: 1",
      "c: 1, 2",
    ]);
    expect(rows(render({ open: new Set(["e-3"]) }))[2]).toEqual([""]);
  });

  it("DC-U-12 Show more adds the next rows", () => {
    const html = render();
    expect(buttons(html)).toContain("Show more");
    const next: AuditEvents = {
      total: 126,
      items: [event({ id: "e-9", summary: "Next page row." })],
      next_cursor: null,
    };
    const both = render({ pages: [PAGE, next], hasMore: false });
    expect(rows(both)).toHaveLength(6);
    expect(rows(both)[5][4]).toBe("Next page row.");
    expect(buttons(both)).not.toContain("Show more");
    expect(textOf(render({ moreFailure: "No connection." }))).toContain(
      "Show moreCould not show more. No connection.",
    );
  });

  it("DC-TX-10 every event display name", () => {
    expect(EVENT_NAMES.map(([key, name]) => `${key}=${name}`)).toEqual([
      "incident_created=Incident created",
      "alert_grouped=Alert grouped",
      "hypothesis_changed=Hypothesis changed",
      "assignment_changed=Assignment changed",
      "incident_acknowledged=Incident acknowledged",
      "incident_escalated=Incident escalated",
      "ai_result_accepted=AI result accepted",
      "ai_result_rejected=AI result rejected",
      "policy_check_result=Policy check",
      "approval_requested=Approval requested",
      "approval_decided=Approval decided",
      "action_executed=Action executed",
      "action_reconciled=Action reconciled",
      "recovery_verified=Recovery verified",
      "incident_state_changed=Incident state changed",
      "notification_sent=Notification sent",
      "ticket_changed=Ticket changed",
      "configuration_changed=Configuration changed",
    ]);
    expect(eventName("configuration_changed")).toBe("Configuration changed");
  });

  it("VD-C-54 the marked lines", () => {
    const html = render({ open: new Set(["e-4"]) });
    const marked = [
      ...html.matchAll(
        new RegExp(
          `<span class="${styles.marked}" data-marked="true">([^<]*)</span>`,
          "g",
        ),
      ),
    ].map((m) => m[1]);
    expect(marked).toEqual([
      "provider_keys: claude, openai, local-llm",
      "provider_keys: claude, openai",
    ]);
    expect(html).toContain(styles.columns);
    expect(html).toContain(`class="${styles.chevronOpen}" aria-hidden="true"`);
  });
});
