// DC-S11 The audit trail screen's content (P-39 spec Section 6.8; VD-L-12, VD-C-53, VD-C-54): the heading row with
// "Refresh", the filters, the count line and the rows with their details.
import { Fragment, useId } from "react";
import type { AuditEvent, AuditEvents, AuditFilters } from "../api/types";
import { incidentNumber } from "../format/names";
import { fullTime } from "../format/time";
import { ActionFailed, Loading, PageError, PartError } from "../states/states";
import styles from "./audit.module.css";
import {
  EVENT_NAMES,
  NO_EVENTS,
  areaName,
  automatic,
  changeLines,
  countLine,
  detailLines,
  eventName,
  subjectText,
  whoText,
  type AuditFilterValues,
  type DetailLine,
} from "./texts";

export interface AuditViewProps {
  /** The latest answer of AR-I-82. */
  filters: AuditFilters | undefined;
  filtersFailure: string | null;
  onTryAgainFilters: () => void;
  /** The pages of AR-I-81 read so far. */
  pages: AuditEvents[] | undefined;
  eventsFailure: string | null;
  onTryAgainEvents: () => void;
  hasMore: boolean;
  loadingMore: boolean;
  moreFailure: string | null;
  onShowMore: () => void;
  values: AuditFilterValues;
  /** The texts of the "From" and "To" inputs. */
  fromInput: string;
  toInput: string;
  onChange: (field: "incident" | "event" | "who", value: string) => void;
  onFrom: (value: string) => void;
  onTo: (value: string) => void;
  open: ReadonlySet<string>;
  onToggle: (id: string) => void;
  fetching: boolean;
  onRefresh: () => void;
  product: string;
  zone?: string;
}

function Select({
  label,
  value,
  options,
  onChange,
}: {
  label: string;
  value: string;
  options: readonly [string, string][];
  onChange: (value: string) => void;
}) {
  const id = useId();
  return (
    <span className={styles.field}>
      <label className={styles.fieldLabel} htmlFor={id}>
        {label}
      </label>
      <select
        id={id}
        className={styles.select}
        value={value}
        onChange={(event) => onChange(event.target.value)}
      >
        <option value="">All</option>
        {options.map(([key, text]) => (
          <option key={key} value={key}>
            {text}
          </option>
        ))}
      </select>
    </span>
  );
}

function TimeInput({
  label,
  value,
  onChange,
}: {
  label: string;
  value: string;
  onChange: (value: string) => void;
}) {
  const id = useId();
  return (
    <span className={styles.field}>
      <label className={styles.fieldLabel} htmlFor={id}>
        {label}
      </label>
      <input
        id={id}
        type="datetime-local"
        step={1}
        className={`${styles.select} ${styles.time}`}
        value={value}
        onChange={(event) => onChange(event.target.value)}
      />
    </span>
  );
}

function Lines({ lines }: { lines: DetailLine[] }) {
  return (
    <div className={styles.lines}>
      {lines.map((line, index) => (
        <p
          key={index}
          className={styles.line}
          data-depth={Math.min(line.depth, 6)}
        >
          {line.marked ? (
            <span className={styles.marked} data-marked="true">
              {line.text}
            </span>
          ) : (
            line.text
          )}
        </p>
      ))}
    </div>
  );
}

/** The details of an opened row (DC-S11-04). */
export function Details({ event }: { event: AuditEvent }) {
  const details = event.details as Record<string, unknown> | null;
  if (details === null) {
    return null;
  }
  if (event.event_type === "configuration_changed") {
    const lines = changeLines(details.before, details.after);
    return (
      <>
        <p className={styles.area}>
          {areaName(typeof details.area === "string" ? details.area : null)}
        </p>
        <div className={styles.columns}>
          <div>
            <p className={styles.columnHead}>Before</p>
            <Lines lines={lines.before} />
          </div>
          <div>
            <p className={styles.columnHead}>After</p>
            <Lines lines={lines.after} />
          </div>
        </div>
      </>
    );
  }
  return <Lines lines={detailLines(details)} />;
}

