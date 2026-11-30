// The editing session (DC-S06-09, DC-S06-11; P-37 spec Sections 6.3 and 6.7): the draft's content on the canvas, the
// content of the last saved or opened revision and the undo stack. It ends when the screen is left or a re-read
// replaces the draft.
import {
  commandOf,
  EMPTY_STACK,
  pushed,
  redo,
  undo,
  type ChangeKind,
  type UndoStack,
} from "./commands";
import { sameContent, type EditorContent } from "./content";

export interface EditingSession {
  draftId: string;
  revision: number;
  /** The content of the last saved or opened revision. */
  saved: EditorContent;
  content: EditorContent;
  stack: UndoStack;
}

export function opened(
  draftId: string,
  revision: number,
  content: EditorContent,
): EditingSession {
  return { draftId, revision, saved: content, content, stack: EMPTY_STACK };
}

/** A change of the canvas: one command on the stack; nothing when the content is unchanged. */
export function changed(
  session: EditingSession,
  kind: ChangeKind,
  content: EditorContent,
): EditingSession {
  const command = commandOf(kind, session.content, content);
  return command === null
    ? session
    : { ...session, content, stack: pushed(session.stack, command) };
}

export function undone(session: EditingSession): EditingSession {
  const result = undo(session.stack, session.content);
  return result === null ? session : { ...session, ...result };
}

export function redone(session: EditingSession): EditingSession {
  const result = redo(session.stack, session.content);
  return result === null ? session : { ...session, ...result };
}

/** A successful save: the new revision with the content sent; the undo stack is kept (DC-S06-09). */
export function saved(
  session: EditingSession,
  revision: number,
  content: EditorContent,
): EditingSession {
  return { ...session, revision, saved: content };
}

/** "Unsaved changes": the canvas content differs from the last saved or opened revision's, as values. */
export function hasUnsavedChanges(session: EditingSession): boolean {
  return !sameContent(session.content, session.saved);
}
