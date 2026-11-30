// The Versions panel (DC-S06-15, DC-TX-08, SL-WE-09, VD-C-40; P-45 spec Section 6.7): every version of AR-I-42, newest
// first, each with "Version {n}" and "Active" on the active one; the origin; the publisher and the time; the change list
// lines as AR-I-42 answers them, or "First version" for version 1; with `publish_workflow`, "Roll back to this version"
// on every version that is not active. Loading and PartError in the panel.
import { use } from "react";
import badgeStyles from "../badges/badges.module.css";
import { Loading, PartError } from "../states/states";
import { TimeContext } from "../workspace/lines";
import styles from "./editor.module.css";
import { Refused } from "./inputs";
import type { WorkflowVersion } from "./queries";

/** "Seed", "Published from a draft" or "Rollback to version {m}". */
export function originText(version: WorkflowVersion): string {
  switch (version.origin) {
    case "seed":
      return "Seed";
    case "draft":
      return "Published from a draft";
    default:
      return `Rollback to version ${version.rollback_of_number ?? ""}`;
  }
}

/** The publisher (DC-U-06): a user's display name, a module as "{product} (automatic)". */
export function publisherText(
  version: WorkflowVersion,
  product: string,
): string {
  return version.published_by.kind === "module"
    ? `${product} (automatic)`
    : (version.published_by.display_name ?? "");
}

export interface VersionsPanelProps {
  state: "loading" | "failed" | "ready";
  failure: string | null;
  onTryAgain: () => void;
  /** Newest first, as AR-I-42 answers them. */
  versions: readonly WorkflowVersion[];
  product: string;
  canRollBack: boolean;
  /** A rollback is being sent. */
  rollingBack: boolean;
  /** "Could not roll back. {reason}" under the control of version `number`. */
  rollbackFailure: { number: number; text: string } | null;
  onRollBack: (number: number) => void;
  onClose: () => void;
}

export function VersionsPanel(props: VersionsPanelProps) {
  const format = use(TimeContext);
  return (
    <div className={styles.versions} data-testid="versions-panel">
      <div className={styles.versionsTop}>
        <button type="button" className={styles.small} onClick={props.onClose}>
          Close
        </button>
      </div>
      {props.state === "loading" && <Loading />}
      {props.state === "failed" && (
        <PartError reason={props.failure ?? ""} onTryAgain={props.onTryAgain} />
      )}
      {props.state === "ready" &&
        props.versions.map((version) => (
          <div
            key={version.number}
            className={styles.version}
            data-version={version.number}
          >
            <div className={styles.versionName}>
              <span>Version {version.number}</span>
              {version.active && (
                <span className={badgeStyles.state} data-state="resolved">
                  Active
                </span>
              )}
            </div>
            <p className={styles.versionMeta}>{originText(version)}</p>
            <p className={styles.versionMeta}>
              {publisherText(version, props.product)}
            </p>
            <p className={`${styles.versionMeta} ${styles.versionTime}`}>
              {format(version.published_at)}
            </p>
            {version.number === 1 ? (
              <p className={styles.firstVersion}>First version</p>
            ) : (
              <ul className={styles.changes}>
                {version.change_list.map((line, index) => (
                  <li key={index}>{line.details}</li>
                ))}
              </ul>
            )}
            {props.canRollBack && !version.active && (
              <div className={styles.rollBack}>
                <button
                  type="button"
                  className={styles.small}
                  disabled={props.rollingBack}
                  onClick={() => props.onRollBack(version.number)}
                >
                  Roll back to this version
                </button>
                <Refused
                  message={
                    props.rollbackFailure?.number === version.number
                      ? props.rollbackFailure.text
                      : null
                  }
                />
              </div>
            )}
          </div>
        ))}
    </div>
  );
}
