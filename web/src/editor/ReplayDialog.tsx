// The test replay dialog (DC-S06-13, VD-C-38; P-45 spec Section 6.5): "Incident" — the incidents AR-I-47 answers as
// "{number} {title}", newest first, the first chosen, or "No incident can be replayed yet."; "Workflow" — "Current draft
// (revision {r})" when a draft is open (disabled with "Save the draft first." while there are unsaved changes), then
// every version as "Version {n}", newest first; "Cancel" and "Start". It is mounted while it is open.
import { useEffect, useRef, useState } from "react";
import dialogStyles from "../dialog/dialog.module.css";
import { incidentNumber } from "../format/names";
import { Loading, PartError } from "../states/states";
import styles from "./editor.module.css";
import { Refused } from "./inputs";
import type { ReplayCandidate } from "./queries";

export const NO_INCIDENT = "No incident can be replayed yet.";
export const SAVE_FIRST = "Save the draft first.";

export type ReplaySubject =
  { kind: "draft"; revision: number } | { kind: "version"; number: number };

export interface ReplayDialogProps {
  /** The reads of AR-I-47 and AR-I-42: loading, failed (with its reason) or ready. */
  state: "loading" | "failed" | "ready";
  failure: string | null;
  onTryAgain: () => void;
  incidents: readonly ReplayCandidate[];
  /** The open draft's revision and whether the canvas has unsaved changes; null without an open draft. */
  draft: { revision: number; unsaved: boolean } | null;
  /** Every version number, newest first. */
  versions: readonly number[];
  active: number;
  starting: boolean;
  /** The refusal of DC-S06-11 or "Could not start. {reason}", under the buttons. */
  startFailure: string | null;
  onStart: (incidentId: string, subject: ReplaySubject) => void;
  onCancel: () => void;
}

/** "{number} {title}" (DC-U-06's number form). */
export function candidateText(candidate: ReplayCandidate): string {
  const number =
    candidate.number === null ? "" : incidentNumber(candidate.number);
  return [number, candidate.title ?? ""].filter((t) => t !== "").join(" ");
}

/** The workflow chosen first: the current draft when it can be chosen, otherwise the active version. */
export function firstSubject(
  draft: ReplayDialogProps["draft"],
  active: number,
): ReplaySubject {
  return draft !== null && !draft.unsaved
    ? { kind: "draft", revision: draft.revision }
    : { kind: "version", number: active };
}

const valueOf = (subject: ReplaySubject) =>
  subject.kind === "draft" ? "draft" : `version-${subject.number}`;

export function ReplayDialog(props: ReplayDialogProps) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [incident, setIncident] = useState<string | null>(null);
  const [subject, setSubject] = useState<ReplaySubject | null>(null);

  useEffect(() => {
    const element = dialog.current;
    if (element !== null && !element.open) {
      element.showModal();
    }
    return () => element?.close();
  }, []);

  const chosenIncident = incident ?? props.incidents[0]?.incident_id ?? null;
  const chosen = subject ?? firstSubject(props.draft, props.active);
  const start = () => {
    if (chosenIncident !== null) {
      props.onStart(chosenIncident, chosen);
    }
  };

  return (
    <dialog
      ref={dialog}
      className={`${dialogStyles.dialog} ${styles.replayDialog}`}
      data-testid="replay-dialog"
      onCancel={(event) => {
        event.preventDefault();
        props.onCancel();
      }}
    >
      {props.state === "loading" && <Loading />}
      {props.state === "failed" && (
        <PartError reason={props.failure ?? ""} onTryAgain={props.onTryAgain} />
      )}
      {props.state === "ready" && (
        <div className={styles.replayFields}>
          <div className={styles.field}>
            {props.incidents.length === 0 ? (
              <>
                <span className={styles.fieldLabel}>Incident</span>
                <p className={styles.noIncident}>{NO_INCIDENT}</p>
              </>
            ) : (
              <>
                <label className={styles.fieldLabel} htmlFor="replay-incident">
                  Incident
                </label>
                <select
                  id="replay-incident"
                  className={styles.input}
                  value={chosenIncident ?? ""}
                  onChange={(event) => setIncident(event.target.value)}
                >
                  {props.incidents.map((candidate) => (
                    <option
                      key={candidate.incident_id}
                      value={candidate.incident_id}
                    >
                      {candidateText(candidate)}
                    </option>
                  ))}
                </select>
              </>
            )}
          </div>
          <div className={styles.field}>
            <label className={styles.fieldLabel} htmlFor="replay-workflow">
              Workflow
            </label>
            <select
              id="replay-workflow"
              className={styles.input}
              value={valueOf(chosen)}
              onChange={(event) => {
                const value = event.target.value;
                setSubject(
                  value === "draft" && props.draft !== null
                    ? { kind: "draft", revision: props.draft.revision }
                    : {
                        kind: "version",
                        number: Number(value.slice("version-".length)),
                      },
                );
              }}
            >
              {props.draft !== null && (
                <option value="draft" disabled={props.draft.unsaved}>
                  Current draft (revision {props.draft.revision})
                </option>
              )}
              {props.versions.map((number) => (
                <option key={number} value={`version-${number}`}>
                  Version {number}
                </option>
              ))}
            </select>
            {props.draft?.unsaved && (
              <p className={styles.dialogHint}>{SAVE_FIRST}</p>
            )}
          </div>
        </div>
      )}
      <div className={dialogStyles.buttons}>
        <button
          type="button"
          className={dialogStyles.cancel}
          onClick={props.onCancel}
        >
          Cancel
        </button>
        <button
          type="button"
          className={dialogStyles.primary}
          disabled={
            props.state !== "ready" || chosenIncident === null || props.starting
          }
          onClick={start}
        >
          Start
        </button>
      </div>
      <Refused message={props.startFailure} />
    </dialog>
  );
}
