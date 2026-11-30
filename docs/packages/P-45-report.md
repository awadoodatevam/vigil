# P-45 — Report: Workflow test replay, publish and versions screens

| Field | Value |
| --- | --- |
| Package | P-45 Workflow test replay, publish and versions screens (spec `docs/packages/P-45.md`) |
| Branch | `p-45-workflow-replay-publish-versions` |
| Pin date (BP-R-08) | 30 November 2026 |
| Built by | Claude Code, cloud session in the environment `vigil` (Temurin 25.0.4.1) |
| State | Built; the gate command passes (Section 10). Done-check item 3 in this session (lab profile `test`): `deploy/local.sh up`, `deploy/local.sh e2e`, `deploy/local.sh e2e editor`, `with-playwright.sh` and `deploy/local.sh down --volumes` (Section 8). `tools/loc.sh` 1,052 (size M). No owner-run steps; the owner looks at the editor on the Mac before merging (spec Section 10 item 2). |

## 1. What was built

| Part | Requirement IDs |
| --- | --- |
| **AR-I-49 with the draft's violations** (spec 6.2): `TestReplayView` gains `violations` (`vigil.workflows.api.ValidationViolation {rule, stepId, output, message}`), read by `WorkflowRecords.violations` from the result's `validation_result` in the stored order; an empty list for a version replay or a valid draft. `TestReplayController` answers `violations` (`step_id` and `output` `null` when not set); `vigil-api.yaml` adds the property (required) to `TestReplay`. | AR-I-49, DM-E49-R2 |
| **Top bar** (spec 6.3, `TopBar.tsx`): in DC-S06-03's order "… Auto layout", "Test replay" (both modes, `run_test_replay`), "Publish" (Editing mode, `publish_workflow`; disabled while there are unsaved changes with "Save the draft first." beside it, and while a publish runs; "Could not publish. {reason}" under it), "Versions" (both modes; `aria-pressed`, pressed while its panel is open), zoom in, zoom out, "Fit". The three controls are shown only when the page gives their props (the viewer's permissions), so P-37's markup is unchanged without them. | DC-S06-03, DC-S06-01, DC-U-05, VD-C-35 |
| **Publish** (spec 6.4 items 1, 2 and 4, `WorkflowPage.tsx`): "Publish" asks DC-U-11's question with `{n}` = active + 1 ("Publish" primary, "Cancel"); "Publish" in the dialog sends AR-I-45 with the draft's revision. 200: "Version {n} published." (from the answer), AR-I-40 and AR-I-42 re-read, the screen returns to Viewing mode on the new version (the re-read has no open draft), the Problems list is cleared. 422: the answer's message as a warning notice under the top bar and the validation display from `details.violations`. 409: DC-S06-11's refusal. Other failures: "Could not publish. {reason}" (a 403: "You do not have permission to do this."). The success notices stay until the next Publish, rollback, "Save draft" or replay start, or until the screen is left. | DC-S06-14, DC-U-11, DC-S06-12, PM-M24-04, VD-C-41 |
| **Validation display** (spec 6.4 item 3, `Problems.tsx`, `EditorCanvas.tsx`, `StepCard.tsx`, Editing mode only): each violation with a `step_id` gives its step a red ring (`data-problem`, `box-shadow: 0 0 0 2px var(--vd-red-600)`) and, when it names an `output`, a red output handle; the card's `title` is the step's messages joined by a line break; "Problems ({n})" under the top bar with one line per violation in the answer's order, "{step label}: {message}" for a step on the canvas (a button that selects the step), the message alone otherwise. Replaced by the violations of a later Publish or draft replay, cleared by one that passes; a version replay leaves it. | DC-S06-12, DC-S06-05, SL-WE-08, VD-C-36, VD-C-37 |
| **Test replay dialog** (spec 6.5, `ReplayDialog.tsx`): VD-C-38's native modal dialog with "Incident" (AR-I-47's incidents as "{number} {title}", newest first, the first chosen; or "No incident can be replayed yet." in the select's place) and "Workflow" ("Current draft (revision {r})" first when a draft is open, disabled with "Save the draft first." under the select while there are unsaved changes; then every version of AR-I-42 as "Version {n}", newest first; the draft chosen when it can be, else the active version); "Cancel" and "Start" ("Start" disabled without an incident). "Cancel" and Escape send nothing. "Start" sends AR-I-48; 201 closes the dialog and opens the panel on the answered id (replacing an open one) and, for a draft, updates the validation display from the result's `violations`; 409: DC-S06-11's refusal under the buttons; other failures "Could not start. {reason}". `Loading` and `PartError` while AR-I-47 or AR-I-42 load or fail. | DC-S06-13, SL-A2-06, VD-C-38 |
| **Test replay panel** (spec 6.6, `ReplayPanel.tsx`, `queries.ts`, `useLiveTopics.ts`): a card under the editor row, scrolled into view when it opens; reads AR-I-49 and subscribes to `test-replay:{id}` while open (`editorTopics`; `topicQueries` maps the topic to the query `["test-replay", id]`, re-read on each notice). In order: the "Test" tag; "Test replay of {number} on draft revision {r}" or "… on version {n}"; "Running", "Completed" or "Failed: {failure reason}"; "Close"; the routing line "Routing (dry run, rules revision {r}): {severity}, owner {team}, informed {teams or 'none'}" (informed in AR-I-49's order) when there is a dry run; one line per path step with the "Test" tag, position, label, step type display name, output display text as a stage chip, "+{m}:{ss}" from `offset_s` and the note; the footer "Test only. No ticket, message, AI call or command was made.". `Loading` and `PartError` with "Try again". | DC-S06-13, DC-U-10, DM-E49-R1, DC-TX-09, DC-TX-11, AR-I-04, VD-C-39 |
| **Versions panel and rollback** (spec 6.7, `VersionsPanel.tsx`): in the editor row's right column in place of the parameter panel (selecting a step selects it on the canvas only); "Close" or "Versions" again closes it; per version newest first "Version {n}" and "Active" (a state chip in the "Resolved" colours), the origin ("Seed", "Published from a draft", "Rollback to version {m}"), the publisher (a module as "{product} (automatic)") and the time (DC-U-07), the change list lines as AR-I-42 answers them or "First version" for version 1, and with `publish_workflow` "Roll back to this version" on every version that is not active. Its question (DC-U-11, `{k}` = active + 1, "Roll back" primary) sends AR-I-46; 200: "Version {k} published (rollback to version {m})." and AR-I-40 and AR-I-42 re-read (an open draft stays); 404 or 409: DC-S06-11's refusal; other failures "Could not roll back. {reason}" under the control. | DC-S06-15, DC-U-11, DC-TX-08, SL-WE-09, PM-M24-04, VD-C-40, VD-C-41 |
| **Look** (`45-visual-design` v1.6): VD-L-08 (success notice, publish refusal, Problems list, then the banner, each 16 px apart; the Versions panel 320 px in the right column; the replay panel 16 px under the row), VD-C-35 to VD-C-41 in `editor.module.css` and `canvas.module.css` (`.editing`); the tokens of v1.0 only; no new token or component. | VD-L-08, VD-C-35 to VD-C-41, VD-R-01, VD-R-05, VD-R-10, VD-R-13 |
| **`README.md`**: "Interfaces of `vigil-workflows`" (`TestReplayView.violations`), "Folders of `vigil-web`" (P-45 (built)), the `@editor` suite's description. | BP-DC-06 |

## 2. Tests added

| Test | IDs |
| --- | --- |
| `vigil.api.TestReplayApiIT` (adds 1): "AR-I-49 a draft replay answers its violations; a version replay answers none". `vigil.workflows.TestReplayIT` (adds 1): "DM-E49-R2 the result's view holds the stored violations". `vigil.api.ContractIT` (changed): the scenarios "replay of a draft with a violation (failed)" (AR-I-48) and "draft result with its violations" (AR-I-49). | AR-I-49, DM-E49-R2 |
| `web/src/editor/problems.test.tsx` (new, 4): "DC-S06-12 the Problems list, its lines and a click that selects the step"; "DC-S06-05 a step with a problem has a red outline and its messages on hover, a named output a red handle"; "VD-C-36 the Problems list's parts"; "VD-C-37 the outlines". | DC-S06-12, DC-S06-05, VD-C-36, VD-C-37 |
| `web/src/editor/publish.test.tsx` (new, 4): "DC-S06-14 Publish asks first and returns to Viewing mode on the new version"; "DC-U-11 the Publish and Roll back questions and buttons"; "DC-S06-03 Publish is disabled with Save the draft first while there are unsaved changes"; "DC-S06-01 Test replay, Publish and Roll back only with their permissions". | DC-S06-14, DC-U-11, DC-S06-03, DC-S06-01 |
| `web/src/editor/replay.test.tsx` (new, 8): the eight titles of spec Section 7. | DC-S06-13, DC-U-10, DM-E49-R1, DC-TX-09, DC-TX-11, AR-I-04, VD-C-39 |
| `web/src/editor/versions.test.tsx` (new, 3): the three titles of spec Section 7. | DC-S06-15, DC-TX-08, SL-WE-09 |
| `tests/e2e/editor.spec.ts` (adds 9, `@editor`, after P-37's tests): "SL-WE-08 a draft with a problem is not published"; "DC-S06-13 with no incident: No incident can be replayed yet. and Start disabled"; "SL-A2-06 SB-D02 steps 4 and 9"; "SL-A4-06 the editor's test replay, versions, publish and rollback"; "PM-M24-04 publish and rollback through vigil-workflows"; "VD-L-08 the Problems list, the success notice and the Versions panel in their places"; "VD-R-01 the texts of P-45's parts"; "VD-R-05 the text pairs of P-45's parts"; "VD-R-10 the editor with the Versions panel at 1280 px". | SL-WE-08, DC-S06-13, SL-A2-06, SL-A4-06, PM-M24-04, VD-L-08, VD-R-01, VD-R-05, VD-R-10 |
| `tests/e2e/storm.spec.ts` (adds 2, `@storm`, at its end): "SL-A2-06 a test replay of the storm incident on the draft of version 2"; "DC-S06-13 a version replay of the storm incident shows its path". | SL-A2-06, DC-S06-13 |

Test support: `web/src/test/editor.ts` (adds the versions of AR-I-42 after SB-D02 steps 4 and 9, a test replay result of AR-I-49 and `elementButtons`, the buttons of an element tree for the click of a Problems line).

## 3. Deviations from the spec

1. **Earlier tests changed beyond additions** (spec Sections 6.1, 7 and 8 item 4 say "unchanged except the additions"), because the spec's own requirements change what they assert:
   - `web/src/live/topics.test.ts` (P-30): `topicQueries("test-replay:x")` was asserted to re-read nothing; spec 6.6 item 1 maps it to the result's query, so it now expects `[["test-replay", "x"]]`.
   - `tests/e2e/editor.spec.ts` (P-37): "DC-S06-02 presenter sees Viewing mode only" and "VD-R-01 the editor's texts" assert the complete list of top bar buttons; they now include "Versions" (presenter) and "Test replay", "Publish", "Versions" (admin), DC-S06-03's order.
   - `tests/e2e/editor.spec.ts` (P-37): with P-45's controls the top bar does not fit one row at 1280 px while "Unsaved changes" and "Save the draft first." are shown (VD-C-30's row wraps to two rows, 88 px instead of 56 px), so the editor row moves 32 px down after the first change of an editing session; P-37's drag tests then grabbed handles at or below the window's bottom edge and failed. The suite's `openEditor()` and its step 1 test now call `keepCanvasInPlace()` (a `ResizeObserver` in the page that scrolls the page by the top bar's change of height, so the canvas stays where P-37's tests expect it), and "SL-WE-06 zoom, pan, Fit and Auto layout" polls its last position check (the scroll runs one frame after the change). `openEditor()` takes the banner text (default version 1's). No assertion of P-37 was weakened. See document feedback 1.
