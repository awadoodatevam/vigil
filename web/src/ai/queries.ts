// The AI settings screen's reads (P-39 spec Section 6.7 item 1): AR-I-60, AR-I-63 and AR-I-64 when the screen opens and
// on "Refresh" only (DC-U-08); no topic and no polling re-reads them. The usage log reads 50 lines a page (DC-U-12),
// all lines or one request group's (AR-W-01).
import { infiniteQueryOptions, queryOptions } from "@tanstack/react-query";
import { apiGet } from "../api/client";
import type { AiUsageRecords } from "../api/types";

export const PAGE_SIZE = "50";

export const settingsQuery = queryOptions({
  queryKey: ["ai-settings"],
  queryFn: ({ signal }) => apiGet("/api/v1/ai/settings", { signal }),
  refetchOnMount: "always",
});

export const summaryQuery = queryOptions({
  queryKey: ["ai-usage-summary"],
  queryFn: ({ signal }) => apiGet("/api/v1/ai/usage/summary", { signal }),
  refetchOnMount: "always",
});

/** The query of AR-I-64 for a page: the request group when the log is filtered, the cursor after the first page. */
export function recordsParams(
  requestGroupId: string | null,
  after: string | null,
): { limit: string; request_group_id?: string; after?: string } {
  return {
    limit: PAGE_SIZE,
    ...(requestGroupId === null ? {} : { request_group_id: requestGroupId }),
    ...(after === null ? {} : { after }),
  };
}

export function recordsQuery(requestGroupId: string | null) {
  return infiniteQueryOptions({
    queryKey: ["ai-usage-records", requestGroupId ?? ""],
    queryFn: ({ pageParam, signal }) =>
      apiGet("/api/v1/ai/usage/records", {
        query: recordsParams(requestGroupId, pageParam),
        signal,
      }),
    initialPageParam: null as string | null,
    getNextPageParam: (last: AiUsageRecords) => last.next_cursor,
    refetchOnMount: "always",
  });
}

/** The screen's live topics besides the layout's `tenant` (AR-I-04): none. */
export const TOPICS: readonly string[] = [];
