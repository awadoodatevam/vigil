// DC-S03-09 AI investigation (P-29 spec Section 6.5 item 5), from AR-I-25; under the summary the re-run control and
// the AI usage link (P-39 spec Section 6.6; VD-C-55).
import type { InvestigationSection } from "../api/types";
import { openOnPlainClick } from "../incidents/Strip";
import {
  aiUnavailableReasonText,
  listText,
  providerDisplayName,
} from "../format/names";
import { KindTag } from "../tags/KindTag";
import { EmptyLine, Line, Time } from "./lines";
import styles from "./workspace.module.css";

/** The re-run control's state (P-39 spec Section 6.6). */
export interface RerunControl {
  /** Whether the control is shown: `rerun_ai_investigation` and an open, resolved or closed incident. */
  shown: boolean;
  /** Whether the request runs. */
  requesting: boolean;
  /** The 422 message, the permission text or "Could not re-run AI investigation. {reason}". */
  failure: string | null;
  onRerun: () => void;
  /** Opens the AI settings screen at `path` without a page load. */
  onOpenUsage: (path: string) => void;
}

/** The address of the usage log filtered to the request group (DC-S03-09, AR-W-01). */
export function usagePath(requestGroupId: string): string {
  return `/ai?request_group_id=${encodeURIComponent(requestGroupId)}`;
}

export function InvestigationContent({
  section,
  rerun,
}: {
  section: InvestigationSection;
  rerun?: RerunControl;
}) {
  const { result, summary } = section;
  const unavailable = section.ai_status === "unavailable";
  return (
    <>
      <p className={styles.tagged}>
        <KindTag word="AI analysis" />
      </p>
      {unavailable && (
        <p className={styles.warning} role="note">
          AI investigation unavailable —{" "}
          {aiUnavailableReasonText(section.ai_unavailable_reason)}.{" "}
          {section.ai_status_changed_at !== null && (
            <Time at={section.ai_status_changed_at} />
          )}
        </p>
      )}
      {result !== null && (
        <div className={styles.block}>
          <Line lead="Likely cause:">{result.likely_cause ?? ""}</Line>
          {result.verdict !== null && (
            <Line lead="Hypothesis:">
              {result.verdict === "confirms" ? "Confirms" : "Disputes"}
            </Line>
          )}
          <Line lead="Evidence used:" />
          {result.evidence_used.map((used) => (
            <Line key={used.evidence_entry_id}>{used.summary}</Line>
          ))}
          <Line lead="Still uncertain:">{result.uncertainty ?? ""}</Line>
          <Line lead="Runbooks given:">
            {result.runbooks_supplied.length === 0
              ? "none"
              : result.runbooks_supplied.join(", ")}
          </Line>
          <Line lead="Runbooks cited:">{listText(result.runbooks_cited)}</Line>
          <Line lead="Provider:">
            {providerDisplayName(result.provider_kind, result.model_name)}
          </Line>
          <Line secondary>
            <Time at={result.created_at} /> ·{" "}
            {result.origin === "workflow_step"
              ? "From the workflow"
              : `Re-run by ${result.requested_by?.display_name ?? ""}`}
          </Line>
        </div>
      )}
      {result === null && !unavailable && (
        <EmptyLine text="No AI investigation yet." />
      )}
      {summary === null ? (
        <EmptyLine text="No summary yet." />
      ) : (
        <Line
          lead={
            summary.source === "ai" ? "Summary (AI):" : "Summary (template):"
          }
        >
          {summary.text}
        </Line>
      )}
      {rerun && <RerunRow section={section} rerun={rerun} />}
    </>
  );
}

function RerunRow({
  section,
  rerun,
}: {
  section: InvestigationSection;
  rerun: RerunControl;
}) {
  const running = rerun.requesting || section.rerun_running;
  const group = section.ai_last_request_group_id;
  if (!rerun.shown && group === null) {
    return null;
  }
  return (
    <div className={styles.rerun}>
      <div className={styles.rerunRow}>
        {rerun.shown && (
          <button
            type="button"
            className={styles.rerunButton}
            disabled={running}
            onClick={rerun.onRerun}
          >
            {running ? "Re-running…" : "Re-run AI investigation"}
          </button>
        )}
        {group !== null && (
          <a
            className={styles.usageLink}
            href={usagePath(group)}
            onClick={(event) =>
              openOnPlainClick(event, () => rerun.onOpenUsage(usagePath(group)))
            }
          >
            AI usage of the latest investigation
          </a>
        )}
      </div>
      {rerun.failure !== null && (
        <p className={styles.rerunFailure} role="alert">
          {rerun.failure}
        </p>
      )}
    </div>
  );
}
