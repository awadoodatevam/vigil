// Publish, its confirmation and the controls of P-45 in the top bar (P-45 spec Section 7).
import { renderToStaticMarkup } from "react-dom/server";
import { expect, it } from "vitest";
import { ApiFailure } from "../api/client";
import { ConfirmDialog } from "../dialog/ConfirmDialog";
import dialogStyles from "../dialog/dialog.module.css";
import { VERSIONS, withDraft, workflow } from "../test/editor";
import { buttons } from "../test/markup";
import { render, textOf } from "../test/render";
import styles from "./editor.module.css";
import { EditorView } from "./EditorView";
import { TopBar, type TopBarProps } from "./TopBar";
import { VersionsPanel } from "./VersionsPanel";
import {
  failureText,
  nextSession,
  publishedText,
  publishQuestion,
  rollbackQuestion,
  rolledBackText,
} from "./WorkflowPage";

const noop = () => {};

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
    onTestReplay: noop,
    publish: { publishing: false, failure: null, onPublish: noop },
    versions: { open: false, onToggle: noop },
    ...over,
  };
}

const top = (over: Partial<TopBarProps> = {}) =>
  renderToStaticMarkup(<TopBar {...bar(over)} />);
const disabled = (html: string) =>
  [...html.matchAll(/<button\b([^>]*)>([^<]*)<\/button>/g)]
    .filter((m) => m[1].includes("disabled"))
    .map((m) => m[2]);

const dialog = (question: string, confirm: string) =>
  renderToStaticMarkup(
    <ConfirmDialog
      question={question}
      confirmLabel={confirm}
      tone="primary"
      open={false}
      onConfirm={noop}
      onCancel={noop}
    />,
  );

const versionsPanel = (canRollBack: boolean) =>
  render(
    <VersionsPanel
      state="ready"
      failure={null}
      onTryAgain={noop}
      versions={VERSIONS}
      product="Techfinity"
      canRollBack={canRollBack}
      rollingBack={false}
      rollbackFailure={null}
      onRollBack={noop}
      onClose={noop}
    />,
  );

it("DC-S06-14 Publish asks first and returns to Viewing mode on the new version", () => {
  // The question names the active version's number plus one.
  expect(publishQuestion(2)).toBe(
    "Publish the draft as version 2? New incidents will follow version 2. Runs that have started stay on their version.",
  );
  expect(publishedText(2)).toBe("Version 2 published.");
  // After the publish the re-read of AR-I-40 has no open draft: the session ends (Viewing mode on version 2).
  const session = nextSession(null, withDraft(2), true)!;
  expect(nextSession(session, workflow(), true)).toBeNull();
  const viewing = renderToStaticMarkup(
    <EditorView
      state="ready"
      failure={null}
      onTryAgain={noop}
      bar={bar({ activeNumber: 2 })}
      base={null}
      refused={false}
      typeNames={new Map()}
      canvas={null}
      panel={null}
      success={publishedText(2)}
    />,
  );
  expect(textOf(viewing)).toContain(
    "Active: version 2Edit draftTest replayVersions+−FitVersion 2 published.",
  );
  expect(viewing).toContain(
    `<p class="${styles.success}" role="status">Version 2 published.</p>`,
  );
  expect(textOf(viewing)).not.toContain("Draft based on");
  // A failure other than the refusals: "Could not publish. {reason}" under "Publish".
  const failure = failureText(
    "publish",
    new ApiFailure(0, null, "No connection."),
  );
  expect(failure).toBe("Could not publish. No connection.");
  expect(
    textOf(
      top({
        revision: 2,
        publish: { publishing: false, failure, onPublish: noop },
      }),
    ),
  ).toContain("PublishCould not publish. No connection.Versions");
});

it("DC-U-11 the Publish and Roll back questions and buttons", () => {
  const publish = dialog(publishQuestion(4), "Publish");
  expect(textOf(publish)).toBe(
    "Publish the draft as version 4? New incidents will follow version 4. Runs that have started stay on their version.CancelPublish",
  );
  expect(buttons(publish)).toEqual(["Cancel", "Publish"]);
  expect(publish).toContain(`class="${dialogStyles.primary}">Publish<`);
  expect(rollbackQuestion(1, 3)).toBe(
    "Roll back to version 1? This publishes version 3 with the content of version 1.",
  );
  const rollback = dialog(rollbackQuestion(1, 3), "Roll back");
  expect(buttons(rollback)).toEqual(["Cancel", "Roll back"]);
  expect(rollback).toContain(`class="${dialogStyles.primary}">Roll back<`);
  expect(rolledBackText(3, 1)).toBe(
    "Version 3 published (rollback to version 1).",
  );
  expect(
    failureText("roll back", new ApiFailure(0, null, "No connection.")),
  ).toBe("Could not roll back. No connection.");
});

it("DC-S06-03 Publish is disabled with Save the draft first while there are unsaved changes", () => {
  // The controls in DC-S06-03's order.
  expect(buttons(top())).toEqual([
    "Edit draft",
    "Test replay",
    "Versions",
    "+",
    "−",
    "Fit",
  ]);
  const editing = top({ revision: 2 });
  expect(buttons(editing)).toEqual([
    "Save draft",
    "Undo",
    "Redo",
    "Auto layout",
    "Test replay",
    "Publish",
    "Versions",
    "+",
    "−",
    "Fit",
  ]);
  expect(disabled(editing)).toEqual(["Undo", "Redo"]);
  expect(textOf(editing)).not.toContain("Save the draft first.");
  const unsaved = top({ revision: 2, unsaved: true });
  expect(disabled(unsaved)).toContain("Publish");
  expect(textOf(unsaved)).toContain("PublishSave the draft first.Versions");
  expect(unsaved).toContain(
    `<span class="${styles.hint}">Save the draft first.</span>`,
  );
  // Disabled while a publish runs, without the hint.
  const publishing = top({
    revision: 2,
    publish: { publishing: true, failure: null, onPublish: noop },
  });
  expect(disabled(publishing)).toContain("Publish");
  expect(textOf(publishing)).not.toContain("Save the draft first.");
  // "Versions" is pressed while its panel is open.
  expect(top()).toContain('aria-pressed="false"');
  expect(top({ versions: { open: true, onToggle: noop } })).toContain(
    'aria-pressed="true"',
  );
});

it("DC-S06-01 Test replay, Publish and Roll back only with their permissions", () => {
  // presenter (view only): "Versions" and the zoom controls.
  const viewer = top({
    canEdit: false,
    onTestReplay: undefined,
    publish: undefined,
  });
  expect(buttons(viewer)).toEqual(["Versions", "+", "−", "Fit"]);
  // edit_workflow without run_test_replay and publish_workflow.
  expect(
    buttons(top({ revision: 2, onTestReplay: undefined, publish: undefined })),
  ).toEqual([
    "Save draft",
    "Undo",
    "Redo",
    "Auto layout",
    "Versions",
    "+",
    "−",
    "Fit",
  ]);
  // "Roll back to this version" only with publish_workflow, on every version that is not active.
  expect(
    buttons(versionsPanel(true)).filter(
      (b) => b === "Roll back to this version",
    ),
  ).toHaveLength(2);
  expect(textOf(versionsPanel(false))).not.toContain(
    "Roll back to this version",
  );
  // A refusal of the server: "You do not have permission to do this."
  const forbidden = new ApiFailure(
    403,
    "forbidden",
    "You do not have permission to do this.",
  );
  for (const action of ["publish", "roll back", "start"]) {
    expect(failureText(action, forbidden)).toBe(
      "You do not have permission to do this.",
    );
  }
});
