// The editor's changes and the undo stack (DC-S06-09, AR-W-05; P-37 spec Section 6.3 item 2): every change is a command
// with a forward and a backward patch of the content; the stack keeps the latest 100 changes.
import {
  connectionId,
  type ContentConnection,
  type ContentStep,
  type EditorContent,
} from "./content";

/** The kinds of change (complete list, DC-S06-09). */
export type ChangeKind =
  | "add_step"
  | "delete_selection"
  | "move"
  | "connect"
  | "replace_connection"
  | "label"
  | "parameter"
  | "auto_layout";

/** One splice of a list: at `index`, `remove` items are replaced by `insert`. */
export interface Splice<T> {
  index: number;
  remove: number;
  insert: T[];
}

/** A patch of the content: at most one splice of each list. */
export interface Patch {
  steps: Splice<ContentStep> | null;
  connections: Splice<ContentConnection> | null;
}

export interface Command {
  kind: ChangeKind;
  forward: Patch;
  backward: Patch;
}

/** The splices from `before` to `after` and back: the items between the common start and the common end. */
function splices<T>(
  before: readonly T[],
  after: readonly T[],
): [Splice<T> | null, Splice<T> | null] {
  let start = 0;
  while (
    start < before.length &&
    start < after.length &&
    before[start] === after[start]
  ) {
    start++;
  }
  let end = 0;
  while (
    end < before.length - start &&
    end < after.length - start &&
    before[before.length - 1 - end] === after[after.length - 1 - end]
  ) {
    end++;
  }
  if (start === before.length && start === after.length) {
    return [null, null];
  }
  const removed = before.slice(start, before.length - end);
  const inserted = after.slice(start, after.length - end);
  return [
    { index: start, remove: removed.length, insert: [...inserted] },
    { index: start, remove: inserted.length, insert: [...removed] },
  ];
}

/** The command that changes `before` into `after`; null when nothing changed. */
export function commandOf(
  kind: ChangeKind,
  before: EditorContent,
  after: EditorContent,
): Command | null {
  const [stepsForward, stepsBackward] = splices(before.steps, after.steps);
  const [connectionsForward, connectionsBackward] = splices(
    before.connections,
    after.connections,
  );
  if (stepsForward === null && connectionsForward === null) {
    return null;
  }
  return {
    kind,
    forward: { steps: stepsForward, connections: connectionsForward },
    backward: { steps: stepsBackward, connections: connectionsBackward },
  };
}

function spliced<T>(list: readonly T[], splice: Splice<T> | null): T[] {
  if (splice === null) {
    return [...list];
  }
  const copy = [...list];
  copy.splice(splice.index, splice.remove, ...splice.insert);
  return copy;
}

export function applyPatch(
  content: EditorContent,
  patch: Patch,
): EditorContent {
  return {
    steps: spliced(content.steps, patch.steps),
    connections: spliced(content.connections, patch.connections),
  };
}

/** The latest changes; at most 100 are kept (AR-W-05). */
export const STACK_SIZE = 100;

export interface UndoStack {
  done: readonly Command[];
  undone: readonly Command[];
}

export const EMPTY_STACK: UndoStack = { done: [], undone: [] };

/** A new change: the changes that could be redone are dropped; the oldest beyond 100 too. */
export function pushed(stack: UndoStack, command: Command): UndoStack {
  return {
    done: [...stack.done, command].slice(-STACK_SIZE),
    undone: [],
  };
}

export function undo(
  stack: UndoStack,
  content: EditorContent,
): { stack: UndoStack; content: EditorContent } | null {
  const command = stack.done.at(-1);
  if (command === undefined) {
    return null;
  }
  return {
    stack: {
      done: stack.done.slice(0, -1),
      undone: [...stack.undone, command],
    },
    content: applyPatch(content, command.backward),
  };
}

export function redo(
  stack: UndoStack,
  content: EditorContent,
): { stack: UndoStack; content: EditorContent } | null {
  const command = stack.undone.at(-1);
  if (command === undefined) {
    return null;
  }
  return {
    stack: {
      done: [...stack.done, command],
      undone: stack.undone.slice(0, -1),
    },
    content: applyPatch(content, command.forward),
  };
}

