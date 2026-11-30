# P-37 — Report: Workflow editor screen

| Field | Value |
| --- | --- |
| Package | P-37 Workflow editor screen (spec `docs/packages/P-37.md`) |
| Branch | `p-37-workflow-editor` |
| Pin date (BP-R-08) | 30 November 2026 |
| Built by | Claude Code, cloud session in the environment `vigil` (Temurin 25.0.4.1) |
| State | Built; the gate command passes (Section 10). Done-check item 3 in this session (lab profile `test`): `deploy/local.sh up`, `deploy/local.sh e2e`, `deploy/local.sh e2e editor`, `with-playwright.sh` and `deploy/local.sh down --volumes` all passed (Section 8). `tools/loc.sh` 2,999 (size L). No owner-run steps; the owner looks at the editor on the Mac before merging (spec Section 10 item 2). |

## 1. What was built

| Part | Requirement IDs |
| --- | --- |
| **Route, navigation, title** (spec 6.2 item 1): `/workflow` in `ROUTE_TABLE` (screen `workflow`, a lazy screen as the workspace, after `/dashboard`); the navigation item "Workflow" after "Dashboard", marked on `/workflow`; the tab title "Workflow — {product}"; the page heading "Workflow". | AR-W-01, DC-U-04, BP-R-22, DC-U-15, DC-S06-01 |
| **Data** (spec 6.2 items 2 to 4, `editor/queries.ts`, `WorkflowPage.tsx`): AR-I-40, AR-I-41 and AR-I-50 through TanStack Query, AR-I-42 in Editing mode; the topic `workflow` (with the layout's `tenant`) re-reads AR-I-40 and AR-I-42 (`topicQueries("workflow")`); in Editing mode a re-read keeps the canvas and changes only "Active: version {n}" and the banner's active version; a re-read without an open draft, or with another draft id, ends the editing session (`nextSession`). No "Refresh" and no live-interrupted line. `Loading` in a card while the first reads run, `PageError` with "Try again" when one fails; "Could not edit draft. {reason}" and "Could not save draft. {reason}" under their controls; a 403 shows "You do not have permission to do this.". `apiPut` beside `apiGet` and `apiPost`. | AR-W-02, DC-U-09, DC-U-05, DC-S06-01 |
| **Content and changes** (spec 6.3, `content.ts`, `commands.ts`, `session.ts`): the stored form of P-35 (parameters by catalogue name, Durations without `_s`, a `null` parameter left out, whole positions); every change a command with a forward and a backward patch (one splice of `steps` and one of `connections`), of the kinds add step, delete selection, move, connect, replace a connection, label, parameter, auto layout; a stack of the latest 100 changes; Undo and Redo by the controls and by Ctrl+Z / Cmd+Z and Ctrl+Shift+Z / Cmd+Shift+Z (not while a text input has focus); a new change drops what could be redone; saving keeps the stack; "Unsaved changes" while the content differs as values from the last saved or opened revision's. | DM-V-05, SL-WE-05, AR-W-05, DC-S06-09 |
| **Modes, top bar, banner** (spec 6.4, `TopBar.tsx`, `EditorView.tsx`): Viewing mode (the active version, read-only; selecting one step opens the panel read-only) and Editing mode (an open draft and `edit_workflow`); the screen opens in Editing mode when a draft is open; "Edit draft" calls AR-I-43. Top bar in DC-S06-03's order without P-45's items: "Workflow: {name}"; "Active: version {n}"; "Draft revision {r}" and "Unsaved changes"; "Edit draft"; "Save draft", "Undo", "Redo", "Auto layout"; "+", "−" ("Zoom in", "Zoom out"), "Fit"; "Undo"/"Redo" disabled when there is nothing to undo or redo, "Save draft" while a save runs. Banner "Draft based on version {base}. Version {active} stays active until you publish.". | DC-S06-02, DC-S06-03, DC-U-05, VD-C-30, VD-C-34 |
| **Palette** (spec 6.5 item 1): the eleven display names of AR-I-41 in DM Section 9's order, each draggable (HTML drag and drop) onto the canvas; a drop adds a step at the drop point (top left corner, rounded), appended to `steps`, with the defaults of DC-TX-05 and a new id `s-` and 8 lowercase hexadecimal characters from `crypto.getRandomValues`, drawn again while it is a step id of the draft, of the active version or of a change list line of AR-I-42. | SL-WE-01, DC-S06-04, DC-TX-05, VD-C-31 |
| **Cards and canvas** (spec 6.5 items 2 to 5, `EditorCanvas.tsx`, P-29's `StepCard`, `nodes.tsx`, `graph.ts`): the run canvas's step card with an editing mode (`contentCardData`: state `none`, no state row; handles connectable in Editing mode); connecting by dragging from an output handle to an input handle, replacing an output's connection as one change; a click selects a step or a connection, Shift+click adds, a click on the empty canvas clears; dragging a selected step moves every selected step (one move change at the end of the drag, rounded); Delete or Backspace, or the panel's "Delete", deletes the selection and the connections of its steps; zoom by the wheel (around the pointer) and the controls in steps of 10 % between 25 % and 200 %; dragging the empty canvas pans; "Fit" is `fitView`; nothing moves, connects or deletes in Viewing mode. The run band is unchanged. | SL-WE-02, SL-WE-03, SL-WE-06, DC-S06-05, DC-S06-06, DC-S06-07, DC-S06-10, AR-W-03, VD-C-32 |
| **Auto layout** (spec 6.5 item 5, `layout.ts`): `elkjs` 0.12.2 `elk.bundled.js` in the main thread with exactly the options of AR-W-04 (`layered`, `RIGHT`, `NODES_AND_EDGES`, 80, 40, `NETWORK_SIMPLEX`, `FIXED_ORDER` with the target port `WEST` and the source ports `EAST` in handle order), the measured card sizes, positions rounded, one change. | AR-W-04, SL-WE-06, DC-S06-10 |
| **Parameter panel** (spec 6.6, `Panel.tsx`, `Branches.tsx`, `inputs.tsx`, `checks.ts`, `fields.ts`): opens when exactly one step is selected; "Label" and the parameters with their AR-I-41 display names and the inputs of DC-TX-05 (fixed texts, selects, seconds with "s", team checkboxes, the three Recipients checkboxes with "Named teams" only when checked, the chosen diagnostics with "Move up", "Move down", "Remove" and the "Add" select, Timer / Duration / Event and Timeout only for their mode, a hidden value kept); the branches editor (per branch "Branch name", "Conditions" with field, operator and value inputs of DC-TX-06 and "Remove", "Add condition", "Move up", "Move down", "Remove"; "Add branch" with the smallest free `branch-{n}`; the note); the read-only notes, the Escalation note "Escalation levels (routing configuration): level 1: NOC Shift Lead; level 2: NOC Management"; "Delete" at the end in Editing mode; every input disabled in Viewing mode. Entry checks when a value leaves its input, with the messages of DC-TX-07 and BP-A-37; a refused value is not applied and stays shown with its message. | SL-WE-04, DC-S06-08, DC-TX-05, DC-TX-07, VD-C-33 |
| **Save and leaving** (spec 6.7): "Save draft" sends `{revision, content}` (AR-I-44); success: the new revision, "Unsaved changes" gone, "Draft saved (revision {r})." for 5 s; 409: "This draft was saved in another window. Reload to continue." until the screen is re-read; other failures "Could not save draft. {reason}". With unsaved changes a navigation item or link asks "You have unsaved changes. Leave without saving?" (React Router's blocker; VD-C-27 with "Stay" and "Leave", destructive); closing or reloading the tab triggers the browser's warning (`beforeunload`) only then. `ConfirmDialog` gained `cancelLabel` (default "Cancel"). | SL-WE-07, DC-S06-09, DC-S06-11, SL-A2-06, PM-M24-04, VD-C-34 |
| **Look** (`45-visual-design` v1.5): VD-L-07 (the editor row 168 px / `minmax(0, 1fr)` / 320 px, `calc(100vh - 230px)`, min 480 px), VD-C-30 to VD-C-34, VD-S-10; the run canvas's additions of VD-C-32 in `canvas.module.css` (`.editing`); `@xyflow/react/dist/base.css` stays imported only by `RunCanvas.tsx` (VD-R-14), which the editor's canvas imports. No new token or component. | VD-L-07, VD-C-30, VD-C-31, VD-C-32, VD-C-33, VD-C-34, VD-S-10, VD-R-01, VD-R-05, VD-R-10, VD-R-13 |
| **Card summaries** (spec 6.6 item 3, `summaries.ts`): durations "{n} s" grouped with commas (DC-U-07 (3)); every step type. | DC-TX-05 |
| **`deploy/local.sh`**: `e2e` without a suite also leaves out `@editor`; `e2e editor` runs it. `README.md` (Commands text of `e2e`; "Folders of `vigil-web`": `web/src/editor/` with "P-37 (built)") and `CLAUDE.md` (the row of `deploy/local.sh e2e [suite]`). | BP-DC-06 |

## 2. Tests added

| Test | IDs |
| --- | --- |
| `web/src/editor/content.test.ts` (new, 3): "DC-TX-05 the defaults and default label of each step type"; "DC-S06-04 a new step id is s- and 8 hex characters and never one of the draft, the active version or a change list"; "DM-V-05 the content is kept in the stored form". | DC-TX-05, DC-S06-04, DM-V-05 |
| `web/src/editor/commands.test.ts` (new, 4): "SL-WE-05 each kind of change is one undo step and redo restores it" (the eight kinds, the dropped redo, branch renames and removals); "AR-W-05 the stack keeps the latest 100 changes and 50 can be undone"; "DC-S06-09 saving keeps the undo history"; "DC-S06-06 connecting from an output with a connection replaces it as one change". | SL-WE-05, AR-W-05, DC-S06-09, DC-S06-06 |
| `web/src/editor/checks.test.ts` (new, 2): "DC-TX-07 every message of a value refused on entry"; "DC-S06-08 a refused value is not applied and the step keeps its value". | DC-TX-07, DC-S06-08 |
| `web/src/editor/layout.test.ts` (new, 1): "AR-W-04 auto layout uses the options of AR-W-04, rounds positions and is one change" (the graph and its options, the rounding, version 1 laid out by `elkjs` in Node with every connection left to right, one undo step). | AR-W-04 |
| `web/src/editor/panel.test.tsx` (new, 3): "SL-WE-04 the panel shows the step type's parameters with their inputs and notes"; "DC-S06-08 every input is read-only in Viewing mode"; "DC-S06-07 the panel's Delete deletes the step and its connections". | SL-WE-04, DC-S06-08, DC-S06-07 |
| `web/src/editor/page.test.tsx` (new, 7): "DC-S06-01 the page heading Workflow"; "DC-S06-02 Viewing and Editing modes and the banner"; "DC-S06-03 the top bar of each mode"; "DC-U-05 a viewer without edit_workflow has no Edit draft, palette or editable panel"; "DC-U-09 loading, error and Could not save draft"; "DC-S06-11 Draft saved and the refusal of an old revision"; "AR-W-02 a workflow notice re-reads the workflow and keeps the canvas in Editing mode". | DC-S06-01, DC-S06-02, DC-S06-03, DC-U-05, DC-U-09, DC-S06-11, AR-W-02 |
| `web/src/canvas/summaries.test.ts` (adds 1): "DC-TX-05 the card summary of every step type". | DC-TX-05 |
| `web/src/app/routes.test.ts` (adds 2): "AR-W-01 /workflow is the workflow editor"; "DC-U-15 the tab title Workflow — {product}". `web/src/layout/header.test.tsx` (adds 2): "DC-U-04 the navigation lists Incidents, Dashboard and Workflow"; "BP-R-22 the navigation lists only the built screens". | AR-W-01, DC-U-15, DC-U-04, BP-R-22 |
| `tests/e2e/editor.spec.ts` (new, `@editor`, serial, 21, after a reset through the control panel): "SL-A2-06 SB-D02 step 1 in the editor and the saved draft"; "SL-WE-07 …"; "PM-M24-04 …"; "SL-WE-01 …" to "SL-WE-06 …"; "DC-S06-10 …"; "DC-S06-05 …"; "AR-W-03 …"; "DC-S06-09 …"; "DC-S06-02 presenter sees Viewing mode only"; "SL-A4-06 the editor screen"; "VD-S-10 …"; "VD-L-07 …"; "VD-C-32 …"; "VD-R-01 …"; "VD-R-05 …"; "VD-R-10 …" (the titles of spec Section 7). | SL-A2-06, SL-WE-01 to SL-WE-07, PM-M24-04, SL-A4-06, DC-S06-02, DC-S06-05, DC-S06-09, DC-S06-10, AR-W-03, VD-S-10, VD-L-07, VD-C-32, VD-R-01, VD-R-05, VD-R-10 |

Test support: `web/src/test/editor.ts` (the step type catalogue of AR-I-41 as P-35 serves it, the reference lists of AR-I-50 with demo values, the workflow of AR-I-40).

## 3. Deviations from the spec

1. **Earlier tests changed beyond additions** (spec Section 7 and 8 item 4 say "unchanged except the additions"): they asserted that `/workflow` is not built. `web/src/app/routes.test.ts` (the route table lists `/workflow`; `/workflow` left the not-found list; `/dashboard` is now followed by `/workflow`; the lazy screens include `workflow`), `web/src/layout/header.test.tsx` and `web/src/app/content.test.tsx` (the header texts and the navigation links with "Workflow"), `tests/e2e/login.spec.ts` (the not-found path is `/setup` instead of `/workflow`), `tests/e2e/dashboard.spec.ts` and `tests/e2e/incidents.spec.ts` (the header text with "Workflow"), and `deploy/test_local_script.py` (three tests name the exclusion list of `deploy/local.sh e2e`, now with `@editor`, spec 6.9). Nothing else in them changed.
2. **`web/src/main.tsx`** uses a data router (`createBrowserRouter` with one splat route rendering `App`, `RouterProvider`): React Router's blocker (`useBlocker`, spec 6.7 item 2) works only inside a data router. `App` still matches the routes with `useRoutes`. The file is not in spec 6.1's list.
3. **`web/src/live/useLiveTopics.ts`**: the topic `workflow` re-reads the queries `["workflow"]` (AR-I-40) and `["workflow-versions"]` (AR-I-42) (AR-W-02, spec 6.2 item 2); not in spec 6.1's list.
4. **`elkjs` is loaded on the first "Auto layout"** (a dynamic import of `elkjs/lib/elk.bundled.js`, still in the main thread): its 1,466 kB bundle would otherwise make the editor's chunk 1.5 MB; the editor's chunk is 34 kB. `web/vite.config.ts` raises `build.chunkSizeWarningLimit` to 1,500 kB so the build prints no warning for that chunk (Maven logged the warning as `[ERROR]` lines).
5. **Set fields with `includes` / `does not include`** (`informed_teams`, `affected_services`, `alert_types`, `alert_sources`) offer a select of one value, not checkboxes: DM-V-03 and P-35's save check give `contains` and `not_contains` one value (a list is refused with 400 "…value: one value"), and routing's matcher compares one value. `in` and `not_in` offer checkboxes. See document feedback 1.
6. **The integer comparison message** is "Branches: '{value}' is not a valid value for {field display name}", in DC-TX-07's form "{parameter display name}: {problem}" (the comparison belongs to the parameter Branches, as the duplicate-name message "Branches: …"); the spec's list writes it without "Branches: ". See document feedback 2.
7. **Renaming or removing a branch keeps the connections valid**, in the same parameter change: the connection from a renamed branch follows the new name; the connection from a removed branch is removed. Otherwise a save is refused (400: a connection from an output the step does not have). The spec does not say.
8. **Viewing mode**: the panel's controls that change something ("Add branch", "Add condition", "Move up", "Move down", "Remove", the "Add" select of the diagnostics) are not shown, as "Delete" (DC-U-05); every input and select is shown disabled.
9. **Empty choices**: a comparison value select (one value, and "Yes" / "No") starts with an option without text for "no value" (a new comparison has none, spec 6.6 item 5).
10. **"Focus on the canvas" for Delete and Backspace** is the time from a pointer press inside the canvas until a press outside it; the canvas is not a tab stop. A focusable canvas container shows the browser's focus outline after a click, and VD-R-12 does not allow removing it.
11. **Zoom controls pressed during the 200 ms zoom animation** step from the zoom the animation heads for (otherwise quick presses barely move). The wheel steps 10 % per wheel event around the pointer (`zoomOnScroll` off, a non-passive listener).
12. Signing out (and the session-end redirect) goes to `/login` without the leave dialog; the dialog asks for navigation items and links (spec 6.7 item 2).
13. Not specified, chosen: a dropped step is not selected; the canvas opens with `fitView`; Ctrl+Z is ignored only while a text or number input or a text area has focus (checkboxes and selects do not block it); "Edit draft" puts the answered draft into the cached AR-I-40 answer and re-reads it.
14. **AR-W-03 in Playwright**: after the reset no incident exists, so the run band cannot be opened next to the editor; the test checks that the editor's card is the run canvas's card (`react-flow__node-{type}`, `data-state="none"`, VD-C-19's width, border and radius, connectable handles). P-29's `card.test.tsx` and `band.test.tsx` cover the same `StepCard` unchanged.
15. **Card summaries group durations with commas** for every canvas (spec 6.6 item 3): the run band's not-P1 "Verify recovery" now reads "Gives up after 14,400 s" (was "14400 s"); no P-29 test checks that value.
16. **VD-R-05 in Playwright** computes the contrast of every text of the top bar, the palette, the panel, the banner and the heading against its background in the browser, with "Unsaved changes" and "Draft saved (revision {r})." shown.

## 4. Document feedback

1. **DC-TX-06 "`in`, `not_in` and set fields offer a choice of several"** contradicts DM-V-03 ("one value, or a list for `in` / `not_in`") and P-35's save check for set fields, whose operators are `contains` and `not_contains` (DM-R-26). Built as DM-V-03 and the server (deviation 5). The owner decides whether DC-TX-06 should read "`in` and `not_in` offer a choice of several" or whether `contains` should take a list (a server change).
2. **The spec's integer comparison message** (Section 6.6 item 7) lacks DC-TX-07's "{parameter display name}: " prefix; built with "Branches: " (deviation 6).
3. **"Fit" and the zoom limit**: after "Auto layout" version 1 is about 3,700 px wide (AR-W-04's spacing); with the panel open the canvas is 712 px, so `fitView` at the 25 % minimum (DC-S06-10) cannot show the whole draft; without the panel (1,048 px) it can. DC-S06-10's "Fit shows the whole workflow" holds within the zoom limit only.
4. **Branch renames and connections** (deviation 7) are not described in DC-S06 or DC-TX-05.
5. **The spec's header** says the package changes no lab path of CTX-D-067 (3), so the gate does not run the lab tests; Section 6.9 changes `deploy/local.sh`, which is on that list, so the gate runs the tests marked `lab` (they passed, Section 10).

## 5. Blocking questions

None. Document feedback 1 is a decision for the owner; the editor follows DM-V-03 meanwhile.

## 6. Versions introduced (BP-R-08)

| Package | Version | Reason |
| --- | --- | --- |
| `elkjs` (npm, EPL-2.0) | 0.12.2 | AR-W-04. npm's `latest` on the pin date (published 25 Nov 2026); 0.13.0 (28 Oct 2026) is deprecated by its authors. |

## 7. Values recorded under `docs/`

None (spec Section 9). The screenshots of the `editor` suite are in `docs/packages/P-37-screens/` (review material, done-check item 3).

## 8. Owner-run results

None (no owner-run step). Done-check item 3 ran in this session (lab profile `test`):

| Step | Result |
| --- | --- |
| `deploy/local.sh up` (profile `test`) | Tenant ready at `demo.vigil.test` (the last `up` of the session built the final code). |
| `deploy/local.sh reset`, then `deploy/local.sh e2e` | "Reset completed in 20 s"; every suite but `@storm`, `@control`, `@live`, `@editor`, then `@ai-down`: **54 passed**, exit 0. (The first run of this order found the two header texts of deviation 1 in `dashboard.spec.ts` and `incidents.spec.ts`, 52 passed, 2 failed; fixed, then the reset and this run.) |
| `deploy/local.sh e2e editor` | **21 passed** (1.2 min), exit 0: every test of Section 2's `editor.spec.ts`, after its own reset through the control panel. |
| `VIGIL_STORM_RESULTS=$HOME/storm-results tests/acceptance/storm/with-playwright.sh` | Exit 0: the driver in mode `immediate` with 33 `PASS` lines and no `FAIL` (SB-S01 to SB-S09, SB-TL-05, SB-R-06; AR-Q-07 "no secret of the installation in the log of this run"), result file `storm-immediate-20261130T071626Z.json`; the suite `storm` **33 passed** (3.3 min), so the run band is unchanged. |
| `deploy/local.sh down --volumes` | Exit 0. |

Screenshots of the `editor` suite (1280 × 720, in `docs/packages/P-37-screens/`, 5 files, 74 to 137 kB each): `editor-viewing.png` (Viewing mode on version 1, admin), `editor-editing-panel.png` (Editing mode after the drop and the connections of SB-D02 step 1, the panel of "DB Ops second approval"), `editor-condition-panel.png` (the branches editor of "Severity"), `editor-branches.png` (a new Condition with two branches and its panel), `editor-leave-dialog.png` (the leave dialog).

## 9. Lines of production code

`tools/loc.sh origin/main HEAD`: 2,999 (size L, at most 3,500; estimate about 2,400). The parameter panel, its branches editor and the page are larger than estimated.

## 10. Gate command result

`tools/check-all.sh` in this session, at the branch's last code commit: **all checks passed** (exit 0). Step (2) `./mvnw -B verify`: BUILD SUCCESS (Java unit tests 218, integration tests 839 + 13 + 37, no failure; web: lint, Prettier, `tsc --noEmit`, Vitest 64 files with 251 tests, build). Step (3): `ruff` clean; pytest 620 passed, 1 skipped, 6 deselected, with the tests marked `lab` (the branch changes `deploy/local.sh`, document feedback 5). Steps (4) to (7): shellcheck clean, the data checks 49 of 49, compose validation, traceability.

The first gate run failed in step (3): three tests of `deploy/test_local_script.py` named the old exclusion list of `deploy/local.sh e2e`; they now include `@editor` (deviation 1), and the second run passed.

## 11. Follow-up items for later packages

- P-45: "Test replay", "Publish" and "Versions" in the top bar (DC-S06-03), the red outline and the Problems list (DC-S06-05, DC-S06-12), the test replay dialog and panel (DC-S06-13) with the topic `test-replay:{id}` (add it to `topicQueries`), Publish and the Versions panel with rollback (DC-S06-14, DC-S06-15). `EditorView` takes the new top bar items and panels; the editing session (`session.ts`) tells whether there are unsaved changes ("Publish" and the draft replay are disabled with "Save the draft first.").
- Document feedback 1 (set fields) and 3 (Fit at the zoom limit) for the owner.
- P-38 (routing rules screen) can reuse `editor/fields.ts` (DC-TX-06 fields, operators and value lists) and the comparison row of `Branches.tsx`.

## 12. Pull request text

Title: `P-37: Workflow editor screen`

Builds DC-S06 for viewing and editing: the route `/workflow` and the navigation item "Workflow"; Viewing and Editing modes; the top bar (without P-45's "Test replay", "Publish" and "Versions"); the palette of the eleven step types; the editing canvas on the run canvas's step cards (connect, select, move, delete, wheel and button zoom, pan, Fit); Auto layout with `elkjs` 0.12.2 (AR-W-04); the parameter panel with the inputs, defaults and notes of DC-TX-05 and the entry checks of DC-TX-07 (BP-A-37); undo and redo of the latest 100 changes; "Save draft"; the leave warning. The Playwright suite `editor` (`deploy/local.sh e2e editor`) runs SB-D02 step 1 in a browser and checks that the saved draft is version 1 with `draft_changes_for_version_2`.

Requirement IDs built: SL-A4-06, SL-WE-01 to SL-WE-07, PM-M24-04, SL-A2-06, DC-S06-01 to DC-S06-11 (without P-45's parts), DC-TX-05, DC-TX-07, DC-U-04, DC-U-05, DC-U-09, DC-U-15, AR-W-01 to AR-W-05, BP-R-22, VD-R-01, VD-R-05, VD-R-10, VD-R-13, VD-L-07, VD-C-30 to VD-C-34, VD-S-10.

Report: `docs/packages/P-37-report.md` (deviations in Section 3; document feedback 1, set fields with `includes`, needs the owner's decision). Screenshots: `docs/packages/P-37-screens/`.
