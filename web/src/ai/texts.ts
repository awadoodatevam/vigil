// The AI settings screen's texts and edits (DC-S09, DC-TX-01; P-39 spec Section 6.7): names from the answers' keys,
// the provider list edits of a task block, and the requests the saves send.
import type {
  AiProvider,
  AiRoutingRule,
  AiSettings,
  AiTask,
  AiUsageCounts,
} from "../api/types";
import {
  aiTaskName,
  providerDisplayName,
  providerKindName,
} from "../format/names";
import { grouped } from "../format/numbers";

export const SECTIONS = [
  "Providers per task",
  "Data routing",
  "Usage and cost",
  "Usage log",
] as const;

export const ROUTING_SENTENCE =
  "A request goes to a provider only if every kind of data in it is allowed for that provider.";
export const NO_USAGE = "No AI usage yet.";
export const NOT_REPORTED = "not reported";
export const FORBIDDEN = "You do not have permission to do this.";

const LOCATIONS: Record<string, string> = {
  external: "External",
  in_house: "In-house",
};

/** The location tag (DC-TX-01). */
export function locationTag(location: string): string {
  return LOCATIONS[location] ?? "";
}

const OUTCOMES: Record<string, string> = {
  succeeded: "Succeeded",
  unreachable: "Unreachable",
  provider_error: "Provider error",
  refused_by_data_routing: "Not sent (data routing)",
};

/** The AI usage outcome (DC-TX-01). */
export function outcomeName(outcome: string): string {
  return OUTCOMES[outcome] ?? "";
}

/** The data categories of DM-R-42: name and description (DC-TX-01); `{product}` in the last description. */
export function categoryText(
  category: string,
  product: string,
): { name: string; description: string } {
  switch (category) {
    case "alert_data":
      return {
        name: "Alert data",
        description: "Alert types, titles, sources and times",
      };
    case "service_context":
      return {
        name: "Service context",
        description: "Names and relations from the service map",
      };
    case "diagnostic_output":
      return {
        name: "Diagnostic output",
        description: "Values and text returned from servers",
      };
    case "runbook_text":
      return { name: "Runbook text", description: "Runbook content" };
    case "incident_history":
      return {
        name: "Incident history",
        description: "Content of past incidents",
      };
    case "incident_record":
      return {
        name: "Incident record",
        description: `What ${product} recorded about the incident`,
      };
    default:
      return { name: "", description: "" };
  }
}

/** The provider display name of a configured provider (DC-TX-01). */
export function providerName(provider: {
  provider_kind: string;
  model_name: string;
}): string {
  return providerDisplayName(provider.provider_kind, provider.model_name);
}

/** "Allowed: {provider kind names, alphabetical, joined by ', '}" (DC-S09-02, DC-TX-00). */
export function allowedText(task: AiTask): string {
  const names = task.allowed_kinds
    .map((kind) => providerKindName(kind))
    .sort((a, b) => a.localeCompare(b, "en"));
  return `Allowed: ${names.join(", ")}`;
}

/** "chosen" on the first line, "fallback {k}" on the others (k = position − 1). */
export function positionText(position: number): string {
  return position === 1 ? "chosen" : `fallback ${position - 1}`;
}

/** The task display name (DC-TX-01). */
export function taskName(task: string): string {
  return aiTaskName(task);
}

export type ProviderMap = ReadonlyMap<string, AiProvider>;

export function providersByKey(settings: AiSettings): ProviderMap {
  return new Map(settings.providers.map((p) => [p.provider_key, p]));
}

/** The list with the key at `index` moved one place up (-1) or down (+1). */
export function moved(
  keys: readonly string[],
  index: number,
  by: -1 | 1,
): string[] {
  const target = index + by;
  if (target < 0 || target >= keys.length) {
    return [...keys];
  }
  const next = [...keys];
  [next[index], next[target]] = [next[target], next[index]];
  return next;
}

/** The list without the key at `index`. */
export function removed(keys: readonly string[], index: number): string[] {
  return keys.filter((_, i) => i !== index);
}

