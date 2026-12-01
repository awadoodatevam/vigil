// The routing rules screen's reads (P-38 spec Section 6.6 item 1): AR-I-55 and AR-I-50 when the screen opens and on
// "Refresh" only (DC-U-08); no topic and no polling re-reads them.
import { queryOptions } from "@tanstack/react-query";
import { apiGet } from "../api/client";

export const rulesQuery = queryOptions({
  queryKey: ["routing-rules"],
  queryFn: ({ signal }) => apiGet("/api/v1/routing/rules", { signal }),
  refetchOnMount: "always",
});

/** The screen's live topics besides the layout's `tenant` (AR-I-04): none. */
export const TOPICS: readonly string[] = [];
