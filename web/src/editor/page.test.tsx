import { renderToStaticMarkup } from "react-dom/server";
import { expect, it } from "vitest";
import { ApiFailure } from "../api/client";
import { topicQueries } from "../live/useLiveTopics";
import { CONTENT } from "../test/content";
import { DRAFT_ID, STEP_TYPES, withDraft, workflow } from "../test/editor";
import { textOf } from "../test/render";
import { setLabel } from "./commands";
import { EditorView, REFUSAL_TEXT, type EditorViewProps } from "./EditorView";
import { TOPICS } from "./queries";
import { changed, hasUnsavedChanges } from "./session";
import type { TopBarProps } from "./TopBar";
import { failureText, nextSession } from "./WorkflowPage";

const noop = () => {};
const NAMES = new Map(STEP_TYPES.map((t) => [t.type, t.display_name]));

function bar(over: Partial<TopBarProps> = {}): TopBarProps {
  return {
    name: "Incident handling",
    activeNumber: 1,
    revision: null,
    unsaved: false,
    canEdit: true,
    starting: false,
    editFailure: null,
    saving: false,
    savedRevision: null,
    saveFailure: null,
    canUndo: false,
    canRedo: false,
    onEditDraft: noop,
    onSave: noop,
    onUndo: noop,
    onRedo: noop,
    onAutoLayout: noop,
    onZoomIn: noop,
    onZoomOut: noop,
    onFit: noop,
    ...over,
  };
}

function view(over: Partial<EditorViewProps> = {}): string {
  return renderToStaticMarkup(
    <EditorView
      state="ready"
      failure={null}
      onTryAgain={noop}
      bar={bar()}
      base={null}
      refused={false}
      typeNames={NAMES}
      canvas={<div data-testid="canvas" />}
      panel={null}
      {...over}
    />,
  );
}

const editingBar = (over: Partial<TopBarProps> = {}) =>
  bar({ revision: 1, ...over });
const buttons = (html: string) =>
  [...html.matchAll(/<button\b([^>]*)>([^<]*)<\/button>/g)].map(
    (m) => `${m[2]}${m[1].includes("disabled") ? " (disabled)" : ""}`,
  );

it("DC-S06-01 the page heading Workflow", () => {
  expect(view()).toMatch(/^<h1>Workflow<\/h1>/);
  expect(view({ state: "loading", bar: null })).toMatch(/^<h1>Workflow<\/h1>/);
});

it("DC-S06-02 Viewing and Editing modes and the banner", () => {
  const viewing = view();
  expect(viewing).not.toContain('data-testid="palette"');
  expect(textOf(viewing)).not.toContain("Draft based on");
  expect(viewing).toContain('data-palette="false"');
  const editing = view({ base: 1, bar: editingBar() });
  expect(textOf(editing)).toContain(
    "Draft based on version 1. Version 1 stays active until you publish.",
  );
  const palette = [
    ...editing.matchAll(/data-step-type="([^"]+)"[^>]*>([^<]+)</g),
  ].map((m) => m[2]);
  expect(palette).toEqual([
    "Trigger",
    "Condition",
    "Diagnostic",
    "AI task",
    "Approval",
    "Action",
    "Recovery check",
    "Escalation",
    "Notification",
    "Ticket",
    "Wait",
  ]);
  expect(editing).toContain('draggable="true"');
  // An open draft and edit_workflow: Editing mode; no draft: Viewing mode.
  expect(nextSession(null, workflow(), true)).toBeNull();
  const opened = nextSession(null, withDraft(3), true)!;
  expect(opened.draftId).toBe(DRAFT_ID);
  expect(opened.revision).toBe(3);
  expect(opened.content).toEqual(CONTENT);
  // A re-read without an open draft ends the session; another draft opens it.
  expect(nextSession(opened, workflow(), true)).toBeNull();
  const other = withDraft(1);
  other.draft = { ...other.draft!, id: "00000000-0000-4000-8000-000000000099" };
  expect(nextSession(opened, other, true)!.draftId).toBe(other.draft.id);
});

