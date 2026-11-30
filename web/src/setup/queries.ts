// The setup screen's reads (AR-I-05, AR-W-02; P-38 spec Section 6.8 item 1): AR-I-70 and AR-I-75 when the screen opens
// and every 3 s; AR-I-73 when it opens and after an import (a 404, no generation, is read as null).
import { queryOptions } from "@tanstack/react-query";
import { ApiFailure, apiGet } from "../api/client";
import { polling } from "../live/polling";

export const SETUP_POLL_MS = 3_000;

export const sourcesQuery = queryOptions({
  queryKey: ["setup-sources"],
  queryFn: ({ signal }) => apiGet("/api/v1/setup/sources", { signal }),
  refetchOnMount: "always",
  ...polling(SETUP_POLL_MS),
});

export const gapsQuery = queryOptions({
  queryKey: ["setup-readiness-gaps"],
  queryFn: ({ signal }) => apiGet("/api/v1/setup/readiness-gaps", { signal }),
  refetchOnMount: "always",
  ...polling(SETUP_POLL_MS),
});

export const serviceMapQuery = queryOptions({
  queryKey: ["setup-service-map"],
  queryFn: async ({ signal }) => {
    try {
      return await apiGet("/api/v1/setup/service-map", { signal });
    } catch (error) {
      if (error instanceof ApiFailure && error.status === 404) {
        return null;
      }
      throw error;
    }
  },
  refetchOnMount: "always",
});

/** The polled reads, whose last success is the interrupted line's "Last update". */
export const POLLED_KEYS = [sourcesQuery.queryKey, gapsQuery.queryKey] as const;

/** The screen's live topics besides the layout's `tenant` (AR-I-04): none. */
export const TOPICS: readonly string[] = [];
