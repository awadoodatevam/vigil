// The editor's top bar (DC-S06-03, VD-C-30, VD-C-35; P-37 spec Section 6.4 item 2, P-45 spec Section 6.3): "Workflow:
// {name}"; "Active: version {n}"; in Editing mode "Draft revision {r}" and "Unsaved changes"; then the controls of each
// mode, with their action-failed lines and the save feedback. "Test replay", "Publish" and "Versions" are shown when
// their props are given (the viewer's permissions). In Editing mode the controls stand on a second row of their own
// (VD-C-30 v1.7), so the bar keeps one height while the texts of the first row come and go.
import { Refused } from "./inputs";
import styles from "./editor.module.css";

export interface TopBarProps {
  name: string;
  activeNumber: number;
  /** The draft's revision in Editing mode; null in Viewing mode. */
  revision: number | null;
  unsaved: boolean;
  /** Viewing mode with `edit_workflow`: "Edit draft". */
  canEdit: boolean;
  starting: boolean;
  /** The line under "Edit draft" when it failed. */
  editFailure: string | null;
  saving: boolean;
  /** "Draft saved (revision {r})." for 5 s after a save. */
  savedRevision: number | null;
  /** The line under "Save draft" when it failed. */
  saveFailure: string | null;
  canUndo: boolean;
  canRedo: boolean;
  onEditDraft: () => void;
  onSave: () => void;
  onUndo: () => void;
  onRedo: () => void;
  onAutoLayout: () => void;
  onZoomIn: () => void;
  onZoomOut: () => void;
  onFit: () => void;
  /** `run_test_replay`: "Test replay" (both modes). */
  onTestReplay?: () => void;
  /** Editing mode with `publish_workflow`: "Publish", disabled while there are unsaved changes or a publish runs. */
  publish?: {
    publishing: boolean;
    /** The line under "Publish" when it failed. */
    failure: string | null;
    onPublish: () => void;
  };
  /** "Versions" (both modes), pressed while its panel is open. */
  versions?: { open: boolean; onToggle: () => void };
}

export function TopBar(props: TopBarProps) {
  const editing = props.revision !== null;
  return (
    <div className={styles.topBar} data-testid="top-bar">
      <h2 className={styles.name}>Workflow: {props.name}</h2>
      <span className={styles.meta}>Active: version {props.activeNumber}</span>
      {editing && (
        <span className={styles.meta}>Draft revision {props.revision}</span>
      )}
      {editing && props.unsaved && (
        <span className={styles.unsaved}>Unsaved changes</span>
      )}
      <div
        className={styles.controls}
        data-own-row={editing ? "true" : undefined}
      >
        {!editing && props.canEdit && (
          <div className={styles.control}>
            <button
              type="button"
              className={styles.primary}
              disabled={props.starting}
              onClick={props.onEditDraft}
            >
              Edit draft
            </button>
            <Refused message={props.editFailure} />
          </div>
        )}
        {editing && (
          <>
            <div className={styles.control}>
              <span className={styles.saveRow}>
                <button
                  type="button"
                  className={styles.primary}
                  disabled={props.saving}
                  onClick={props.onSave}
                >
                  Save draft
                </button>
                {props.savedRevision !== null && (
                  <span className={styles.savedText} role="status">
                    Draft saved (revision {props.savedRevision}).
                  </span>
                )}
              </span>
              <Refused message={props.saveFailure} />
            </div>
            <button
              type="button"
              className={styles.small}
              disabled={!props.canUndo}
              onClick={props.onUndo}
            >
              Undo
            </button>
            <button
              type="button"
              className={styles.small}
              disabled={!props.canRedo}
              onClick={props.onRedo}
            >
              Redo
            </button>
            <button
              type="button"
              className={styles.small}
              onClick={props.onAutoLayout}
            >
              Auto layout
            </button>
          </>
        )}
        {props.onTestReplay && (
          <button
            type="button"
            className={styles.small}
            onClick={props.onTestReplay}
          >
            Test replay
          </button>
        )}
        {editing && props.publish && (
          <div className={styles.control}>
            <span className={styles.saveRow}>
              <button
                type="button"
                className={styles.primary}
                disabled={props.unsaved || props.publish.publishing}
                onClick={props.publish.onPublish}
              >
                Publish
              </button>
              {props.unsaved && (
                <span className={styles.hint}>Save the draft first.</span>
              )}
            </span>
            <Refused message={props.publish.failure} />
          </div>
        )}
        {props.versions && (
          <button
            type="button"
            className={styles.small}
            aria-pressed={props.versions.open}
            onClick={props.versions.onToggle}
          >
            Versions
          </button>
        )}
        <button
          type="button"
          className={styles.small}
          aria-label="Zoom in"
          onClick={props.onZoomIn}
        >
          +
        </button>
        <button
          type="button"
          className={styles.small}
          aria-label="Zoom out"
          onClick={props.onZoomOut}
        >
          −
        </button>
        <button type="button" className={styles.small} onClick={props.onFit}>
          Fit
        </button>
      </div>
    </div>
  );
}