2. **The P-37 Vitest tests stay unchanged** because `TopBarProps` gains "Test replay", "Publish" and "Versions" as optional props (`onTestReplay`, `publish`, `versions`) and `EditorViewProps` its parts as optional props; the page always gives "Versions" and gives the others by permission.
3. **Not specified, chosen**: "Start" is also disabled while AR-I-48 runs, and "Roll back to this version" while AR-I-46 runs; the dialog reads AR-I-47 afresh each time it opens and shows `Loading` / `PartError` (DC-U-09) while AR-I-47 or AR-I-42 load or fail; AR-I-42 is read in Viewing mode while the dialog or the Versions panel is open; the publish refusal (422 message) is part of the validation display: replaced or cleared with it, and not shown in Viewing mode; a rollback refused with 404 or 409 shows DC-S06-11's refusal under the top bar, as a refused save (until the next read of AR-I-40); an owner team missing from a dry run would read "none" (DC-TX-00).
4. **The storm test's escalation note** checks one of DC-TX-09's Escalation forms (spec Section 7). With the driver in mode `immediate` the storm incident is acknowledged within seconds, so the note reads "Acknowledged at +0:06." and there is no simulated escalation; SB-D02 step 3's "at least one simulated escalation" holds only in mode `script` (the owner's demo timing).