export function AuditView(props: AuditViewProps) {
  if (props.filtersFailure !== null) {
    return (
      <PageError
        reason={props.filtersFailure}
        onTryAgain={props.onTryAgainFilters}
      />
    );
  }
  const heading = (
    <div className={styles.headingRow}>
      <h1>Audit trail</h1>
      <button
        type="button"
        className={styles.refresh}
        onClick={props.onRefresh}
        disabled={props.fetching}
      >
        Refresh
      </button>
    </div>
  );
  const { filters, pages } = props;
  if (
    filters === undefined ||
    (pages === undefined && props.eventsFailure === null)
  ) {
    return (
      <>
        {heading}
        <div className={styles.card}>
          <Loading />
        </div>
      </>
    );
  }
  const users: [string, string][] = [
    ...filters.users.map((u): [string, string] => [u.user_id, u.display_name]),
    ["automatic", automatic(props.product)],
  ];
  const incidents: [string, string][] = filters.incidents.map((i) => [
    i.incident_id,
    incidentNumber(i.number),
  ]);
  const events = EVENT_NAMES.filter(([key]) =>
    filters.event_types.includes(key),
  );
  return (
    <>
      {heading}
      <div className={styles.parts}>
        <div className={`${styles.card} ${styles.filters}`}>
          <Select
            label="Incident"
            value={props.values.incident}
            options={incidents}
            onChange={(value) => props.onChange("incident", value)}
          />
          <Select
            label="Event"
            value={props.values.event}
            options={events}
            onChange={(value) => props.onChange("event", value)}
          />
          <Select
            label="Who"
            value={props.values.who}
            options={users}
            onChange={(value) => props.onChange("who", value)}
          />
          <TimeInput
            label="From"
            value={props.fromInput}
            onChange={props.onFrom}
          />
          <TimeInput label="To" value={props.toInput} onChange={props.onTo} />
        </div>
        {props.eventsFailure !== null || pages === undefined ? (
          <PartError
            reason={props.eventsFailure ?? ""}
            onTryAgain={props.onTryAgainEvents}
          />
        ) : (
          <>
            <p className={styles.count}>{countLine(pages[0]?.total ?? 0)}</p>
            <Rows {...props} pages={pages} />
          </>
        )}
      </div>
    </>
  );
}

const COLUMNS = ["Time", "Who", "Event", "Subject", "Summary"] as const;

function Rows(props: AuditViewProps & { pages: AuditEvents[] }) {
  const rows = props.pages.flatMap((page) => page.items);
  return (
    <div className={styles.tableCard}>
      {rows.length === 0 ? (
        <p className={styles.empty}>{NO_EVENTS}</p>
      ) : (
        <table className={styles.table}>
          <thead>
            <tr>
              {COLUMNS.map((column) => (
                <th key={column}>{column}</th>
              ))}
            </tr>
          </thead>
          <tbody>
            {rows.map((event) => {
              const open = props.open.has(event.id);
              const subject = subjectText(event.subject);
              return (
                <Fragment key={event.id}>
                  <tr
                    className={styles.row}
                    onClick={() => props.onToggle(event.id)}
                  >
                    <td className={styles.timeCell}>
                      <button
                        type="button"
                        className={styles.disclosure}
                        aria-expanded={open}
                      >
                        <span
                          className={open ? styles.chevronOpen : styles.chevron}
                          aria-hidden="true"
                        />
                        {fullTime(event.occurred_at, props.zone)}
                      </button>
                    </td>
                    <td>{whoText(event, props.product)}</td>
                    <td className={styles.event}>
                      {eventName(event.event_type)}
                    </td>
                    <td
                      className={
                        event.subject.kind === "incident" ||
                        event.subject.kind === "merged"
                          ? styles.subjectNumber
                          : event.subject.kind === "forming"
                            ? styles.forming
                            : undefined
                      }
                    >
                      {subject}
                    </td>
                    <td>{event.summary}</td>
                  </tr>
                  {open && (
                    <tr className={styles.detailsRow}>
                      <td colSpan={COLUMNS.length}>
                        <Details event={event} />
                      </td>
                    </tr>
                  )}
                </Fragment>
              );
            })}
          </tbody>
        </table>
      )}
      {props.hasMore && (
        <div className={styles.more}>
          <button
            type="button"
            onClick={props.onShowMore}
            disabled={props.loadingMore}
          >
            Show more
          </button>
          {props.moreFailure !== null && (
            <ActionFailed action="show more" reason={props.moreFailure} />
          )}
        </div>
      )}
    </div>
  );
}
