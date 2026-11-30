// DC-S07 The setup screen's content (P-38 spec Section 6.8; VD-L-09, VD-C-42 to VD-C-44): the page heading, then the
// sections "Monitoring sources", "Service map" and "Readiness gaps", each with Loading or PartError in its place.
import { useId, type ReactNode } from "react";
import { viewerTime } from "../format/time";
import { Loading, PartError } from "../states/states";
import styles from "./setup.module.css";
import {
  IMPORT_NOTE,
  NO_GAPS,
  contactText,
  countsText,
  gapText,
  healthName,
  importerText,
  refusalHeading,
  thresholdsText,
  type ReadinessGap,
  type ServiceMapGeneration,
  type SetupSource,
} from "./texts";
import { sourceKindName } from "../format/names";

export interface Part<T> {
  data: T | undefined;
  /** The reason when the part's latest read failed. */
  failure: string | null;
  onTryAgain: () => void;
}

/** The state of a source card's controls. */
export interface SourceControls {
  testing: boolean;
  testFailure: string | null;
  /** The text of the field "Address" while it is open; null when closed. */
  editing: string | null;
  saving: boolean;
  /** The 422 message under the field. */
  refusal: string | null;
  /** The line under "Save" when a save failed otherwise. */
  saveFailure: string | null;
  /** "Saved." for 5 s after a save. */
  saved: boolean;
}

export const IDLE: SourceControls = {
  testing: false,
  testFailure: null,
  editing: null,
  saving: false,
  refusal: null,
  saveFailure: null,
  saved: false,
};

export type ImportNotice =
  { kind: "success"; text: string } | { kind: "refusal"; problems: string[] };

export interface ImportState {
  chosen: boolean;
  importing: boolean;
  notice: ImportNotice | null;
  /** The line under "Import" when an import failed otherwise. */
  failure: string | null;
  /** Changed to clear the file input. */
  inputKey: number;
}

export interface SetupViewProps {
  sources: Part<SetupSource[]>;
  serviceMap: Part<ServiceMapGeneration | null>;
  gaps: Part<ReadinessGap[]>;
  product: string;
  /** Whether the user holds `manage_setup`. */
  canManage: boolean;
  controls: Readonly<Record<string, SourceControls>>;
  onTest: (sourceKey: string) => void;
  onEdit: (sourceKey: string) => void;
  onAddressText: (sourceKey: string, text: string) => void;
  onSave: (sourceKey: string) => void;
  onCancel: (sourceKey: string) => void;
  importState: ImportState;
  onChoose: (file: File | null) => void;
  onImport: () => void;
  /** Milliseconds, for the contact ages (updated every second). */
  now: number;
  zone?: string;
}

export function SetupView(props: SetupViewProps) {
  return (
    <>
      <h1>Setup</h1>
      <div className={styles.sections}>
        <Section title="Monitoring sources">
          <PartContent part={props.sources}>
            {(sources) => (
              <div className={styles.sources}>
                {sources.map((source) => (
                  <SourceCard
                    key={source.source_key}
                    source={source}
                    {...props}
                    state={props.controls[source.source_key] ?? IDLE}
                  />
                ))}
              </div>
            )}
          </PartContent>
        </Section>
        <Section title="Service map">
          <PartContent part={props.serviceMap}>
            {(generation) => (
              <ServiceMapCard {...props} generation={generation} />
            )}
          </PartContent>
        </Section>
        <Section title="Readiness gaps">
          <PartContent part={props.gaps}>
            {(gaps) => (
              <div className={styles.card} data-testid="readiness-gaps">
                {gaps.length === 0 ? (
                  <p className={styles.noGaps}>{NO_GAPS}</p>
                ) : (
                  <ul className={styles.gaps}>
                    {gaps.map((gap) => (
                      <li key={`${gap.gap_type} ${gap.key}`}>{gapText(gap)}</li>
                    ))}
                  </ul>
                )}
              </div>
            )}
          </PartContent>
        </Section>
      </div>
    </>
  );
}

function Section({ title, children }: { title: string; children: ReactNode }) {
  const id = useId();
  return (
    <section className={styles.section} aria-labelledby={id}>
      <h2 id={id} className={styles.heading}>
        {title}
      </h2>
      {children}
    </section>
  );
}

function PartContent<T>({
  part,
  children,
}: {
  part: Part<T>;
  children: (data: T) => ReactNode;
}) {
  if (part.failure !== null) {
    return <PartError reason={part.failure} onTryAgain={part.onTryAgain} />;
  }
  if (part.data === undefined) {
    return (
      <div className={styles.card}>
        <Loading />
      </div>
    );
  }
  return children(part.data);
}