/** "Add provider"'s options: the configured active providers of an allowed kind not in the list, by display name. */
export function offered(
  task: AiTask,
  keys: readonly string[],
  providers: readonly AiProvider[],
): AiProvider[] {
  return providers
    .filter(
      (p) =>
        p.active &&
        task.allowed_kinds.includes(p.provider_kind) &&
        !keys.includes(p.provider_key),
    )
    .sort((a, b) => providerName(a).localeCompare(providerName(b), "en"));
}

/** The SL-T-3 "Provider" options: the configured active providers of an allowed kind, by display name. */
export function selectable(
  task: AiTask,
  providers: readonly AiProvider[],
): AiProvider[] {
  return offered(task, [], providers);
}

/** The columns of the data routing table: the active providers in `provider_key` order. */
export function routingColumns(providers: readonly AiProvider[]): AiProvider[] {
  return providers
    .filter((p) => p.active)
    .sort((a, b) =>
      a.provider_key < b.provider_key
        ? -1
        : a.provider_key > b.provider_key
          ? 1
          : 0,
    );
}

/** The checked active providers of each category, from the stored rules. */
export function checksOf(
  rules: readonly AiRoutingRule[],
  providers: readonly AiProvider[],
): Map<string, Set<string>> {
  const active = new Set(routingColumns(providers).map((p) => p.provider_key));
  return new Map(
    rules.map((rule) => [
      rule.data_category,
      new Set(rule.allowed_provider_keys.filter((key) => active.has(key))),
    ]),
  );
}

/**
 * AR-I-62's body: every category with its checked active providers plus the keys of inactive providers the stored rule
 * holds (P-39 spec Section 6.7 item 4).
 */
export function routingRequest(
  rules: readonly AiRoutingRule[],
  providers: readonly AiProvider[],
  checks: ReadonlyMap<string, ReadonlySet<string>>,
): { rules: AiRoutingRule[] } {
  const active = new Set(routingColumns(providers).map((p) => p.provider_key));
  return {
    rules: rules.map((rule) => ({
      data_category: rule.data_category,
      allowed_provider_keys: [
        ...rule.allowed_provider_keys.filter((key) => !active.has(key)),
        ...[...active].filter((key) =>
          checks.get(rule.data_category)?.has(key),
        ),
      ].sort(),
    })),
  };
}

/** A count or units with thousands separators. */
export function countText(n: number): string {
  return grouped(n, 0);
}

/** A cost with 4 decimal places (DC-S09-04, DC-S09-05). */
export function costText(cost: string): string {
  return grouped(Number(cost), 4);
}

/** A units cell: "not reported" when the row's succeeded records all report 0 units (DM-ASM-06). */
export function unitsText(counts: AiUsageCounts, units: number): string {
  return counts.units_not_reported ? NOT_REPORTED : countText(units);
}

/** True when the usage total counts no record. */
export function noUsage(total: AiUsageCounts): boolean {
  return total.requests === 0 && total.not_sent === 0;
}

/** The SL-T-3 note and confirmation (DC-S09-02, DC-U-11). */
export function similarityNote(n: number): string {
  return `Similarity scores compare only within one provider. Changing it embeds all ${n} past incidents again, and similar-incident search is unavailable until that finishes.`;
}

export function similarityQuestion(provider: string, n: number): string {
  return `Change the similar-incident search provider to ${provider}? All ${n} past incidents are embedded again, and similar-incident search is unavailable until that finishes.`;
}

/** The problems of a refused save: `details.problems` of the 422 answer (DC-TX-11). */
export function problemsOf(details: Record<string, unknown> | null): string[] {
  const problems = details?.problems;
  return Array.isArray(problems)
    ? problems.filter((p): p is string => typeof p === "string")
    : [];
}

/** AR-I-61's body: the block's provider keys in order. */
export function orderRequest(keys: readonly string[]): {
  provider_keys: string[];
} {
  return { provider_keys: [...keys] };
}
