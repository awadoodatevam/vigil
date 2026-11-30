// The test replay panel (DC-S06-13, DC-U-10, DM-E49-R1, VD-C-39; P-45 spec Section 6.6): a card under the editor row
// with, in this order, the tag "Test", the heading, the state and "Close"; the routing line when the result has a dry
// run; one line per path step, each with the tag "Test"; the footer. Loading and PartError in the card's body.
import { useEffect, useRef } from "react";
import { StageChip } from "../badges/Badges";
import { incidentNumber } from "../format/names";
import { Loading, PartError } from "../states/states";
import { KindTag } from "../tags/KindTag";
import styles from "./editor.module.css";
import type { TestReplay } from "./queries";

export const FOOTER =
  "Test only. No ticket, message, AI call or command was made.";

/** "Test replay of {number} on draft revision {r}" or "… on version {n}". */
export function replayHeading(result: TestReplay): string {
  const number =
    result.incident_number === null
      ? ""
      : incidentNumber(result.incident_number);
  return result.subject_kind === "draft"
    ? `Test replay of ${number} on draft revision ${result.draft_revision ?? ""}`
    : `Test replay of ${number} on version ${result.version_number ?? ""}`;
}

/** "Running", "Completed" or "Failed: {failure reason}" (DC-TX-11). */
export function replayState(result: TestReplay): string {
  switch (result.state) {
    case "running":
      return "Running";
    case "completed":
      return "Completed";
    default:
      return `Failed: ${result.failure_reason ?? ""}`;
  }
}

/** "Routing (dry run, rules revision {r}): {severity}, owner {team}, informed {teams or 'none'}"; null without one. */
export function routingLine(result: TestReplay): string | null {
  const routing = result.routing;
  if (routing === null) {
    return null;
  }
  const informed =
    routing.informed_teams.length === 0
      ? "none"
      : routing.informed_teams.map((team) => team.name).join(", ");
  return `Routing (dry run, rules revision ${routing.rule_set_revision}): ${routing.severity ?? ""}, owner ${routing.owner_team?.name ?? "none"}, informed ${informed}`;
}

/** The simulated time "+{m}:{ss}" from whole seconds since the clock start. */
export function offsetText(seconds: number | null): string {
  if (seconds === null) {
    return "";
  }
  const s = Math.max(0, Math.floor(seconds));
  return `+${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`;
}

export interface ReplayPanelProps {
  /** The replay shown; the panel scrolls into view when it changes. */
  id: string;
  state: "loading" | "failed" | "ready";
  failure: string | null;
  onTryAgain: () => void;
  result: TestReplay | null;
  onClose: () => void;
}

export function ReplayPanel(props: ReplayPanelProps) {
  const card = useRef<HTMLElement>(null);
  useEffect(() => {
    card.current?.scrollIntoView({ block: "start" });
  }, [props.id]);
  const result = props.result;
  return (
    <section ref={card} className={styles.replay} data-testid="replay-panel">
      <div className={styles.replayHeader}>
        <KindTag word="Test" />
        {result !== null && props.state === "ready" && (
          <>
            <h2 className={styles.replayHeading}>{replayHeading(result)}</h2>
            <span className={styles.replayState} data-state={result.state}>
              {replayState(result)}
            </span>
          </>
        )}
        <button
          type="button"
          className={`${styles.small} ${styles.replayClose}`}
          onClick={props.onClose}
        >
          Close
        </button>
      </div>
      {props.state === "loading" && <Loading />}
      {props.state === "failed" && (
        <PartError reason={props.failure ?? ""} onTryAgain={props.onTryAgain} />
      )}
      {result !== null && props.state === "ready" && (
        <>
          {routingLine(result) !== null && (
            <p className={styles.routing}>{routingLine(result)}</p>
          )}
          <ol className={styles.replayLines}>
            {result.path.map((line) => (
              <li key={line.position} className={styles.replayLine}>
                <KindTag word="Test" />
                <span className={styles.position}>{line.position}</span>
                <span className={styles.lineLabel}>{line.label ?? ""}</span>
                <span className={styles.lineType}>
                  {line.step_type_display_name ?? ""}
                </span>
                <span>
                  <StageChip text={line.named_output_display_text ?? ""} />
                </span>
                <span className={styles.offset}>
                  {offsetText(line.offset_s)}
                </span>
                <span className={styles.lineNote}>{line.note ?? ""}</span>
              </li>
            ))}
          </ol>
          <p className={styles.footer}>{FOOTER}</p>
        </>
      )}
    </section>
  );
}
