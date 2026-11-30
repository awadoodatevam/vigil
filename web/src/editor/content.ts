// The editor's content (DM-V-05; P-37 spec Sections 6.3 and 6.5): the stored form of P-35, the defaults of a step added
// from the palette (DC-TX-05) and its new step id (DC-S06-04, CTX-D-105 (3)).
import type { StepType } from "../api/types";
import type { ContentConnection, RunContent } from "../canvas/graph";
import { STEP_TYPES } from "../canvas/nodes";
import type { ContentStep } from "../canvas/summaries";
import { aiTaskName } from "../format/names";

export type EditorContent = RunContent;
export type { ContentConnection, ContentStep };

/** The palette's order, DM Section 9 (DC-S06-04). */
export const PALETTE: readonly StepType[] = STEP_TYPES;

const DEFAULTS: Record<
  StepType,
  { label: string; parameters: Record<string, unknown> }
> = {
  trigger: {
    label: "Incident created or reopened",
    parameters: { event: "incident_created_or_reopened" },
  },
  condition: {
    label: "Condition",
    parameters: { branches: [{ label: "branch-1", comparisons: [] }] },
  },
  diagnostic: {
    label: "Diagnostics",
    parameters: { target: "hypothesis_component" },
  },
  ai_task: { label: "", parameters: { task: "SL-T-1" } },
  approval: { label: "Approval", parameters: { expiry: 900 } },
  action: { label: "Run approved action", parameters: {} },
  recovery_check: { label: "Verify recovery", parameters: { max_wait: 300 } },
  escalation: {
    label: "Escalation",
    parameters: { mode: "wait_for_acknowledgement", timer: 600 },
  },
  notification: { label: "Notify", parameters: { recipients: ["owner_team"] } },
  ticket: { label: "Ticket", parameters: { operation: "create" } },
  wait: {
    label: "Wait",
    parameters: {
      mode: "duration",
      duration: 60,
      event: "incident_acknowledged",
      timeout: 600,
    },
  },
};

/** A new step of the type with the defaults of DC-TX-05; an AI task is labelled with its task's display name. */
export function newStep(
  type: StepType,
  stepId: string,
  position: { x: number; y: number },
): ContentStep {
  const defaults = DEFAULTS[type];
  const parameters = structuredClone(defaults.parameters);
  return {
    step_id: stepId,
    type,
    label:
      type === "ai_task" ? aiTaskName(String(parameters.task)) : defaults.label,
    position: { x: Math.round(position.x), y: Math.round(position.y) },
    parameters,
  };
}

/** Fills the array with random bytes (crypto.getRandomValues in the browser). */
export type RandomBytes = (bytes: Uint8Array) => void;

const browserRandom: RandomBytes = (bytes) => {
  crypto.getRandomValues(bytes);
};

/** "s-" and 8 lowercase hexadecimal characters, drawn again while it is one of the used ids (DC-S06-04). */
export function newStepId(
  used: ReadonlySet<string>,
  random: RandomBytes = browserRandom,
): string {
  for (;;) {
    const bytes = new Uint8Array(4);
    random(bytes);
    const id = `s-${[...bytes].map((b) => b.toString(16).padStart(2, "0")).join("")}`;
    if (!used.has(id)) {
      return id;
    }
  }
}

/** Every step id of the draft, of the active version and of any change list line of AR-I-42 (CTX-D-105 (3)). */
export function usedStepIds(
  draft: EditorContent,
  active: EditorContent,
  versions: readonly { change_list: readonly { step_id: string }[] }[],
): Set<string> {
  const used = new Set<string>();
  for (const step of [...draft.steps, ...active.steps]) {
    used.add(step.step_id);
  }
  for (const version of versions) {
    for (const line of version.change_list) {
      used.add(line.step_id);
    }
  }
  return used;
}

/** The content as AR-I-40 answers it, in the editor's type (the generated type leaves step types open). */
export function contentOf(content: {
  steps: readonly unknown[];
  connections: readonly unknown[];
}): EditorContent {
  return structuredClone(content) as unknown as EditorContent;
}

/** The stored form (P-35 Section 6.3 item 5): whole positions, a `null` parameter value left out. */
export function storedForm(content: EditorContent): EditorContent {
  return {
    steps: content.steps.map((step) => ({
      step_id: step.step_id,
      type: step.type,
      label: step.label,
      position: {
        x: Math.round(step.position.x),
        y: Math.round(step.position.y),
      },
      parameters: Object.fromEntries(
        Object.entries(step.parameters).filter(
          ([, value]) => value !== null && value !== undefined,
        ),
      ),
    })),
    connections: content.connections.map((connection) => ({
      from_step_id: connection.from_step_id,
      from_output: connection.from_output,
      to_step_id: connection.to_step_id,
    })),
  };
}

/** Equality of JSON values, object properties in any order. */
export function sameValue(a: unknown, b: unknown): boolean {
  if (a === b) {
    return true;
  }
  if (Array.isArray(a) || Array.isArray(b)) {
    return (
      Array.isArray(a) &&
      Array.isArray(b) &&
      a.length === b.length &&
      a.every((item, k) => sameValue(item, b[k]))
    );
  }
  if (typeof a === "object" && typeof b === "object" && a && b) {
    const left = a as Record<string, unknown>;
    const right = b as Record<string, unknown>;
    const keys = Object.keys(left);
    return (
      keys.length === Object.keys(right).length &&
      keys.every(
        (key) => Object.hasOwn(right, key) && sameValue(left[key], right[key]),
      )
    );
  }
  return false;
}

/** Whether two contents are equal as values in their stored form ("Unsaved changes", Section 6.3 item 3). */
export function sameContent(a: EditorContent, b: EditorContent): boolean {
  return sameValue(storedForm(a), storedForm(b));
}

/** The edge id of a connection: one connection per (from_step_id, from_output) (DM-V-05). */
export function connectionId(connection: ContentConnection): string {
  return `${connection.from_step_id}--${connection.from_output}`;
}