## 4. Document feedback

1. **VD-L-07's row height assumes a one-row top bar** ("the top bar about 56px" in `calc(100vh - 230px)`). With DC-S06-03's complete list (P-45's three controls and "Save the draft first.") the top bar wraps to two rows at 1280 px in Editing mode while there are unsaved changes (88 px), so the row moves 32 px down and the page scrolls 32 px more; nothing scrolls sideways (VD-R-10 holds) and VD-C-30 allows the wrap. The screen is built as written; if the owner wants the canvas not to move, `45-visual-design` would need a change (Example: a row height computed from the top bar's height, or a shorter top bar).
2. **SB-D02 step 3's escalation acceptance** depends on the storm's acknowledgement time (deviation 4); the storm suite runs with the driver's mode `immediate`, where the replay shows "Acknowledged at +{m}:{ss}." only.

## 5. Blocking questions

None.

## 6. Versions introduced (BP-R-08)

None (no new dependency).

## 7. Values recorded under `docs/`

None (spec Section 9). The screenshots are in `docs/packages/P-45-screens/` (review material, done-check item 3).

## 8. Owner-run results

None (no owner-run step). Done-check item 3 ran in this session (lab profile `test`):

| Step | Result |
| --- | --- |
| `deploy/local.sh up --profile test` | Exit 0; tenant ready at `demo.vigil.test`. |
| `deploy/local.sh e2e` | **54 passed**, exit 0 (every suite but `@storm`, `@control`, `@live`, `@editor`, then `@ai-down`). |
| `deploy/local.sh e2e editor` | **30 passed** (1.4 min), exit 0: P-37's 21 and P-45's 9. (The first run failed in P-37's first test: the top bar wrap of deviation 1; fixed, then this run.) |
| `VIGIL_STORM_RESULTS=$HOME/storm-results tests/acceptance/storm/with-playwright.sh` | Exit 0: the driver in mode `immediate` with 33 `PASS` lines and no `FAIL` (SB-S01 to SB-S09, SB-TL-05, SB-R-06; AR-Q-07 "no secret of the installation in the log of this run"), result file `storm-immediate-20261130T110309Z.json`; the suite `storm` **35 passed** (3.5 min), with the two replay tests of Section 2 (the storm incident is INC-0002; the draft replay: "Completed", the routing line "Routing (dry run, rules revision 1): P1, owner Database Operations, informed VAS Service Owners", 14 lines each with "Test", the notes of DC-TX-09). (The first run had 34 of 35: the draft replay test also expected a simulated escalation, deviation 4; that expectation was removed, then this run.) |
| `deploy/local.sh down --volumes` | Exit 0. |

Screenshots in `docs/packages/P-45-screens/` (1280 × 720 full pages): `editor-problems.png` (a refused Publish: the warning notice, "Problems (5)" and the red ring on the new Condition with its panel), `editor-publish-dialog.png` (the Publish question for version 2), `editor-versions.png` ("Version 2 published." and the Versions panel with version 2's change list), `editor-replay-dialog.png` (the test replay dialog without an incident, over the Problems list and the Versions panel), `storm-replay-draft.png` (the test replay panel of INC-0002 on draft revision 2 after the storm run); 94 to 227 kB each.

## 9. Lines of production code

`tools/loc.sh origin/main HEAD`: 1,052 (size M, at most 2,000; estimate about 1,150).

## 10. Gate command result

`tools/check-all.sh` in this session: **all checks passed** (exit 0). Step (2) `./mvnw -B verify`: BUILD SUCCESS (Java unit tests 218, integration tests 841 + 13 + 37, no failure; web: lint, Prettier, `tsc --noEmit`, Vitest 68 files with 270 tests, build). Step (3): `ruff` clean; pytest 584 passed, 1 skipped, 42 deselected (the tests marked `lab` left out: the branch changes no lab path). Steps (4) to (7): shellcheck clean, the data checks 49 of 49, compose validation, traceability. That run was at `6e77e09`; the later commits change only `tests/e2e/editor.spec.ts`, `tests/e2e/storm.spec.ts`, this report and its screenshots. For them: ESLint, Prettier and `tsc --noEmit` of `tests/e2e/` pass, and `tools/check-all.sh --part rest` passes at the report's commit (exit 0; pytest 584 passed, 1 skipped, 42 deselected; data checks 49 of 49; compose validation; traceability).

## 11. Follow-up items for later packages

- P-38: the routing change of SB-D02 step 2; after it, a replay of the storm incident informs Customer Care (the routing line and the Notification note).
- Document feedback 1 (the top bar's wrap and VD-L-07) for the owner.
- With P-45 the editor is complete (DC-S06-01 to DC-S06-15); a release to the demo installation can follow (spec Section 10 item 7).

## 12. Pull request text

Title: `P-45: Workflow test replay, publish and versions screens`

Completes the workflow editor DC-S06: "Test replay", "Publish" and "Versions" in the top bar; the validation display (red outlines with the messages on hover, the "Problems ({n})" list) on Publish and on a draft replay; the test replay dialog and the test replay panel with its "Test" tags, live on `test-replay:{id}`; Publish with its confirmation ("Version {n} published.", back to Viewing mode); the Versions panel with rollback and its confirmation. AR-I-49 answers the draft's stored violations. The `editor` suite runs SB-D02 steps 4 and 9 and a refused Publish in a browser; the `storm` suite replays the storm incident on the draft of version 2 and on version 1.

Requirement IDs built: SL-A4-06, SL-A2-06, SL-WE-08, SL-WE-09, PM-M24-04, DC-S06-01, DC-S06-03, DC-S06-05, DC-S06-12, DC-S06-13, DC-S06-14, DC-S06-15, DC-U-10, DC-U-11, DC-TX-08, DC-TX-09, DC-TX-11, DM-E49-R1, AR-I-04, AR-I-49, VD-R-01, VD-R-05, VD-R-10, VD-R-13, VD-L-08, VD-C-35 to VD-C-41.

Report: `docs/packages/P-45-report.md` (deviation 1: earlier tests changed because the top bar's complete list wraps at 1280 px; document feedback 1). Screenshots: `docs/packages/P-45-screens/`.
