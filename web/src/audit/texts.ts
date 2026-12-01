// The audit trail screen's texts (DC-S11, DC-TX-01, DC-TX-10; P-39 spec Section 6.8): event display names, who,
// subjects, the count line and the lines of an event's details (CTX-D-111 (11)).
import type { AuditEvent } from "../api/types";
import { count, incidentNumber } from "../format/names";

/** The event types of DC-TX-10 with their display names, in its order (complete list). */
export const EVENT_NAMES: readonly [string, string][] = [
  ["incident_created", "Incident created"],
  ["alert_grouped", "Alert grouped"],
  ["hypothesis_changed", "Hypothesis changed"],
  ["assignment_changed", "Assignment changed"],
  ["incident_acknowledged", "Incident acknowledged"],
  ["incident_escalated", "Incident escalated"],
  ["ai_result_accepted", "AI result accepted"],
  ["ai_result_rejected", "AI result rejected"],
  ["policy_check_result", "Policy check"],
  ["approval_requested", "Approval requested"],
  ["approval_decided", "Approval decided"],
  ["action_executed", "Action executed"],
  ["action_reconciled", "Action reconciled"],
  ["recovery_verified", "Recovery verified"],
  ["incident_state_changed", "Incident state changed"],
  ["notification_sent", "Notification sent"],
  ["ticket_changed", "Ticket changed"],
  ["configuration_changed", "Configuration changed"],
];

const EVENTS = new Map(EVENT_NAMES);

export function eventName(eventType: string): string {
  return EVENTS.get(eventType) ?? "";
}

const AREAS: Record<string, string> = {
  tenant_settings: "Customer settings",
  users_and_teams: "Users and teams",
  sources: "Monitoring sources",
  service_map: "Service map",
  routing_rules: "Routing rules",
  escalation_levels: "Escalation levels",
  workflows: "Workflows",
  ai_settings: "AI settings",
  registered_actions: "Registered actions",
  seed_import: "Seed import",
};

/** The configuration area display name (DC-TX-01). */
export function areaName(area: string | null): string {
  return area === null ? "" : (AREAS[area] ?? "");
}

/** Who (DC-U-06): a user's display name; a module as "{product} (automatic)". */
export function whoText(event: AuditEvent, product: string): string {
  return event.actor.kind === "user"
    ? (event.actor.display_name ?? "")
    : automatic(product);
}

export function automatic(product: string): string {
  return `${product} (automatic)`;
}

/** The subject (DC-S11-03). */
export function subjectText(subject: AuditEvent["subject"]): string {
  switch (subject.kind) {
    case "incident":
      return subject.incident_number === null
        ? ""
        : incidentNumber(subject.incident_number);
    case "merged":
      return subject.incident_number === null
        ? "Merged into"
        : `Merged into ${incidentNumber(subject.incident_number)}`;
    case "forming":
      return "Forming incident";
    case "area":
      return areaName(subject.area);
    default:
      return "";
  }
}

/** "{n} {event or events}" (DC-S11-02, DC-TX-00). */
export function countLine(n: number): string {
  return count(n, "event", "events");
}

export const NO_EVENTS = "No events match the filters.";

/** One details line: its nesting depth, its text, its place and the value compared at that place. */
export interface DetailLine {
  depth: number;
  text: string;
  place: string;
  value: string;
  marked: boolean;
}

type Json = null | boolean | number | string | Json[] | { [key: string]: Json };

const isObject = (value: Json): value is { [key: string]: Json } =>
  typeof value === "object" && value !== null && !Array.isArray(value);

/** A plain value as written: `null` "none", texts as they are, `true`, `false` and numbers as JSON writes them. */
function plain(value: Json): string {
  if (value === null) {
    return "none";
  }
  return typeof value === "string" ? value : JSON.stringify(value);
}

function memberLines(
  name: string,
  value: Json,
  depth: number,
  place: string,
  out: DetailLine[],
): void {
  const here = `${place}/${name}`;
  if (isObject(value)) {
    out.push({
      depth,
      text: `${name}:`,
      place: here,
      value: "{}",
      marked: false,
    });
    objectLines(value, depth + 1, here, out);
  } else if (
    Array.isArray(value) &&
    value.some((item) => isObject(item) || Array.isArray(item))
  ) {
    out.push({
      depth,
      text: `${name}:`,
      place: here,
      value: "[]",
      marked: false,
    });
    value.forEach((item, index) => {
      const at = `${here}/${index + 1}`;
      out.push({
        depth: depth + 1,
        text: `${index + 1}:`,
        place: at,
        value: "{}",
        marked: false,
      });
      if (isObject(item)) {
        objectLines(item, depth + 2, at, out);
      } else {
        memberLines("", item, depth + 2, at, out);
      }
    });
  } else if (Array.isArray(value)) {
    const text = value.length === 0 ? "none" : value.map(plain).join(", ");
    out.push({
      depth,
      text: `${name}: ${text}`,
      place: here,
      value: text,
      marked: false,
    });
  } else {
    const text = plain(value);
    out.push({
      depth,
      text: `${name}: ${text}`,
      place: here,
      value: text,
      marked: false,
    });
  }
}

function objectLines(
  value: { [key: string]: Json },
  depth: number,
  place: string,
  out: DetailLine[],
): void {
  for (const [name, member] of Object.entries(value)) {
    memberLines(name, member, depth, place, out);
  }
}

/** The `{name}: {value}` lines of a value (CTX-D-111 (11)); a value that is not an object is one line. */
export function detailLines(value: unknown): DetailLine[] {
  const out: DetailLine[] = [];
  const json = value as Json;
  if (isObject(json)) {
    objectLines(json, 0, "", out);
  } else if (json !== undefined) {
    out.push({
      depth: 0,
      text: plain(json),
      place: "",
      value: plain(json),
      marked: false,
    });
  }
  return out;
}

/**
 * The "Before" and "After" lines of a configuration change, each line marked when the value at its place differs on the
 * other side or the place exists on one side only (DC-S11-04, VD-C-54).
 */
export function changeLines(
  before: unknown,
  after: unknown,
): { before: DetailLine[]; after: DetailLine[] } {
  const left = detailLines(before);
  const right = detailLines(after);
  const mark = (lines: DetailLine[], other: DetailLine[]) => {
    const values = new Map(other.map((line) => [line.place, line.value]));
    return lines.map((line) => ({
      ...line,
      marked: values.get(line.place) !== line.value,
    }));
  };
  return { before: mark(left, right), after: mark(right, left) };
}

/** The query of AR-I-81 for the filters (each optional) and the cursor. */
export interface AuditFilterValues {
  incident: string;
  event: string;
  who: string;
  /** ISO-8601 instants, or the empty text. */
  from: string;
  to: string;
}

export const NO_FILTERS: AuditFilterValues = {
  incident: "",
  event: "",
  who: "",
  from: "",
  to: "",
};

export function eventsParams(
  filters: AuditFilterValues,
  after: string | null,
): Record<string, string> {
  const query: Record<string, string> = { limit: "50" };
  if (filters.incident !== "") query.incident_id = filters.incident;
  if (filters.event !== "") query.event_type = filters.event;
  if (filters.who !== "") query.actor = filters.who;
  if (filters.from !== "") query.from = filters.from;
  if (filters.to !== "") query.to = filters.to;
  if (after !== null) query.after = after;
  return query;
}
