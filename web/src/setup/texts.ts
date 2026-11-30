// The setup screen's texts (DC-S07, DC-TX-00, DC-TX-11, DC-U-06, DC-U-07; P-38 spec Section 6.8).
import type { components } from "../api/generated/vigil-api";
import { duration } from "../format/duration";
import { count } from "../format/names";

type Schemas = components["schemas"];
export type SetupSource = Schemas["SetupSource"];
export type ServiceMapGeneration = Schemas["ServiceMapGeneration"];
export type ReadinessGap = Schemas["ReadinessGaps"]["items"][number];

export const SECTIONS = ["Monitoring sources", "Service map", "Readiness gaps"];

export const IMPORT_NOTE =
  "An import replaces the service map used for new alerts. Incidents keep the components their alerts were matched to.";

export const NO_GAPS = "No readiness gaps.";

const HEALTH: Record<string, string> = {
  healthy: "Healthy",
  stale: "Stale",
  disconnected: "Disconnected",
};

export function healthName(health: string): string {
  return HEALTH[health] ?? "";
}

/** "last contact {age} ago" (DC-U-07 rule (2)) or "no contact yet". */
export function contactText(lastContactAt: string | null, now: number): string {
  if (lastContactAt === null) {
    return "no contact yet";
  }
  const seconds = Math.max(
    0,
    Math.floor((now - Date.parse(lastContactAt)) / 1000),
  );
  return `last contact ${duration(seconds)} ago`;
}

export function thresholdsText(source: SetupSource): string {
  return (
    `Stale after ${duration(source.stale_after_s)} without contact.` +
    ` Disconnected after ${duration(source.disconnected_after_s)} without contact or after a failed test.` +
    ` Tested every ${duration(source.health_check_interval_s)}.`
  );
}

/** "{services} services, {components} components, {identity_keys} identity keys, {dependencies} dependencies" */
export function countsText(counts: ServiceMapGeneration["counts"]): string {
  return [
    count(counts.services, "service", "services"),
    count(counts.components, "component", "components"),
    count(counts.identity_keys, "identity key", "identity keys"),
    count(counts.dependencies, "dependency", "dependencies"),
  ].join(", ");
}

/** The importer (DC-U-06): a user's display name, a module as "{product} (automatic)". */
export function importerText(
  generation: ServiceMapGeneration,
  product: string,
): string {
  return generation.imported_by.kind === "module"
    ? `${product} (automatic)`
    : (generation.imported_by.display_name ?? "");
}

export function importedText(generation: ServiceMapGeneration): string {
  return `Imported generation ${generation.generation}: ${countsText(generation.counts)}.`;
}

/** "The file was not imported. {n} {problem or problems}:" */
export function refusalHeading(problems: number): string {
  return `The file was not imported. ${count(problems, "problem", "problems")}:`;
}

/** A readiness gap's line (DC-TX-11). */
export function gapText(gap: ReadinessGap): string {
  switch (gap.gap_type) {
    case "server_without_owner":
      return `${gap.name} (${gap.key}): server with no owner`;
    case "service_without_criticality":
      return `${gap.name} (${gap.key}): service with no criticality`;
    case "source_not_healthy":
      return `${gap.name}: source not healthy`;
  }
}
