// The audit trail screen's reads (P-39 spec Section 6.8 item 1): AR-I-82 when the screen opens; AR-I-81 when it opens,
// on every filter change (the filters are part of the key) and on "Refresh"; 50 rows a page (DC-U-12).
import { infiniteQueryOptions, queryOptions } from "@tanstack/react-query";
import { apiGet } from "../api/client";
import type { AuditEvents } from "../api/types";
import { eventsParams, type AuditFilterValues } from "./texts";

export const filtersQuery = queryOptions({
  queryKey: ["audit-filters"],
  queryFn: ({ signal }) =>
    apiGet("/api/v1/reference/audit-filters", { signal }),
  refetchOnMount: "always",
});

export function eventsQuery(filters: AuditFilterValues) {
  return infiniteQueryOptions({
    queryKey: ["audit-events", filters],
    queryFn: ({ pageParam, signal }) =>
      apiGet("/api/v1/audit-events", {
        query: eventsParams(filters, pageParam),
        signal,
      }),
    initialPageParam: null as string | null,
    getNextPageParam: (last: AuditEvents) => last.next_cursor,
    refetchOnMount: "always",
  });
}

/** The screen's live topics besides the layout's `tenant` (AR-I-04): none. */
export const TOPICS: readonly string[] = [];
