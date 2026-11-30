# P-38 — Report: Routing rules and setup screens

| Field | Value |
| --- | --- |
| Package | P-38 Routing rules and setup screens (spec `docs/packages/P-38.md`, with amendment BP-A-40) |
| Branch | `p-38-routing-setup-screens` |
| Pin date (BP-R-08) | 30 November 2026 |
| Built by | Claude Code, cloud session in the environment `vigil` (Temurin 25.0.4.1) |
| Fix round | Fix round 1 (Claude project review, 1 Dec 2026): M1, L2; `45-visual-design` v1.9 (Section 13) |
| State | Built; the gate command passes (Sections 10 and 13). Done-check item 3 in this session (lab profile `test`): Sections 8 and 13. `tools/loc.sh` 2,493 (size L). No owner-run step. |

## 1. What was built

| Part | Requirement IDs |
| --- | --- |
| **AR-I-55, AR-I-56** (`vigil.api.RoutingController`, spec 6.2): `GET /api/v1/routing/rules` answers `{revision, saved_by, saved_at, rules}` from `RoutingService.ruleSet` (404 without a rule set); `PUT /api/v1/routing/rules` reads `{base_revision, rules}` (a part of a condition `null` or empty is left empty; an unknown `field`, `operator`, `severity` or `owner_mode` key and an `IllegalArgumentException` of `saveRuleSet` are 400), calls `saveRuleSet` for the signed-in user and answers the new revision; 409 and 422 (`details` `{problems, places}`) come from `saveRuleSet` unchanged. | AR-I-55, AR-I-56, PM-M10-01 |
| **AR-I-70 to AR-I-75** (`vigil.api.SetupController`, spec 6.3): the active sources by name with the connector instance's address, health, last test and the three thresholds in seconds; the connection test (`IntakeService.testSource`, no transaction open; a failed test is a 200); the address change; the current generation; the multipart import (the part's file name without any path; 201; 400 without the field `file` or a file name; 413 above the multipart limit; 422 with `importFile`'s problems); the readiness gaps. All eight in `vigil-api.yaml`. | AR-I-70 to AR-I-75, PM-M07-01 |
| **`vigil-setup`** (`vigil.setup.api.SetupService`, `ReadinessGap`, `GapType`; `vigil.setup.Setup`, spec 6.4): `readinessGaps` derived on every call (servers without an active owner team, services without criticality, active sources not healthy; by gap type, name, key; no listener, CTX-D-109 (2), BP-A-40); `changeSourceAddress` in one transaction: `FORBIDDEN`, `NOT_FOUND`, `INVALID` with DC-S07-02's message (1 to 500 characters, `java.net.URI`, scheme `http`/`https` in any case, a host), nothing written for an unchanged address, else `ConnectorService.changeAddress` and one `configuration_changed` event (subject `ConnectorInstance`, summary "Monitoring source '{name}': address changed.", details `{area: sources, before: {address}, after: {address}}`). No allowed dependency added. | DM-E-81, PM-M22-01, PM-M22-02, DM-C-07, DC-TX-10 |
| **`vigil-connectors`**: `ConnectorService.changeAddress` (address, `updated_at` and `updated_by` of the instance in the caller's transaction; `NOT_FOUND`; no audit event of its own). | PM-M22-01 |
| **Nesting limit** (`ServiceMapFile`, spec 6.5, BP-A-39): the depth of collections counted over the parsed events right after the YAML parser's problem text and before the anchors check; a collection at depth 11 refuses the file with "collections are nested more than 10 levels deep (line {n})". snakeyaml-engine's `Parse` reads 100,000 nested `[` without recursion (spec Section 11's assumption holds; the import answers 422, not 500). | AR-B-06 |
| **Routing rules screen** (`web/src/routing/`, spec 6.6): `/routing`, `SignedInLayout` without topic or interrupted line; AR-I-55 and AR-I-50 on opening and on "Refresh" (Viewing mode only, disabled while a read runs); `Loading`, `PageError`. Viewing: the explanation, "Revision {r}, saved by {actor} at {time}.", "Edit rules" (`manage_routing` only), "Saved as revision {r}." for 5 s; one card per rule (position pill, name, "When: …" or "Always (default rule)", "Severity:" with the badge, "Owner: …", "Informed: …"; DC-TX-06 comparison texts with the value inputs' texts, a key not in the reference lists as the key; team lists by name). Editing: "Add rule", "Save", "Cancel"; per rule "Name" (100 characters), "Conditions" (P-37's comparison row with `ROUTING_FIELDS` and no entry checks, "Remove", "Add condition"; "Always (default rule)" for the last rule), "Severity", "Owner", "Team"/"Fallback team", "Informed teams", "Also inform the owners of affected services", "Move up", "Move down", "Remove". Save sends AR-I-56; 422 problems under the places their `places` entries name; 409, 400 and others "Could not save. {reason}"; 403 the DC-U-05 text. | SL-A4-08, PM-M10-01, DC-S08-01 to DC-S08-04, DC-TX-06, DC-TX-11, DC-U-15, VD-L-10, VD-C-45 to VD-C-47, VD-S-12 |
| **Setup screen** (`web/src/setup/`, spec 6.8): `/setup`, `SignedInLayout` with the interrupted line and `updateKeys` the two polled reads; AR-I-70 and AR-I-75 every 3 s, AR-I-73 on opening and after an import (404 → the generation line not shown); each section `Loading` / `PartError`. Source cards (name, kind chip, address, health in green or the warning colour with "last contact {age} ago" updated every second or "no contact yet", the last test, the thresholds sentence, "Test connection" with "Testing…", "Edit address" with the field, "Save", "Cancel", the 422 message and "Saved." for 5 s). Service map card (generation line, the file input "Import service map file", "Import", the note, the success notice or the refusal with its problem list, "Could not import. {reason}"). Readiness gap lines or "No readiness gaps.". | SL-A4-07, SL-A2-01, PM-M22-01, PM-M22-02, PM-M07-01, DC-S07-01 to DC-S07-04, DC-U-16, AR-I-05, DC-TX-11, DC-U-15, VD-L-09, VD-C-42 to VD-C-44, VD-S-11 |
| **Shared changes** (spec 6.7): `ComparisonRow` exported with `fields` and `entryChecks`; `ROUTING_FIELDS`; `/routing` and `/setup` in `ROUTE_TABLE` (not lazy); "Routing rules" and "Setup" after "Workflow" in `NAVIGATION`; DC-S02-02 item (3)'s value a link to `/setup` (`color: inherit`, underlined on hover and focus); `SignedInLayout.updateKeys`; `apiPostForm` in the API client for the multipart import. | DC-U-04, AR-W-01, DC-S02-02, VD-C-05 |
| **Tooling** (spec 6.10): `tests/e2e/fixtures/02-service-map.yaml` with `tools/test_e2e_fixtures.py`; `deploy/local.sh e2e` without a suite leaves out `@setup`; the reset moved from `editor.spec.ts` to `helpers.ts`; `README.md` and `CLAUDE.md`. | BP-DC-06 |

## 2. Tests added

| Test | IDs |
| --- | --- |
| `vigil.api.RoutingApiIT` (new, 3): "AR-I-55 the current revision with its rules, saved by and saved at"; "AR-I-56 a save answers the new revision; 409 for an old base revision; 422 with problems and places; 400 for an unknown field; 403 without manage_routing"; "PM-M10-01 a save through the operation is a new revision with its audit event". | AR-I-55, AR-I-56, PM-M10-01 |
| `vigil.api.SetupApiIT` (new, 7): "AR-I-70 …"; "AR-I-72 …"; "AR-I-71 …"; "AR-I-73 the current generation"; "AR-I-74 …"; "AR-B-06 a file nested 11 collections deep is refused with the nesting message, not a 500" (also 100,000 `[`); "AR-I-75 the gaps in order". | AR-I-70 to AR-I-75, AR-B-06 |
| `vigil.setup.ReadinessGapsIT` (new, 2): "DM-E-81 …" (an inactive owner team, in order); "PM-M22-02 the seeded tenant has the two gaps of SB-D01 step 5". | DM-E-81, PM-M22-02 |
| `vigil.setup.SourceAddressIT` (new, 5): "DM-C-07 an address change writes one configuration_changed event with before and after"; "DC-TX-10 the summary …"; "PM-M22-01 the next connection test uses the new address" (WireMock passed; a closed port failed, `disconnected`; saving changes no health); "DM-C-07 an unchanged address writes no event"; "DC-S07-02 FORBIDDEN, NOT_FOUND and INVALID". | DM-C-07, DC-TX-10, PM-M22-01 |
| `vigil.servicemap.ServiceMapFileTest` (adds 1): "AR-B-06 a file nested more than 10 levels is refused with BP-A-39's message, also 100,000 '['". | AR-B-06 |
| `ContractIT` (the eight operations, every response); `PermissionIT` (adds 1: "AR-I-55 to AR-I-75 the P-38 operations refuse a user without their permission before running"); `ExternalCallGuardIT` (adds 1: "AR-Q-04 the connection test operation AR-I-71 refuses to run inside a transaction"). | AR-I-55 to AR-I-75 |
| `web/src/routing/rules.test.tsx` (new, 7) and `web/src/setup/setup.test.tsx` (new, 8): the names of spec Section 7. | DC-S08-01 to DC-S08-04, DC-TX-06, VD-C-46, DC-S07-01 to DC-S07-04, DC-TX-11, DC-U-16, AR-I-05, VD-C-44 |
| `web/src/layout/header.test.tsx` (adds "DC-U-04 the navigation lists Routing rules and Setup after Workflow"), `incidents/strip.test.tsx` (adds "DC-S02-02 item 3 links to the setup screen"), `app/routes.test.ts` (adds "AR-W-01 /routing and /setup"). | DC-U-04, DC-S02-02, AR-W-01 |
| `tools/test_e2e_fixtures.py` (new). | spec 6.10 |
| `tests/e2e/setup.spec.ts` (new, `@setup`, serial, 16, after a reset): the tests of spec Section 7 plus "SL-A4-07 the setup screen" and "SL-A4-08 the routing rules screen" (see deviation 6). | SL-A2-01, SL-A4-07, SL-A4-08, PM-M07-01, DC-S07-01 to DC-S07-04, DC-S08-01, DC-S08-03, DC-S08-04, DC-U-15, DC-TX-11, VD-L-09, VD-L-10, VD-C-46, VD-R-01, VD-R-05, VD-R-10 |
| `tests/e2e/incidents.spec.ts` (adds 2): "DC-S02-02 item 3 opens the setup screen"; "VD-C-05 item 3's link keeps the strip's colours". `tests/e2e/storm.spec.ts`: "SL-A2-06 SB-D02 step 2 on the routing rules screen" before P-45's replay tests, which now expect rules revision 2 with Customer Care. | DC-S02-02, VD-C-05, SL-A2-06 |

Test support: `vigil.setup.SetupFixture` (the demo tenant with the monitoring secrets and a WireMock server that passes both connection tests); `DemoWorkflowFixture` gains a constructor with extra secrets.

## 3. Deviations from the spec

1. **`ConnectorService.changeAddress` takes a fourth parameter `Actor updatedBy`** (spec 6.4 item 3 names three): DM-E-10's `updated_by` is required and `connector_instance` has `updated_by_kind` with a check; the change is the user's, so the instance records the user, as the audit event does.
2. **Earlier tests changed beyond additions** (spec Section 8 item 4): they asserted the old navigation, routes and strip. `web/src/layout/header.test.tsx` and `web/src/app/content.test.tsx` (the header texts with "Routing rules" and "Setup"; the navigation lists); `web/src/app/routes.test.ts` (the route table; `/routing` and `/setup` left the not-found list; `/workflow` is now followed by `/routing`); `web/src/incidents/strip.test.tsx` (its text helper removes the link's tags as it removes spans; "no href" became "only `/setup`"; VD-C-05's expected markup has the link); `tests/e2e/dashboard.spec.ts`, `incidents.spec.ts` (the header texts); `tests/e2e/login.spec.ts` (its example of a screen not built yet was `/setup`, now `/audit`); `deploy/test_local_script.py` (the exclusion list with `@setup`).
3. **Item (3)'s link** is an `<a href="/setup">` whose click calls the router's `navigate` (passed down as `onOpenSetup`), not React Router's `Link`, so the strip still renders without a router in its tests; it opens the screen without a page load.
4. **Controls disabled while their request runs**: "Save" of the routing rules and of the address and "Import" (spec: "Import" while an import runs, "Test connection" while testing); this keeps a double click from sending twice.
5. **`tests/e2e/.prettierignore`** leaves out `fixtures/`: Prettier would rewrite the YAML copy, which must stay byte-for-byte equal to `02-service-map.yaml`.
6. **Two more Playwright tests**, "SL-A4-07 the setup screen" and "SL-A4-08 the routing rules screen": spec Section 7 proves SL-A4-07 and SL-A4-08 with the suite's other tests, but `tools/trace.py --check` needs a test whose name starts with each ID; for the same reason `SourceAddressIT`'s first test is three (DM-C-07, DC-TX-10, PM-M22-01).
7. **`ExternalCallGuardIT`** calls AR-I-71's handler method by reflection (the controller is package-private in `vigil.api`): inside a transaction it throws "external call inside a transaction" with no request made; outside it reaches `vigil-intake` (`NOT_FOUND` for the test tenant without sources).
8. **The source cards' grid is `repeat(auto-fit, minmax(380px, 1fr))`**, not VD-L-09's `auto-fill`: with `auto-fill` the 1,232 px content holds three 400 px tracks and the two cards stand at 400 px with an empty third track; `auto-fit` gives VD-L-09's stated result, two cards side by side, about 608 px each (document feedback 2). Resolved by `45-visual-design` v1.9 (VD-L-09 now reads `auto-fit`).
9. **AR-I-74's request** is in the OpenAPI file as `multipart/form-data` with `file` of `contentMediaType` `application/yaml`.

## 4. Document feedback

1. Spec 6.4 item 3's signature of `changeAddress` leaves out the actor that DM-E-10's `updated_by` needs (deviation 1).
2. **VD-L-09**: `grid-template-columns: repeat(auto-fill, minmax(380px, 1fr))` makes three tracks at 1,232 px, so the two cards are 400 px wide, not "about 608px each"; built with `auto-fit` (deviation 8). VD-L-09 could read `auto-fit`. Resolved by `45-visual-design` v1.9.
3. **VD-C-47**: the "Owner" select is 240 px wide, so the browser's closed select shows "Owner of the hypothesis comp…" cut (the option text itself is unchanged; VD-R-03 forbids cutting text by styling). The screenshot `routing-form-problems.png` shows it. A width of about 280 px would fit it; built as VD-C-47 says. Resolved by `45-visual-design` v1.9 (VD-C-47: at least 240 px and as wide as the longest option), built in fix round 1 (M1).

## 5. Blocking questions

None.

## 6. Versions introduced (BP-R-08)

None (no new dependency).

## 7. Values recorded under `docs/`

None (spec Section 9). The screenshots are in `docs/packages/P-38-screens/` (review material, done-check item 3).

## 8. Owner-run results

None (no owner-run step). Done-check item 3 ran in this session (lab profile `test`):

| Step | Result |
| --- | --- |
| `deploy/local.sh up --profile test` | Tenant ready at `demo.vigil.test` (the second `up` of the session built the final application code). |
| `deploy/local.sh reset`, then `deploy/local.sh e2e` | **56 passed**, exit 0 (every suite but `@storm`, `@control`, `@live`, `@editor`, `@setup`, then `@ai-down`). The first run of this step found `login.spec.ts`'s use of `/setup` as a screen not built yet (deviation 2), 55 passed, 1 failed; fixed, then the reset and this run. |
| `deploy/local.sh e2e editor` | **31 passed** (1.5 min), exit 0: P-37's and P-45's tests with the reset now in `helpers.ts`. |
| `deploy/local.sh e2e setup` | **16 passed** (39 s), exit 0. The first runs found VD-L-09's grid (deviation 8) and two assumptions of the new tests about the rule count after the save test; fixed, then this run. |
| `VIGIL_STORM_RESULTS=$HOME/storm-results tests/acceptance/storm/with-playwright.sh` | Exit 0: the driver in mode `immediate` with 33 `PASS` lines and no `FAIL`, result file `storm-immediate-20261130T191055Z.json`; the suite `storm` **36 passed** (3.6 min), with "SL-A2-06 SB-D02 step 2 on the routing rules screen" ("Saved as revision 2.", "Informed: Customer Care and the owners of affected services", the storm incident still P1 with owner Database Operations) and P-45's replays with "Routing (dry run, rules revision 2): P1, owner Database Operations, informed Customer Care, VAS Service Owners" and "Simulated: would notify Customer Care, Database Operations, NOC L1, VAS Service Owners." |
| `deploy/local.sh down --volumes` | Exit 0. |

Screenshots of the `setup` suite (1280 px wide, full page, in `docs/packages/P-38-screens/`, 4 files, 91 to 195 kB each): `setup-source-not-healthy.png` (SB-D01 step 3: Alertmanager at `:9094`, "Failed", "Disconnected" in the warning colour, its readiness gap), `setup-import.png` (SB-D01 steps 4 and 5: generation 2 imported by Platform Administrator, the success notice, the two gaps), `routing-cards.png` (the seeded rule cards), `routing-form-problems.png` (the rule forms with the refusals of DC-TX-11 under their fields).

## 9. Lines of production code

`tools/loc.sh origin/main HEAD`: 2,493 after fix round 1 (2,466 before it; size L, at most 3,500; estimate about 2,300).

## 10. Gate command result

`tools/check-all.sh` in this session, at the branch's last code commit: **all checks passed** (exit 0). Step (2) `./mvnw -B verify`: BUILD SUCCESS (Java unit tests 219, integration tests 860 + 13 + 37, no failure; web: lint, Prettier, `tsc --noEmit`, Vitest 70 files with 288 tests, build). Step (3): `ruff` clean; pytest 621 passed, 1 skipped, 6 deselected, with the tests marked `lab` (the branch changes `deploy/local.sh`, a lab path of CTX-D-067 (3)). Steps (4) to (7): shellcheck clean; data checks 49, 0 failed; compose validation; traceability.

Earlier runs of this session failed twice: Prettier of `tests/e2e/` rewrote the YAML fixture (deviation 5), and the traceability step found no test name starting with SL-A4-07, SL-A4-08 and PM-M22-01 (deviation 6); both fixed before this run.

## 11. Follow-up items for later packages

- P-39: DC-S11 shows the address change's `configuration_changed` event (area `sources`, before and after) and the routing rule changes.
- `e2e.yml` does not run the suite `setup` (as the suite `editor`, spec 6.10); the owner runs `deploy/local.sh e2e setup` on the Mac before merging (BP-L-7).

## 13. Fix round 1

From the Claude project review; the branch's commit `b5dea63` changes `45-visual-design` to v1.9 (VD-L-09, VD-C-47), built to here.

| Finding | Change | Test |
| --- | --- | --- |
| **M1** (VD-C-47 v1.9, VD-R-03): the 240 px "Owner" select cut "Owner of the hypothesis component". | `routing.module.css`: the "Owner" and "Team"/"Fallback team" fields have `min-width: 240px` and their selects `width: auto`, so each is at least 240 px and otherwise as wide as its longest option; at 1280 px the closed "Owner" select shows "Owner of the hypothesis component" whole. `routing-form-problems.png` retaken (it also now starts at the top of the page). | `tests/e2e/setup.spec.ts` (adds): "VD-C-47 the Owner select shows its longest option whole" (for a rule whose owner is "Owner of the hypothesis component": the select's `clientWidth` is at least the option text's width measured in the select's font, plus its horizontal padding and 16 px for the arrow; both selects at least 240 px; nothing scrolls sideways). |
| **L2** (DC-S02-02 item (3)): the strip's link took every click. | `Strip.tsx`: `openOnPlainClick` calls `onOpenSetup` (and prevents the browser's navigation) only for a plain main-button click; a click with Ctrl, Cmd, Shift or Alt held, or with another button, keeps the browser's own handling, so the link can open in a new tab. | `web/src/incidents/strip.test.tsx`: "DC-S02-02 item 3 links to the setup screen" adds the plain click (prevented, opened once) and the six other cases (not prevented, not opened). |
| Report | Deviation 8 and document feedback 2 and 3 resolved by `45-visual-design` v1.9; `tools/loc.sh` 2,493. | |

Results (this session, lab profile `test`):

| Step | Result |
| --- | --- |
| `tools/check-all.sh` | **All checks passed** (exit 0): Java unit tests 219, integration tests 860 + 13 + 37, no failure; Vitest 70 files, 288 tests; pytest 621 passed, 1 skipped, 6 deselected (with the `lab` tests); shellcheck; data checks 49, 0 failed; compose validation; traceability. |
| `deploy/local.sh up --profile test` | Tenant ready at `demo.vigil.test`, built from the fix round's code. |
| `deploy/local.sh reset` | "Reset completed in 12 s". |
| `deploy/local.sh e2e` | **56 passed**, exit 0. |
| `deploy/local.sh e2e setup` | **17 passed**, exit 0 (with the new VD-C-47 test). |
| `deploy/local.sh down --volumes` | Exit 0. |

## 12. Pull request text

Title: `P-38: Routing rules and setup screens`

Builds the routing rules screen DC-S08 (`/routing`) and the setup screen DC-S07 (`/setup`) with their operations AR-I-55, AR-I-56 and AR-I-70 to AR-I-75: the rule cards and forms with the save and its refusals under their places; the source cards with the connection test and the address change (through `vigil-setup` and `vigil-connectors`, with its `configuration_changed` event); the service map import with the nesting limit of BP-A-39; the readiness gaps derived on every read; the navigation items "Routing rules" and "Setup"; the link of the strip's item (3) to the setup screen; the look of `45-visual-design` v1.8; the Playwright suite `setup`, and SB-D02 step 2 in the suite `storm`.

Requirements: SL-A2-01, SL-A2-06, SL-A4-07, SL-A4-08, PM-M07-01, PM-M10-01, PM-M22-01, PM-M22-02, DM-E-81, DM-C-07, DC-S07-01 to DC-S07-04, DC-S08-01 to DC-S08-04, DC-S02-02, DC-U-04, DC-U-15, DC-U-16, DC-TX-06, DC-TX-10, DC-TX-11, AR-I-05, AR-I-55, AR-I-56, AR-I-70 to AR-I-75, AR-B-06, AR-W-01, VD-R-01, VD-R-05, VD-R-10, VD-R-13, VD-L-09, VD-L-10, VD-C-05, VD-C-42 to VD-C-47.

Report: `docs/packages/P-38-report.md`.
