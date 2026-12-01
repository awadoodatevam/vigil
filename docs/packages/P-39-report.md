# P-39 — Report: AI settings, re-run and audit trail screens

| Field | Value |
| --- | --- |
| Package | P-39 AI settings, re-run and audit trail screens (spec `docs/packages/P-39.md`) |
| Branch | `p-39-ai-settings-rerun-audit` |
| Pin date (BP-R-08) | 1 December 2026 |
| Built by | Claude Code, cloud session in the environment `vigil` (Temurin 25.0.4.1) |
| State | Built; the gate command passes (Section 10). Done-check item 3 in this session (lab profile `test`): Section 8. `tools/loc.sh` 3,714, above L's 3,500 (deviation 8). No owner-run step. |

## 1. What was built

| Part | Requirement IDs |
| --- | --- |
| **`vigil-ai-gateway`** (spec 6.2; `AiGatewayService.settings`, `saveTaskAssignment`, `saveDataRouting`, `usageSummary`, `usageRecords`; new `vigil.aigateway.AiSettings`, `AiTexts`; API types `AiSettingsView`, `UsageCounts`, `UsageSummary`, `UsagePage`, `UsagePosition`, `UsageRecordView`): the settings read in one read-only transaction (providers by key, tasks SL-T-1 to SL-T-3 with allowed kinds and keys, rules in DM-R-42's order, keys in code point order). The task assignment save locks the assignment row (`SELECT … FOR UPDATE`), refuses an unknown key with `IllegalArgumentException`, then gives DC-TX-11's problems in the spec's order (count; per key at its first occurrence "not allowed" for a kind not allowed or an inactive provider, at its second "appears twice") as `INVALID` "The AI settings were not saved." with `details.problems`; an unchanged list writes nothing; a change updates the row (`updated_by` the user), appends one `configuration_changed` event (subject `TaskAssignment`, DC-TX-10's summary, details `{area, before: {task, provider_keys}, after}`) and, for SL-T-3, publishes `TaskProviderChanged` in the same transaction. The data routing save checks every category once and every key configured (else `IllegalArgumentException`), locks the rules, updates only the changed categories and appends one event (subject the first changed rule in DM-R-42's order, before/after of the changed categories only). The usage summary is three grouped SQL sums (by provider key, by task, total) with `units_not_reported`; the usage records page newest first by `created_at`, `id` with the group's earliest `started_at`, incident and external request count. | PM-M18-01, PM-M18-04, DM-E72-R1, DM-C-07, DC-TX-10, DC-TX-11, DC-S09-05 |
| **AR-I-60 to AR-I-64** (`vigil.api.AiSettingsController`, spec 6.3): the five operations with the answers of spec 6.3 (the summary rows as ordered maps: the provider's or task's fields, then the counts; costs as 6-place decimal texts); `embedding` from `KnowledgeService.settings` and the number of `pastIncidents`; AR-I-64's `incident_number` from `vigil-incidents`. | AR-I-60, AR-I-61, AR-I-62, AR-I-63, AR-I-64 |
| **AR-I-81, AR-I-82** (`vigil.api.AuditController`, spec 6.4; `PageCursor`): the filters `incident_id` (the incident and every incident whose `merged_into_incident_id` chain reaches it, over `IncidentService.incidents` of every state; 404 for an unknown incident), `event_type` (a DC-TX-10 key), `actor` (`automatic` or a user of the tenant), `from`, `to` (inclusive); each row's subject (`incident`, `merged` with the number of the incident at the end of the chain, `forming`, `area`, `none`) and details as a JSON object or `null`; the filter lists (users by display name then id, numbered incidents newest first, event types in DC-TX-10's order). | AR-I-81, AR-I-82, PM-M03-03 |
| **AR-I-26 and AR-I-25** (spec 6.5, on `SectionsController`): `POST /api/v1/incidents/{id}/investigation-reruns` → 202 `{request_group_id}`, 404, 422 `refused` `not_rerunnable` (the module's message); `InvestigationService.rerunRunning` (`Investigations` keeps the tenant and incident of each re-run thread; true while one is alive); `rerun_running` in AR-I-25's answer. | AR-I-26, PM-M17-07 |
| **AI settings screen** (`web/src/ai/`, spec 6.7): `/ai`, `SignedInLayout` without topic or interrupted line; AR-I-60, AR-I-63, AR-I-64 on opening and on "Refresh" (disabled while a read runs; drops unsaved changes); the four sections, each with `Loading` and `PartError`. SL-T-1/SL-T-2 blocks: "Allowed: …" alphabetical, the lines "{position}. {provider display name}" with the location tag and "chosen"/"fallback {k}", "Move up", "Move down", "Remove", "Add provider" (empty first option, offered providers by display name; not shown when none is offered), "Save" (AR-I-61), "Saved." 5 s, refusals under the block, 403 and other failures under the control. SL-T-3 block: "Provider" select (or "Provider: {name}" without `manage_ai_settings`), the note with `past_incidents`, "Embeddings: Ready/Re-embedding", "Save" disabled while unchanged, the confirmation of DC-U-11, AR-I-60 re-read after the save. Data routing: the sentence, the table (categories with descriptions, active providers in key order, checkboxes "allowed", disabled without the permission), "Save" with every category and the inactive providers' stored keys kept. Usage and cost: "By provider", "By task", each with the eight columns and "Total", "not reported", 4-place costs, "No AI usage yet.". Usage log: the nine columns, positions, outcome words, "Show more", the filtered header ("One investigation of …, started …", "Requests to external providers: {n}", "Show all" removing the query), scrolled into view when opened with `request_group_id`. | SL-A4-09, DC-S09-01 to DC-S09-05, DC-U-11, DC-U-12, DC-U-16, DC-TX-11, PM-M18-01, PM-M18-04, VD-L-11, VD-C-48 to VD-C-52 |
| **Audit trail screen** (`web/src/audit/`, spec 6.8): `/audit`; AR-I-82 on opening, AR-I-81 on opening, on every filter change and on "Refresh"; `Loading`, `PageError` (AR-I-82), `PartError` (AR-I-81). Filters "Incident", "Event", "Who" (users, "{product} (automatic)"), "From", "To" (`datetime-local` with seconds, read in the viewer time zone, applied when complete or cleared); the count line; rows "Time" (`D Mon YYYY, HH:MM:SS`), "Who", "Event", "Subject", "Summary"; "Show more"; "No events match the filters."; details on a row click (or Enter/Space on the time cell's disclosure button): configuration changes with the area name and "Before"/"After" lines (CTX-D-111 (11)), differing lines marked; other events' lines. | SL-A4-11, DC-S11-01 to DC-S11-04, DC-TX-10, DC-U-12, VD-L-12, VD-C-53, VD-C-54 |
| **Workspace** (`web/src/workspace/`, spec 6.6): under the summary "Re-run AI investigation" (with `rerun_ai_investigation` for an open, resolved or closed incident) and the link "AI usage of the latest investigation" (router on a plain click, as P-38's strip link); the confirmation; "Re-running…" disabled while the request runs and while `rerun_running`; AR-I-25 re-read every 3 s while `rerun_running`; 422 message, 403 text, "Could not re-run AI investigation. {reason}". | SL-A4-03, DC-S03-09, DC-U-11, VD-C-55 |
| **Shared and small changes** (spec 6.9): `/ai`, `/audit` in `ROUTE_TABLE` (not lazy); "AI settings" between "Routing rules" and "Setup", "Audit trail" last in `NAVIGATION`; tab titles; `/anything/else` as the example of an unknown path in `login.spec.ts` and `routes.test.ts`; `deploy/local.sh e2e` without a suite runs only the `@ai-down` tests of none of the left-out suites; `with-playwright.sh` writes `storm-driver-done` or `storm-driver-failed`; `README.md`. | DC-U-04, DC-U-15, AR-W-01, BP-DC-06 |
| **Playwright** `tests/e2e/deep-dives.spec.ts` (`@storm`, `@ai-down`, serial): SB-D03 to SB-D06 after the storm with the cloud AI fakes stopped, and the screens' checks of spec Section 7. | SL-A2-02, SL-A2-05, SL-A2-07, SL-A2-08, SL-A4-03, SL-A4-09, SL-A4-11, VD-R-01, VD-R-05, VD-R-10 |

## 2. Tests added

| Test | IDs |
| --- | --- |
| `vigil.aigateway.AiSettingsIT` (new, 7): the seven names of spec Section 7. | PM-M18-01, DC-TX-11, DM-E72-R1, DC-TX-10, DM-C-07, PM-M18-04, DC-S09-05 |
| `vigil.knowledge.ReembeddingIT` (adds 1): "DM-E72-R1 a saved SL-T-3 change starts re-embedding after the commit". | DM-E72-R1 |
| `vigil.api.AiSettingsApiIT` (new, 5), `AuditApiIT` (new, 3: AR-I-81, AR-I-82 and "PM-M03-03 the audit trail filtered by incident, event type, actor and time"), `RerunApiIT` (new, 2). | AR-I-60 to AR-I-64, AR-I-81, AR-I-82, PM-M03-03, AR-I-26, PM-M17-07 |
| `ContractIT` (the eight operations, every response; AR-I-25's new field through the schema); `PermissionIT` (adds "AR-I-60 to AR-I-82 the P-39 operations refuse a user without their permission before running"). | AR-I-26, AR-I-60 to AR-I-64, AR-I-81, AR-I-82 |
| `web/src/ai/settings.test.tsx` (new, 10), `web/src/audit/audit.test.tsx` (new, 6): the names of spec Section 7. | DC-S09-01 to DC-S09-05, DC-TX-11, DC-U-16, VD-C-50, VD-C-52, DC-S11-02 to DC-S11-04, DC-U-12, DC-TX-10, VD-C-54 |
| `web/src/workspace/investigation.test.tsx` (adds 2), `web/src/layout/header.test.tsx` (adds 1), `web/src/app/routes.test.ts` (adds "AR-W-01 /ai and /audit"). | DC-S03-09, DC-U-11, DC-U-04, AR-W-01 |
| `deploy/test_local_script.py` (adds 2, changes the expected `@ai-down` pattern), `tests/acceptance/storm/test_with_playwright.py` (adds 3). | spec 6.9 items 3, 4 |
| `tests/e2e/deep-dives.spec.ts` (new, 16): the names of spec Section 7. | SL-A2-02, SL-A2-05, SL-A2-07, SL-A2-08, SL-A4-09, SL-A4-11, DC-S03-09, DC-S09-01, DC-S09-02, DC-S11-01, DC-U-15, VD-L-11, VD-L-12, VD-R-01, VD-R-05, VD-R-10 |

## 3. Deviations from the spec

1. **`IdentityService.users`** (new read of `vigil-identity`, every user of the tenant by username): AR-I-82 lists "every user of the tenant" and `IdentityService` had no such read; the build plan's Section 7 has the package that builds an operation build the owning module's display reads. No new module dependency.
2. **Paging per AR-I-01**: AR-I-64 and AR-I-81 answer `next_cursor` (not `next`, as spec 6.3 and 6.4 write) and take `limit` (1 to 50, default 50) besides `after`, as AR-I-01 states for every list that DC-U-12 pages and as AR-I-21 does; `50-architecture` ranks above the spec (document feedback 1). The cursors are opaque base64url texts of `{epoch ms}.{tie breaker}` (`PageCursor`).
3. **A missing assignment row or data routing rule** (a tenant without part 7) is an `IllegalStateException` (500), not an insert: the seed import requires every task and category (`AiGatewayImporter`'s "missing" checks), so a seeded tenant always has them.
4. **`format/time.ts`** gains `fullTime` (`D Mon YYYY, HH:MM:SS`, DC-S11-03) and `localInstant` (a `datetime-local` value in the viewer time zone); they belong with `viewerTime`.
5. **"Add provider" also offers `openai-embed`** for SL-T-1 and SL-T-2 in the seeded tenant: it is an active provider of kind `openai`, an allowed kind (spec 6.7 item 2's rule, applied as written; document feedback 2).
6. **Earlier tests changed beyond additions** (spec Section 8 item 4): the header and content texts with the two new navigation items (`header.test.tsx`, `app/content.test.tsx`, and the header text of `tests/e2e/incidents.spec.ts` and `dashboard.spec.ts`), the route table (`routes.test.ts`, `/ai` and `/audit` between `/routing` and `/setup` so the earlier P-38 assertions stay), the fixture of AR-I-25 (`rerun_running: false`), the expected `@ai-down` pattern in `deploy/test_local_script.py`.
7. **Deep-dive test details**: the filter row of the audit trail wraps at 1280 px (the "From" and "To" inputs go to a second row), so VD-L-12's test checks VD-C-53's bottom alignment per row instead of one row; "Refresh" on the AI settings screen drops the unsaved list but leaves a shown refusal (spec 6.7 item 1 names only unsaved changes; spec 6.7 item 2 has a later "Save" clear it). The re-run test of the deep dives holds AR-I-26's request 500 ms (as P-38's connection test does), so "Re-running…" can be seen however fast an unreachable re-run ends.
8. **Size**: `tools/loc.sh` 3,714, above L's 3,500 (spec Section 8 item 2; estimate about 3,000). The overrun is in `web/src` (the AI settings view and page about 1,000 lines with the texts; the estimate counted about 650 for those parts) and `app/src/main` (about 1,500 against 1,050: the API types and the two controllers' answer records). The code was compacted once (shared save row, field and button components; one details-line builder; one audit chain walk); the rest is the screens' content. The owner decides whether the size is accepted (BP-R-05 bounds estimates; the done-check names 3,500).

## 4. Document feedback

1. **AR-I-01 vs spec 6.3/6.4**: the spec's answers name the cursor `next`; AR-I-01 names it `next_cursor` and asks for `limit`; built as AR-I-01 (deviation 2).
2. **DC-S09-02 "Add provider"**: with the seeded providers, "configured active providers of an allowed kind not yet in the list" includes the OpenAI embedding model for the chat tasks (kind `openai`); a save with it would succeed and SL-T-1 would call an embedding model. The allowed providers are per kind (DM-E-71); the documents may want a per-provider purpose.

## 5. Blocking questions

None.

## 6. Versions introduced (BP-R-08)

None (no new dependency).

## 7. Values recorded under `docs/`

None (spec Section 9). The screenshots are in `docs/packages/P-39-screens/` (review material, done-check item 3).

## 8. Owner-run results

None (no owner-run step). Done-check item 3 ran in this session (lab profile `test`):

| Step | Result |
| --- | --- |
| `deploy/local.sh up --profile test` | Tenant ready at `demo.vigil.test` (a second `up` before the final storm run built the last code: the first run's screenshot showed the audit trail's incident numbers wrapping, against VD-C-54's "as VD-C-06's number", now `white-space: nowrap`). |
| `deploy/local.sh e2e` | **56 passed**, exit 0. The first run found the header text of `incidents.spec.ts` and `dashboard.spec.ts` without the two new navigation items (deviation 6), 54 passed, 2 failed; fixed, then `deploy/local.sh reset` ("Reset completed in 12 s") and this run. |
| `deploy/local.sh e2e editor` | **31 passed** (1.5 min), exit 0. |
| `deploy/local.sh e2e setup` | **17 passed** (36 s), exit 0. |
| `VIGIL_STORM_RESULTS=$HOME/storm-results tests/acceptance/storm/with-playwright.sh` | Exit 0: the driver in mode `immediate` with 33 `PASS` lines and no `FAIL` (`storm-immediate-20261201T072838Z.json`), the storm tests **36 passed** (3.6 min), then, with `claude-fake` and `openai-fake` stopped, the deep dives **16 passed** (26 s): SB-D03 (the unavailable warning above the Claude result, P1 and Database Operations unchanged; the local model's result "Re-run by Platform Administrator"; the filtered log "One investigation of INC-0002", "Requests to external providers: 2", local model fallback 2 Succeeded, OpenAI fallback 1 Unreachable, Claude chosen Unreachable), SB-D04 (only In-house lines, "Requests to external providers: 0"), SB-D05 (the allowed lines, "Incident history" for the two local models only, the OpenAI row Succeeded 0, Unreachable 2, 0.0000, Claude's cost above 0), SB-D06 ("126 events" of "Alert grouped" for INC-0002, the seven event types with the acknowledgement by Hira Baig (NOC L1), the configuration changes with the seed import, routing rules revision 2 and the AI settings changes by Platform Administrator, a change's marked details). Earlier runs of this step: the first failed in SB-D03 (a race between the test's held request and its `unroute`), fixed; the deep dives were then iterated alone against the installation, which found the audit filters read before their answer and the later tests' sign-in, both fixed, then two full runs passed. |
| `deploy/local.sh down --volumes` | Exit 0. |

Screenshots (`docs/packages/P-39-screens/`, 6 files, 8 to 97 kB each, from the deep-dive tests of the last run): `p39-ai-providers.png` (the provider blocks after SB-D03 step 4, "Saved."), `p39-ai-usage-log-filtered.png` (the usage log filtered to SB-D03's re-run), `p39-ai-usage-tables.png` (the usage tables of SB-D05), `p39-workspace-ai-section.png` (the AI investigation section with the unavailable warning, the re-run control and the link), `p39-audit-inc-0002.png` (the audit trail filtered by INC-0002; the top 1,400 px of the page, reduced to 256 colours to stay under 400 kB), `p39-audit-configuration-details.png` (a configuration change's details with the marked lines). The sticky environment banner covers the top of the element screenshots of the AI settings sections.

## 9. Lines of production code

`tools/loc.sh origin/main HEAD`: 3,714 (deviation 8).

## 10. Gate command result

`tools/check-all.sh` in this session at commit `fc9361f` (the last code commit; later commits change only this report): **all checks passed** (exit 0). Step (2) `./mvnw -B verify`: BUILD SUCCESS (Java unit tests 219, integration tests 879 + 13 + 37, no failure; web: lint, Prettier, `tsc --noEmit`, Vitest 72 files with 308 tests, build). Step (3): `ruff` clean; pytest 626 passed, 1 skipped, 6 deselected, with the tests marked `lab` (the branch changes `deploy/local.sh`). Steps (4) to (7): shellcheck clean; data checks 49, 0 failed; compose validation; traceability.

An earlier run at `27a6c4a` (before the compaction of deviation 8) also passed.

## 11. Follow-up items for later packages

- P-40: SB-D02's audit selection and SB-D07 on the demo installation (spec Section 5); the deep dives run in the suite `storm`, which `e2e.yml` runs with `with-playwright.sh`.
- Document feedback 2 (an embedding provider offered for the chat tasks).

## 12. Pull request text

Title: `P-39: AI settings, re-run and audit trail screens`

Builds the AI settings screen DC-S09 (`/ai`) with AR-I-60 to AR-I-64 (task assignments with DC-TX-11's refusals and one `configuration_changed` event per changed save, the SL-T-3 provider with its confirmation and `TaskProviderChanged`, data routing, usage and cost, the usage log with its request group filter), the re-run control and usage link of DC-S03-09 with AR-I-26 and AR-I-25's `rerun_running`, and the audit trail screen DC-S11 (`/audit`) with AR-I-81 and AR-I-82 (filters including merged incidents, details with the differing lines marked); the navigation items; the look of `45-visual-design` v1.10; the deep dives SB-D03 to SB-D06 in the Playwright suite `storm`.

Requirements: SL-A2-02, SL-A2-05, SL-A2-07, SL-A2-08, SL-A4-03, SL-A4-09, SL-A4-11, PM-M03-03, PM-M17-07, PM-M18-01, PM-M18-04, DM-E72-R1, DM-C-07, DC-S03-09, DC-S09-01 to DC-S09-05, DC-S11-01 to DC-S11-04, DC-TX-10, DC-TX-11, DC-U-04, DC-U-11, DC-U-12, DC-U-15, DC-U-16, AR-I-26, AR-I-60 to AR-I-64, AR-I-81, AR-I-82, AR-W-01, VD-R-01, VD-R-05, VD-R-10, VD-R-13, VD-L-11, VD-L-12, VD-C-48 to VD-C-55.

Report: `docs/packages/P-39-report.md`.