it("DC-S06-03 the top bar of each mode", () => {
  const viewing = renderToStaticMarkup(<EditorView {...props()} />);
  function props(): EditorViewProps {
    return {
      state: "ready",
      failure: null,
      onTryAgain: noop,
      bar: bar(),
      base: null,
      refused: false,
      typeNames: NAMES,
      canvas: null,
      panel: null,
    };
  }
  expect(textOf(viewing)).toContain(
    "Workflow: Incident handlingActive: version 1Edit draft+−Fit",
  );
  expect(buttons(viewing)).toEqual(["Edit draft", "+", "−", "Fit"]);
  expect(viewing).toContain('aria-label="Zoom in"');
  expect(viewing).toContain('aria-label="Zoom out"');
  const editing = view({
    base: 1,
    bar: editingBar({ revision: 2, unsaved: true, canUndo: true }),
  });
  expect(textOf(editing)).toContain(
    "Workflow: Incident handlingActive: version 1Draft revision 2Unsaved changesSave draftUndoRedoAuto layout+−Fit",
  );
  expect(buttons(editing)).toEqual([
    "Save draft",
    "Undo",
    "Redo (disabled)",
    "Auto layout",
    "+",
    "−",
    "Fit",
  ]);
  const clean = view({ base: 1, bar: editingBar({ saving: true }) });
  expect(textOf(clean)).not.toContain("Unsaved changes");
  expect(buttons(clean).slice(0, 3)).toEqual([
    "Save draft (disabled)",
    "Undo (disabled)",
    "Redo (disabled)",
  ]);
  // "Unsaved changes" exactly while the content differs from the saved revision's.
  const session = nextSession(null, withDraft(1), true)!;
  expect(hasUnsavedChanges(session)).toBe(false);
  const edited = changed(
    session,
    "label",
    setLabel(session.content, "s-trigger", "X"),
  );
  expect(hasUnsavedChanges(edited)).toBe(true);
});

it("DC-U-05 a viewer without edit_workflow has no Edit draft, palette or editable panel", () => {
  expect(nextSession(null, withDraft(1), false)).toBeNull();
  const html = view({ bar: bar({ canEdit: false }) });
  expect(buttons(html)).toEqual(["+", "−", "Fit"]);
  expect(html).not.toContain('data-testid="palette"');
  expect(
    failureText(
      "edit draft",
      new ApiFailure(
        403,
        "forbidden",
        "You do not have permission to do this.",
      ),
    ),
  ).toBe("You do not have permission to do this.");
});

it("DC-U-09 loading, error and Could not save draft", () => {
  expect(textOf(view({ state: "loading", bar: null }))).toBe(
    "WorkflowLoading…",
  );
  expect(
    textOf(view({ state: "failed", failure: "No connection.", bar: null })),
  ).toBe("WorkflowCould not load this page. No connection.Try again");
  const reason = failureText(
    "save draft",
    new ApiFailure(400, "bad_request", "The request is not valid."),
  );
  expect(reason).toBe("Could not save draft. The request is not valid.");
  const html = view({ base: 1, bar: editingBar({ saveFailure: reason }) });
  expect(textOf(html)).toContain(
    "Save draftCould not save draft. The request is not valid.Undo",
  );
  expect(
    failureText("edit draft", new ApiFailure(0, null, "No connection.")),
  ).toBe("Could not edit draft. No connection.");
  const edit = view({
    bar: bar({ editFailure: "Could not edit draft. No connection." }),
  });
  expect(textOf(edit)).toContain(
    "Edit draftCould not edit draft. No connection.+",
  );
});

it("DC-S06-11 Draft saved and the refusal of an old revision", () => {
  const html = view({
    base: 1,
    bar: editingBar({ revision: 2, savedRevision: 2 }),
  });
  expect(textOf(html)).toContain("Save draftDraft saved (revision 2).Undo");
  const refused = view({ base: 1, bar: editingBar(), refused: true });
  expect(REFUSAL_TEXT).toBe(
    "This draft was saved in another window. Reload to continue.",
  );
  expect(textOf(refused)).toContain(
    "until you publish.This draft was saved in another window. Reload to continue.",
  );
});

it("AR-W-02 a workflow notice re-reads the workflow and keeps the canvas in Editing mode", () => {
  expect(TOPICS).toEqual(["workflow"]);
  expect(topicQueries("workflow")).toEqual([
    ["workflow"],
    ["workflow-versions"],
  ]);
  const session = nextSession(null, withDraft(1), true)!;
  const edited = changed(
    session,
    "label",
    setLabel(session.content, "s-trigger", "Edited"),
  );
  const reread = withDraft(1, 2);
  const kept = nextSession(edited, reread, true);
  expect(kept).toBe(edited);
  expect(kept!.content.steps[0].label).toBe("Edited");
  const html = view({ base: 1, bar: editingBar({ activeNumber: 2 }) });
  expect(textOf(html)).toContain("Active: version 2");
  expect(textOf(html)).toContain(
    "Draft based on version 1. Version 2 stays active until you publish.",
  );
});
