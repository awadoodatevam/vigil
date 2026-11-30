// The editor's content (DC-S06-01 to DC-S06-11, VD-L-07, VD-S-10; P-37 spec Sections 6.4 to 6.7): the page heading,
// the top bar, the banner and the refusal, then the editor row (palette in Editing mode, canvas, panel while exactly one
// step is selected); Loading in a card while the first reads run, PageError when one fails. P-45 (VD-L-08): under the top
// bar the success notice, the publish refusal and the Problems list before the banner; the Versions panel in the right
// column in place of the parameter panel; the test replay panel under the editor row.
import type { ReactNode } from "react";
import type { StepType } from "../api/types";
import { stepTypeName } from "../format/names";
import { Loading, PageError } from "../states/states";
import { PALETTE } from "./content";
import { STEP_TYPE_DATA } from "./EditorCanvas";
import styles from "./editor.module.css";
import { TopBar, type TopBarProps } from "./TopBar";

/** "Draft based on version {base}. Version {active} stays active until you publish." (DC-S06-02) */
export function bannerText(base: number, active: number): string {
  return `Draft based on version ${base}. Version ${active} stays active until you publish.`;
}

export const REFUSAL_TEXT =
  "This draft was saved in another window. Reload to continue.";

export interface EditorViewProps {
  state: "loading" | "failed" | "ready";
  failure: string | null;
  onTryAgain: () => void;
  bar: TopBarProps | null;
  /** Editing mode: the draft's base version number. */
  base: number | null;
  /** The refusal of an old revision (DC-S06-11), until the screen is re-read. */
  refused: boolean;
  /** The step type display names of AR-I-41, in palette order. */
  typeNames: ReadonlyMap<string, string>;
  canvas: ReactNode;
  panel: ReactNode | null;
  /** "Version {n} published." or the rollback's (VD-C-41). */
  success?: string | null;
  /** The message of a Publish refused for violations, a warning notice. */
  publishRefusal?: string | null;
  /** The Problems list (VD-C-36), when there are problems. */
  problems?: ReactNode | null;
  /** The Versions panel (VD-C-40), shown in place of the parameter panel while it is open. */
  versions?: ReactNode | null;
  /** The test replay panel (VD-C-39). */
  replay?: ReactNode | null;
}

export function Palette({ names }: { names: ReadonlyMap<string, string> }) {
  return (
    <div className={styles.palette} data-testid="palette">
      {PALETTE.map((type: StepType) => (
        <div
          key={type}
          className={styles.item}
          draggable
          data-step-type={type}
          onDragStart={(event) => {
            event.dataTransfer.setData(STEP_TYPE_DATA, type);
            event.dataTransfer.effectAllowed = "copy";
          }}
        >
          {names.get(type) ?? stepTypeName(type)}
        </div>
      ))}
    </div>
  );
}

export function EditorView(props: EditorViewProps) {
  if (props.state === "failed") {
    return (
      <>
        <h1>Workflow</h1>
        <PageError reason={props.failure ?? ""} onTryAgain={props.onTryAgain} />
      </>
    );
  }
  if (props.state === "loading" || props.bar === null) {
    return (
      <>
        <h1>Workflow</h1>
        <div className={styles.loadingCard}>
          <Loading />
        </div>
      </>
    );
  }
  const editing = props.base !== null;
  const right = props.versions ?? props.panel;
  const panel = right !== null;
  return (
    <>
      <h1>Workflow</h1>
      <TopBar {...props.bar} />
      {props.success && (
        <p className={styles.success} role="status">
          {props.success}
        </p>
      )}
      {props.publishRefusal && (
        <p className={styles.refusal} role="alert">
          {props.publishRefusal}
        </p>
      )}
      {props.problems}
      {editing && (
        <p className={styles.banner}>
          {bannerText(props.base!, props.bar.activeNumber)}
        </p>
      )}
      {props.refused && (
        <p className={styles.refusal} role="alert">
          {REFUSAL_TEXT}
        </p>
      )}
      <div
        className={styles.row}
        data-palette={editing ? "true" : "false"}
        data-panel={panel ? "true" : "false"}
      >
        {editing && <Palette names={props.typeNames} />}
        {props.canvas}
        {right}
      </div>
      {props.replay}
    </>
  );
}