function SourceCard(
  props: SetupViewProps & { source: SetupSource; state: SourceControls },
) {
  const { source, state } = props;
  const id = useId();
  const key = source.source_key;
  const healthy = source.health === "healthy";
  return (
    <section
      className={styles.card}
      aria-label={source.name}
      data-testid="source-card"
    >
      <div className={styles.lines}>
        <p className={styles.first}>
          <span className={styles.name}>{source.name}</span>{" "}
          <span className={styles.kind}>
            {sourceKindName(source.source_kind)}
          </span>
        </p>
        {state.editing === null ? (
          <p className={styles.addressLine}>
            <span className={styles.label}>Address:</span>{" "}
            <span className={styles.address}>{source.address}</span>
          </p>
        ) : (
          <div className={styles.field}>
            <label className={styles.fieldLabel} htmlFor={`${id}-address`}>
              Address
            </label>
            <input
              id={`${id}-address`}
              type="text"
              className={styles.input}
              value={state.editing}
              onChange={(event) => props.onAddressText(key, event.target.value)}
            />
            {state.refusal !== null && (
              <p className={styles.problem} role="alert">
                {state.refusal}
              </p>
            )}
            <div className={styles.editControls}>
              <button
                type="button"
                className={styles.primary}
                disabled={state.saving}
                onClick={() => props.onSave(key)}
              >
                Save
              </button>
              <button
                type="button"
                className={styles.small}
                onClick={() => props.onCancel(key)}
              >
                Cancel
              </button>
            </div>
            {state.saveFailure !== null && (
              <p className={styles.problem} role="alert">
                {state.saveFailure}
              </p>
            )}
          </div>
        )}
        <p className={styles.healthLine}>
          <span className={styles.label}>Health:</span>{" "}
          <span
            className={healthy ? styles.healthy : styles.notHealthy}
            data-health={source.health}
          >
            {healthName(source.health)}
          </span>{" "}
          <span className={styles.contact}>
            {contactText(source.last_contact_at, props.now)}
          </span>
        </p>
        <LastTest {...props} />
        <p className={styles.thresholds}>{thresholdsText(source)}</p>
      </div>
      {props.canManage && (
        <div className={styles.controls}>
          <div className={styles.control}>
            <div className={styles.controlRow}>
              <button
                type="button"
                className={styles.small}
                disabled={state.testing}
                onClick={() => props.onTest(key)}
              >
                Test connection
              </button>
              {state.testing && (
                <span className={styles.testing}>Testing…</span>
              )}
            </div>
            {state.testFailure !== null && (
              <p className={styles.problem} role="alert">
                {state.testFailure}
              </p>
            )}
          </div>
          <div className={styles.controlRow}>
            <button
              type="button"
              className={styles.small}
              onClick={() => props.onEdit(key)}
            >
              Edit address
            </button>
            {state.saved && <span className={styles.saved}>Saved.</span>}
          </div>
        </div>
      )}
    </section>
  );
}

function LastTest(props: SetupViewProps & { source: SetupSource }) {
  const { source } = props;
  if (source.last_test_at === null || source.last_test_outcome === null) {
    return <p className={styles.notTested}>Not tested yet</p>;
  }
  const time = (
    <span className={styles.time}>
      {viewerTime(source.last_test_at, new Date(props.now), props.zone)}
    </span>
  );
  return source.last_test_outcome === "passed" ? (
    <p className={styles.lastTest}>
      Last test: <span className={styles.passed}>Passed</span>, {time}
    </p>
  ) : (
    <p className={styles.lastTest}>
      Last test: <span className={styles.failed}>Failed</span>, {time}:{" "}
      {source.last_test_reason}
    </p>
  );
}

function ServiceMapCard(
  props: SetupViewProps & { generation: ServiceMapGeneration | null },
) {
  const { generation, importState } = props;
  const id = useId();
  return (
    <div className={styles.card} data-testid="service-map">
      {generation !== null && (
        <p className={styles.generation}>
          Current service map: generation {generation.generation},{" "}
          {generation.file_name}, imported by{" "}
          {importerText(generation, props.product)} at{" "}
          <span className={styles.time}>
            {viewerTime(
              generation.imported_at,
              new Date(props.now),
              props.zone,
            )}
          </span>
          : {countsText(generation.counts)}.
        </p>
      )}
      {props.canManage && (
        <div className={styles.importRow}>
          <div className={styles.field}>
            <label className={styles.fieldLabel} htmlFor={`${id}-file`}>
              Import service map file
            </label>
            <input
              key={importState.inputKey}
              id={`${id}-file`}
              type="file"
              className={styles.file}
              onChange={(event) =>
                props.onChoose(event.target.files?.[0] ?? null)
              }
            />
          </div>
          <div className={styles.control}>
            <button
              type="button"
              className={styles.primary}
              disabled={!importState.chosen || importState.importing}
              onClick={props.onImport}
            >
              Import
            </button>
            {importState.failure !== null && (
              <p className={styles.problem} role="alert">
                {importState.failure}
              </p>
            )}
          </div>
        </div>
      )}
      <p className={styles.note}>{IMPORT_NOTE}</p>
      {importState.notice?.kind === "success" && (
        <p className={styles.success} role="status">
          {importState.notice.text}
        </p>
      )}
      {importState.notice?.kind === "refusal" && (
        <div className={styles.refusal} role="alert">
          <p className={styles.refusalHeading}>
            {refusalHeading(importState.notice.problems.length)}
          </p>
          <ul className={styles.problems}>
            {importState.notice.problems.map((problem, index) => (
              <li key={index}>{problem}</li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
}
