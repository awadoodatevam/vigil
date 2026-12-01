// DC-S11 Audit trail (SL-A4-11) at /audit, for `view` (P-39 spec Section 6.8): no topic of its own and no
// live-interrupted line; AR-I-82 is read when the screen opens, AR-I-81 when it opens, on every filter change and on
// "Refresh". A filter change applies at once; "From" and "To" apply when they hold a complete date and time or are
// cleared, read in the viewer time zone.
import { useInfiniteQuery, useQuery } from "@tanstack/react-query";
import { useState } from "react";
import { reasonOf } from "../api/client";
import { localInstant } from "../format/time";
import { SignedInLayout } from "../layout/SignedInLayout";
import { tenantQuery } from "../session/queries";
import { AuditView } from "./AuditView";
import { eventsQuery, filtersQuery, TOPICS } from "./queries";
import { NO_FILTERS, type AuditFilterValues } from "./texts";

export function AuditPage() {
  return (
    <SignedInLayout
      access="view"
      screen="Audit trail"
      topics={TOPICS}
      live={false}
    >
      <AuditScreen />
    </SignedInLayout>
  );
}

/**
 * The filter value of a "From" or "To" input: the instant of a complete date and time, the empty text for a cleared
 * input, or undefined (the filter stays as it was) for an incomplete one.
 */
export function timeFilter(value: string, zone?: string): string | undefined {
  if (value === "") {
    return "";
  }
  const instant = localInstant(value, zone);
  return instant === null ? undefined : instant.toISOString();
}

function AuditScreen() {
  const product = useQuery(tenantQuery).data?.product_display_name ?? "";
  const [values, setValues] = useState<AuditFilterValues>(NO_FILTERS);
  const [fromInput, setFromInput] = useState("");
  const [toInput, setToInput] = useState("");
  const [open, setOpen] = useState<ReadonlySet<string>>(new Set());
  const filters = useQuery(filtersQuery);
  const events = useInfiniteQuery(eventsQuery(values));
  const eventsFailed = events.isError && !events.isFetchNextPageError;
  const setTime = (field: "from" | "to", value: string) => {
    if (field === "from") {
      setFromInput(value);
    } else {
      setToInput(value);
    }
    const filter = timeFilter(value);
    if (filter !== undefined) {
      setValues((old) => ({ ...old, [field]: filter }));
    }
  };
  return (
    <AuditView
      filters={filters.data}
      filtersFailure={filters.isError ? reasonOf(filters.error) : null}
      onTryAgainFilters={() => {
        void filters.refetch();
        void events.refetch();
      }}
      pages={events.data?.pages}
      eventsFailure={eventsFailed ? reasonOf(events.error) : null}
      onTryAgainEvents={() => void events.refetch()}
      hasMore={events.hasNextPage}
      loadingMore={events.isFetchingNextPage}
      moreFailure={events.isFetchNextPageError ? reasonOf(events.error) : null}
      onShowMore={() => void events.fetchNextPage()}
      values={values}
      fromInput={fromInput}
      toInput={toInput}
      onChange={(field, value) =>
        setValues((old) => ({ ...old, [field]: value }))
      }
      onFrom={(value) => setTime("from", value)}
      onTo={(value) => setTime("to", value)}
      open={open}
      onToggle={(id) =>
        setOpen((old) => {
          const next = new Set(old);
          if (next.has(id)) {
            next.delete(id);
          } else {
            next.add(id);
          }
          return next;
        })
      }
      fetching={events.isFetching || filters.isFetching}
      onRefresh={() => void events.refetch()}
      product={product}
    />
  );
}