// The changes (Section 6.3 item 2), each a new content from the old one.

export function addStep(
  content: EditorContent,
  step: ContentStep,
): EditorContent {
  return { steps: [...content.steps, step], connections: content.connections };
}

/** Deletes the steps, their connections and the connections selected (by connectionId). */
export function deleteSelection(
  content: EditorContent,
  stepIds: ReadonlySet<string>,
  connectionIds: ReadonlySet<string>,
): EditorContent {
  return {
    steps: content.steps.filter((step) => !stepIds.has(step.step_id)),
    connections: content.connections.filter(
      (connection) =>
        !stepIds.has(connection.from_step_id) &&
        !stepIds.has(connection.to_step_id) &&
        !connectionIds.has(connectionId(connection)),
    ),
  };
}

/** New positions of steps, rounded to whole numbers; an unchanged step stays the same object. */
export function moveSteps(
  content: EditorContent,
  positions: ReadonlyMap<string, { x: number; y: number }>,
): EditorContent {
  return {
    steps: content.steps.map((step) => {
      const position = positions.get(step.step_id);
      if (position === undefined) {
        return step;
      }
      const x = Math.round(position.x);
      const y = Math.round(position.y);
      return x === step.position.x && y === step.position.y
        ? step
        : { ...step, position: { x, y } };
    }),
    connections: content.connections,
  };
}

/** Connects an output; an output with a connection has it replaced in place ("replace_connection"). */
export function connect(
  content: EditorContent,
  connection: ContentConnection,
): { kind: ChangeKind; content: EditorContent } {
  const id = connectionId(connection);
  const index = content.connections.findIndex((c) => connectionId(c) === id);
  if (index < 0) {
    return {
      kind: "connect",
      content: {
        steps: content.steps,
        connections: [...content.connections, { ...connection }],
      },
    };
  }
  const connections = [...content.connections];
  connections[index] = { ...connection };
  return {
    kind: "replace_connection",
    content: { steps: content.steps, connections },
  };
}

function changeStep(
  content: EditorContent,
  stepId: string,
  change: (step: ContentStep) => ContentStep,
): EditorContent {
  return {
    steps: content.steps.map((step) =>
      step.step_id === stepId ? change(step) : step,
    ),
    connections: content.connections,
  };
}

export function setLabel(
  content: EditorContent,
  stepId: string,
  label: string,
): EditorContent {
  return changeStep(content, stepId, (step) => ({ ...step, label }));
}

/** Sets a parameter; `undefined` leaves it out (the stored form has no `null` value). */
export function setParameter(
  content: EditorContent,
  stepId: string,
  name: string,
  value: unknown,
): EditorContent {
  return changeStep(content, stepId, (step) => {
    const parameters = { ...step.parameters };
    if (value === undefined || value === null) {
      delete parameters[name];
    } else {
      parameters[name] = value;
    }
    return { ...step, parameters };
  });
}

/**
 * Sets a Condition's branches in one change and keeps its connections to existing outputs: a connection from a
 * renamed branch follows the new name; one from a removed branch is removed (a save refuses a connection from an
 * output the step does not have, P-35 Section 6.3 item 4).
 */
export function setBranches(
  content: EditorContent,
  stepId: string,
  branches: readonly { label: string }[],
  renamed: { from: string; to: string } | null = null,
): EditorContent {
  const changed = setParameter(content, stepId, "branches", branches);
  const labels = new Set([
    ...branches.map((branch) => branch.label),
    "otherwise",
  ]);
  return {
    steps: changed.steps,
    connections: changed.connections.flatMap((connection) => {
      if (
        connection.from_step_id !== stepId ||
        labels.has(connection.from_output)
      ) {
        return [connection];
      }
      if (renamed !== null && connection.from_output === renamed.from) {
        return [{ ...connection, from_output: renamed.to }];
      }
      return [];
    }),
  };
}
