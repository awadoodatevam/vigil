# P-40 — Report: Full demo hardening

| Field | Value |
| --- | --- |
| Package | P-40 Full demo hardening (spec `docs/packages/P-40.md`) |
| Branch | `p-40-full-demo-hardening` |
| Pin date (BP-R-08) | 1 December 2026 |
| Built by | Claude Code, cloud session in the environment `vigil` (Temurin 25.0.4.1); the environment's setup script failed at container start (Section 10) and its steps were run by hand |
| State | Built; the gate command passes (Section 10). Done-check item 3 in this session (lab profile `test`): Section 8. Owner-run day 1 on `p40-1` (14 and 15 Dec 2026) failed its series; the fix round of spec Section 6.8 as scoped by CTX-D-114 (15 Dec 2026) is done (Section 1a; deviations 7 to 9) and the gate passes on it. The owner's `p40-2` passed `check.sh` and the four suites (15 Dec 2026). Section 6.9 (CTX-D-115, 16 Dec 2026: client names on the control panel, the Techfinity product mark) is built (Section 1b; deviations 10 to 16) and the gate passes on it. On `p40-3` (16 and 19 Dec 2026) spec 6.7 steps 2 to 7 passed: `check.sh` 16 of 16, the four suites, SB-T-02 (`P-40-SB-T-02.json` `passed`, the suite `storm` in 5 of 5 runs), SB-T-09 on its second and third days and the `--ai-cut` storm (Section 8). The recorded rehearsals of SB-T-08 and SB-T-10 are not held (CTX-D-117, 19 Dec 2026, spec Section 6.10): the owner's report stands in their place (Section 8). SL-CP-3 is reached (19 Dec 2026, Section 12, CTX-D-116); next the owner merges. `tools/loc.sh` 305. The SL-CP-3 review (Section 12) is written by the build session for BP-CR-02 and BP-CR-05 and by the Claude project for the rest. |

## 1. What was built

The demo-host and driver tooling of spec Section 6 (CTX-D-113 (2) to (7)); nothing under `app/`, `web/`, `demo/` or `deploy/` changed in the build (the fix round changed `demo/faults/faults.py` and added a `demo-control` test: Section 1a).

| Requirement | Built |
| --- | --- |
| SL-A2-05, SB-T-09 (tooling) | `tests/acceptance/demo-host/e2e.sh {installation} deep-dives` (spec 6.2 item 3): reads the control panel's active faults as `ai-cut.sh` does, refuses unless SL-F-4 is active (`SL-F-4 is not active: press "Cut cloud AI: SL-F-4" first.`) and unless `storm-driver-done` is in `~/.vigil-demo/{installation}/e2e` (`Run storm.sh first.`), exit 1 in both cases; then runs `--grep "(?=.*@storm)(?=.*@ai-down)"` in that run folder (container `vigil-demo-e2e-deep-dives`). |
| SB-T-02 (tooling) | `e2e.sh`: the suite `storm` runs `--grep @storm --grep-invert @ai-down`; the run without a suite runs `--grep-invert "@local|@ai-down|@storm|@control|@live|@editor|@setup"`; any other suite keeps `--grep "@{suite}"` (spec 6.2 items 1, 2). `storm.sh` removes `storm-driver-done` and `storm-driver-failed` from the run folder before the driver and writes one of them after it (spec 6.3 item 1). `series.sh` and `series.py` take `--package P-34|P-40` (default `P-34`): the manifest `{package}-series-{UTC start}.txt` (its first comment line also names the package) and the verdict `{package}-SB-T-02.json`; usage lines gain `[--package P-34|P-40]` (spec 6.3 item 3). |
| SB-T-09, SL-A2-05 (storm part) | `storm.sh --ai-cut` passes `--ai-cut` to the driver and refuses it (usage, exit 2) with `--with-playwright`, `--live` and `--mode script`; usage gains `[--ai-cut]` (spec 6.3 item 2). The storm driver's `--ai-cut` (spec 6.4): `parse_arguments` accepts it only with `--via control` (otherwise `--ai-cut needs --via control.`, exit 2); the run is step 1 Reset, the button `cut-cloud-ai` and `/api/state` every 1 s until SL-F-4 is active (60 s), AR-I-61 `PUT /api/v1/ai/task-assignments/SL-T-1` `{"provider_keys": ["claude", "openai"]}` as `admin` (200 expected), step 2, step 4 (AR-I-63 read first, then the storm button), step 5, a wait of at most 120 s for AR-I-25 `unavailable`/`no_provider_reachable` and AR-I-63's increased `unreachable` counts, the checks `SB-S01 storm alerts`, `SB-S01 storm alert types`, `SB-S02 storm header`, `SB-S04 routing`, `SB-T-09 AI unavailable`, `SB-S05 ticket`, `SB-S05 incident messages` in that order, then in every case the button `clear` and `/api/state` every 1 s until no fault is active (300 s). The result file `storm-ai-cut-{UTC start}.json` (`ai_cut: true`) and the checklist `storm-ai-cut-checklist-{UTC start}.md`. `tests/acceptance/storm/README.md` describes it. |
| SL-A2-01 to SL-A2-08 on the demo host (tooling) | `tests/e2e/deep-dives.spec.ts`: every wait for a re-run's result or warning allows 180 s when `VIGIL_BASE_URL` is not the local installation's `http://demo.vigil.test:8080`, as before otherwise (spec 6.5 item 1; deviation 2). The SB-D05 test already accepted the demo host's values (spec 6.5 item 2), so it is unchanged. |
| SB-T-10, DM-R-24 (a) to (c) (tooling) | `rehearsal.py --deep-dives {file}` (spec 6.6 item 2): the items `date`, `SB-D01` to `SB-D07`, `end`, `escalation-1`, `escalation-2` (`HH:MM:SS`), `approval-2-only-dbops-lead`, `SB-D01-values` to `SB-D07-values` in this order; writes `{file}.json` with `date`, `scenes` (`id`, `start_s`, `duration_s`, `budget_s` 180, 1080, 240, 120, 120, 120, 720), `escalation_gap_s`, `criteria` (`d02_within_budget`, `escalations_120`, `approval_2_lead_only`, `values_yes`) and `passed`; errors `Line {n}: {reason}`, exit 2. Without the option it is P-34's (spec 6.6 item 1). |
| SB-T-08, DC-ASM-01, DC-ASM-03, DC-ASM-04, SB-ASM-01, SB-ASM-03, SL-A3-04, SL-CP-3 | Owner-run (Section 8); P-34's `rehearsal.py`, `ai-cut.sh` and the series scripts are used as they are. |
| Done-check 1 | `CLAUDE.md`'s Commands row "Runs against the demo installation" names `e2e.sh … deep-dives`, `storm.sh … --ai-cut`, `series.sh --package`, `series.py --package`, `rehearsal.py --deep-dives` (`docs/packages/P-40.md` Section 6.7); `README.md`'s demo-host line; `tests/acceptance/storm/README.md`. |

## 1a. Fix round (spec Section 6.8, CTX-D-114), 15 Dec 2026

The session "Fix the failed owner-run results of P-40" changed only what CTX-D-114 (2) and (3) allow (complete list):

| Fix | Cause (CTX-D-114) | Change | Test |
| --- | --- | --- | --- |
| `demo-faults` announces its closes | Series `P-40-series-20261215T081510Z.txt` run 2: `demo-control`'s storm operation injected SL-F-1, then failed 7 ms after SL-F-1's answer with "demo-faults: HTTP/1.1 header parser received no bytes" (`P-40-run2-host-logs.txt`), so SL-F-3 was never injected and the storm stopped at two alerts. `demo-faults` (HTTP/1.0) closed every connection after its answer without `Connection: close`; `demo-control`'s `HttpClient` kept the connection and sent SL-F-3's request on it before it saw the close. | `demo/faults/faults.py`: every answer (200, 401, 404, 500, …; all go through `_send`) carries `Connection: close`, and the handler closes the connection (`close_connection`). | `demo/faults/test_faults.py::test_connection_close` "AR-X-03 every answer of demo-faults carries Connection: close": an inject, a clear, a failing inject (500), a wrong token (401) and an unknown path (404), each on its own connection; each answer's `Connection` header is `close` and `http.client` sees the connection as closing. Fails on `p40-1`'s `faults.py`, passes now. |
| `demo-control`: the storm against a closing fault agent | As above. No change to `demo-control`'s code (CTX-D-114 (2)). | Test only. | `demo/control/src/test/java/democontrol/ClosingFaultAgentIT.java` "AR-X-03 the storm injects SL-F-3 after SL-F-1 on a fault agent that closes its connections": a fault agent on a plain `ServerSocket` (HTTP/1.0, `Connection: close`, closes 100 ms after each answer, so a request sent on a kept connection gets no answer, as on the demo host); the button `storm` sends `POST /faults/SL-F-1/inject` and `POST /faults/SL-F-3/inject` back to back, each with the bearer faults token and on its own connection; no failed last result; status `Idle`. Without the `Connection: close` line the same test fails with the demo host's error "Storm: SL-F-1 + SL-F-3 failed after 0 s: demo-faults: HTTP/1.1 header parser received no bytes" (checked in this session, twice); with it, it passes (five runs). |
| The storm suite's "DC-S04-05 the refusals of the Acknowledge page" | Run 4: the viewer's Acknowledge page was still "Loading…" when the default 5 s `expect` ended (a font and `/api/v1/public/branding` took 3.5 s across the Mac's link; the page's data arrived at 08:56:49.8). A wait too short for the link, not a product fault (CTX-D-114 (3)). | `tests/e2e/storm.spec.ts`: the first "View only." check on the viewer's page waits `MINUTE`, as the test's noc-l1 page check already does. Its other checks are unchanged. | The test itself (its name starts with DC-S04-05). |

Not fixed, recorded with their evidence (CTX-D-114 (3), spec 6.8 item 1, the Mac's link, CTX-D-096 (3) item 6): run 3's "SL-A1-08 …" (s-resolve 8,095 ms: the workspace's connection stalled from 08:43:53.6 to 08:44:03.2 UTC, one recovery request 9.6 s, then every request and the live update released together; the other steps 363 to 896 ms) and run 5's "SL-A1-05 …" (2,157 ms against 2,000 ms measured from the Mac's browser; requests 350 to 800 ms against about 250 ms on a good link). SL-A1-05's and SL-A1-08's 2 s limits are unchanged. The storm driver's step 4 (`--via control`) is unchanged (CTX-D-114 (2)).

## 1b. Client names and the product mark (spec Section 6.9, CTX-D-115), 16 Dec 2026

The cloud session "Build the client names and the product mark of P-40" built Section 6.9 on this branch after the fix round:

| Requirement | Built |
| --- | --- |
| DC-S12-08 (`demo-control`) | `ClientNames.java`: the defaults read once at start from the JAR's `demo-data/01-tenant-identity.yaml` with SnakeYAML (`tenant_settings.customer_name`; the `display_name` of `noc-l1`, `dbops-engineer`, `dbops-lead` without its last ` ({role})`); the panel bean reads them, so a start that cannot read them fails. The check of a value (trimmed; 1 to 40 characters; no control character and none of `"` `\` `$` `{` `}`) with the problem text `{field}: 1 to 40 characters, without " \ $ { }`; DC-S12-08's table with its counts. `Panel`: the saved names (`client`) and those of the last completed Reset (`client_applied`) in the state file beside the record; a state file without them gives the defaults for both; `GET /api/state` adds `client` `{"defaults", "saved", "applied"}`, each with `client`, `noc-l1`, `dbops-engineer`, `dbops-lead`. `ControlController`: `PUT /api/client` (signed in only, 401 `{}` otherwise; `Content-Type: application/json`, else 415; 204, or 400 `{"problems": {...}}` and nothing saved); no guard. `Operations`: the Reset takes the names saved when it is pressed and passes them to branch B, where `Bundle.build(values, names)` applies the table after the placeholders; a count that differs fails the Reset with "The seed no longer holds '{from}'." (DC-S12-05's "Reset failed after {s} s: …"); `client_applied` changes only when the Reset completes. The page (`index.html`): the third card "Client names" (VD-C-29, VD-S-09) with the four fields, each refusal under its field, "Save" and "Use default names", the lines "Next Reset uses: …", "This run uses: …" (while the applied names differ from the saved ones) and "Saved. Press Reset to use these names."; the fields hold the saved names when the page opens. No new token (VD-R-15: every token the card uses was declared already). `deploy/local/bundle.py`, the seed files and `app/` are unchanged. |
| DC-S12-08 (tooling) | `tests/acceptance/demo-host/panel_state.py` (new): signs in as the operator, reads `/api/state`, prints the active fault IDs; exit 2 with `The control panel's client names differ from the defaults: press "Use default names", "Save" and "Reset" first.` while `saved` or `applied` differs from `defaults`; exit 1 when the panel cannot be read. `e2e.sh` calls it before every suite (the deep dives' SL-F-4 check now uses its answer); `storm.sh` before the suites and the driver. `ai-cut.sh`, `series.sh` and the storm driver are unchanged. |
| VD-C-02 (`web/`) | `layout/layout.module.css` (the header, the no-access header and the mobile bar, which all use its `.product`) and `login/login.module.css` (the login card): `.product::after` draws `url("../app/product-mark.png")` 18px × 9px, centred in the 26px square (`left: 4px`, `top: 50%`, `margin-top: -4.5px`, `background-size: 18px 9px`, no repeat) in place of the ring; `::before` unchanged. Vite inlines the 1,499-byte PNG into the CSS as a `data:` URI (under its 4 kB inline limit), so the mark loads with the styles. `product-mark.png` unchanged. |

Tests (spec Section 7, all pass): `ClientNamesTest` "DC-S12-08 the defaults are read from DD-F-01", "DC-S12-08 other names replace exactly the texts of the table, and the defaults give the unchanged bundle byte for byte", "DC-S12-08 a seed without one of the texts fails the Reset with its text"; `ClientNamesIT` "DC-S12-08 each refused value gives its problem text and nothing is saved", "DC-S12-08 the saved and applied names survive a restart, and applied changes only when a Reset completes", "DC-S12-08 PUT /api/client needs a session"; `test_demo_host.py::test_client_names_refusal` "DC-S12-08 e2e.sh and storm.sh refuse while the saved or the applied names differ from the defaults"; `tests/e2e/control.spec.ts` "DC-S12-08 client names: other names saved, Reset, the header's customer chip and Hira's display name show them; then the defaults again"; Vitest `web/src/app/tokens.test.ts` "VD-C-02 the product mark draws product-mark.png 18px by 9px in the 26px square" (the header's and the login card's CSS Modules). Deviations 10 to 16.

## 2. Tests added

pytest, fakes only (docstrings start with the ID):

| Test | Proves |
| --- | --- |
| `tests/acceptance/demo-host/test_demo_host.py::test_e2e_deep_dives` "SL-A2-05 e2e.sh's suite deep-dives refuses without SL-F-4 and without storm-driver-done, and greps the @storm @ai-down tests" | SL-A2-05 |
| `test_e2e_storm_and_default_greps` "SB-T-02 e2e.sh's suite storm leaves out the deep dives and the run without a suite leaves out editor and setup" | SB-T-02 |
| `test_storm_ai_cut` "SB-T-09 storm.sh passes --ai-cut and refuses it with --with-playwright, --live or --mode script" | SB-T-09 |
| `test_storm_driver_markers` "SB-T-02 storm.sh writes storm-driver-done or storm-driver-failed after the driver" | SB-T-02 |
| `test_series_package` "SB-T-02 series.sh and series.py with --package P-40 write P-40 files, and P-34 stays the default" | SB-T-02 |
| `test_deep_dives_criteria` "SB-T-10 rehearsal.py --deep-dives: the SB-D02 budget, the escalation gap 120 ± 5 s, the second approval and the values" | SB-T-10 |
| `test_deep_dives_order` "SB-T-10 rehearsal.py --deep-dives refuses an item out of order" | SB-T-10 |
| `tests/acceptance/storm/test_storm.py::test_ai_cut_needs_via_control` "SB-T-09 --ai-cut needs --via control" | SB-T-09 |
| `test_ai_cut_run` "SB-T-09 --ai-cut cuts, sets the SL-T-1 order, runs the storm, checks the AI unavailable and routing values, and clears also after a failed step" (a passing run; failing routing and AI values; a refused SL-T-1 order; a failed reset with the clear refused as "No active faults.") | SB-T-09 |
| `test_ai_cut_files` "SB-T-09 --ai-cut writes storm-ai-cut files" | SB-T-09 |

Fix round (Section 1a): `demo/faults/test_faults.py::test_connection_close` "AR-X-03 every answer of demo-faults carries Connection: close"; `demo/control/.../ClosingFaultAgentIT` "AR-X-03 the storm injects SL-F-3 after SL-F-1 on a fault agent that closes its connections"; the storm suite's "DC-S04-05 the refusals of the Acknowledge page" with its longer first wait.

`test_storm.py` gains the fake `AiCutWorld` (a subclass of the existing `World`: the cut and clear buttons, AR-I-61, AR-I-25 unavailable, AR-I-63 counts, the `created` timeline entry). Playwright: `deep-dives.spec.ts`'s waits (Section 1); its tests keep their names and their local results (Section 8).

## 3. Deviations from the spec

1. **An earlier test's expected value changed.** `test_demo_host.py::test_e2e_urls` (P-32) asserted the old `--grep-invert "@local|@ai-down|@storm|@control|@live"`; spec 6.2 item 1 changes that pattern, so the test now expects `…|@editor|@setup`. Nothing else of it changed. Done-check item 4 allows only additions; this one change is the direct consequence of item 1.
2. **`rerun()`'s wait in `deep-dives.spec.ts`.** Spec 6.5 item 1 says every wait for a re-run's result allows 180 s on the demo host, "60 s as now otherwise". Besides the two 60 s waits (the warning in SB-D03 step 3, the local model's result in step 4), the helper `rerun()` waits for the re-run to end (the button enabled again) with 90 s; with a local model answering in up to 180 s this wait would end the test first. It now allows 180 s on the demo host and keeps its 90 s locally.
3. **The `--ai-cut` checklist has no "no message" lines.** The checklist of a normal run ends with SB-TL-05's lines "no message in Teams channel / mailbox of {escalation team}". The `--ai-cut` run does not acknowledge the incident (spec 6.4 item 2), so the workflow's 600 s acknowledgement timer (`s-wait-ack`) escalates it after the run, and those lines could not be ticked; SB-TL-05 is not among the `--ai-cut` checks (spec 6.4 item 3). Its checklist holds the storm's and the report's incident messages only.
4. **The "AI unavailable" wait counts from step 5.** Spec 6.4 item 3 says "within 120 s after the incident opens". AR-I-22's incident header has no opening time, so the check `SB-T-09 AI unavailable` compares the investigation's `ai_status_changed_at` with the incident's `created` timeline entry (AR-I-30); the driver's wait for it ends 120 s after step 5 first saw the incident (no earlier than 120 s after the opening).
5. **`parse_arguments`' answer.** It still answers the 5-tuple `(mode, deliveries, acts, via, measured)` (as a tuple subclass with the attribute `ai_cut`), so P-27's to P-32's tests that compare it with plain tuples are unchanged; for `--ai-cut` without `--via control` it answers the refusal text, which `main` prints with exit 2. The driver's `USAGE` line is unchanged (`test_usage` asserts it); `--ai-cut` is described in the module's docstring and the README.
6. **`Session.put` in `storm_api.py`.** AR-I-61 is a `PUT`; the driver's session had only `get` and `post`.
7. **Fix round: `demo-faults` changed** (spec 6.8 item 1's list as extended by CTX-D-114 (2)). Cause: the storm button lost its SL-F-3 call on the demo host (series of 15 Dec 2026, run 2) because `demo-faults` closed its connections without `Connection: close` and `demo-control`'s HTTP client reused one. Every answer of `demo-faults` now carries `Connection: close`. Test: "AR-X-03 every answer of demo-faults carries Connection: close". Section 1's statement that nothing under `demo/` changed no longer holds: `demo/faults/faults.py` gains 4 lines and `demo/control/src/test/` one test class.
8. **Fix round: a `demo-control` test** (CTX-D-114 (2)), "AR-X-03 the storm injects SL-F-3 after SL-F-1 on a fault agent that closes its connections"; no change to `demo-control`'s code. Its fault agent closes each connection 100 ms after its answer: on the loopback interface the JDK client sees an immediate close before its next call, so without that delay the test would pass with or without the header and prove nothing; the delay makes the demo host's race deterministic (Section 1a).
9. **Fix round: "DC-S04-05 the refusals of the Acknowledge page"'s first "View only." check waits `MINUTE`** (CTX-D-114 (3)). Cause: run 4's suite failed on the Mac's slow link while the viewer's page was still loading; a flaky wait, not a product fault.
10. **Section 6.9: three earlier tests changed as the direct consequence of the new card and state member** (done-check item 4 allows additions only). `InterfaceIT` "VD-R-01 the panel's texts and controls are unchanged" pins the page's script by its SHA-256 and lists its texts, ids, controls and elements: it now pins the new script and lists the card's items in addition (nothing earlier removed or changed). `StatusTest` "DC-S12-02 the six buttons with their descriptions" asserted the 8 members of `/api/state`; it now expects `client` as the 9th. `test_demo_host.py`'s fixture `harness` copies `panel_state.py` beside the scripts and starts a fake control panel with the default names (its URL as `VIGIL_CONTROL_URL` in `run`), because every `e2e.sh` and `storm.sh` run now reads the panel; the fake `Control` (used by `ai-cut.sh`'s test) can answer `client`. No earlier assertion changed in that file.
11. **The table is applied at once, not line after line.** Each "from" text is counted in the text before any replacement (DC-S12-08's counts) and replaced where it was found. Line after line, a name that is another line's "from" text (for example the client "Hira Baig (NOC L1)") would be replaced a second time; for every other name both readings give the same bundle. `ClientNamesTest`'s second test covers both.
12. **`panel_state.py` is a new tooling file.** `e2e.sh` (every suite) and `storm.sh` need the same sign-in and state read; the helper replaces `e2e.sh`'s inline Python of the deep dives. An answer of `/api/state` without `client` (a release before `p40-3`) counts as the defaults; a panel that cannot be reached exits 1 with one line instead of a Python traceback.
13. **`PUT /api/client`'s answers besides DC-S12-08's.** A missing key, a value that is not a string or a body that is not a JSON object: 400 with the problem of each such field (every key is required); keys other than the four are ignored; a body without `Content-Type: application/json`: 415 and nothing saved, as the panel's POSTs.
14. **The page's "Saved." line** ("until the next change, save or reset"): hidden when a field is edited, "Use default names" is pressed, "Save" is pressed again, or the Reset is confirmed in the dialog. The fields are filled with the saved names once, when the page first shows the panel, so the operator's typing is not overwritten by the 1 s refresh.
15. **The VD-C-02 Vitest test is in `web/src/app/tokens.test.ts`.** Spec Section 7 names "the test file that checks the mark today"; no Vitest test checked the mark before this session. `tokens.test.ts` is the file that reads the CSS Modules' rules, so the test is there.
16. **`app/src/test/java/vigil/SeparationTest.java` changed (owner's decision in this session).** Its tests BP-R-06, SL-B-10 and AR-R-03 read every file under `web/src` as UTF-8 text and failed on `web/src/app/product-mark.png`, the first binary file there (committed with CTX-D-115), so the gate failed already on the spec commit. Spec Section 6.9 keeps every file under `app/` unchanged; asked in the session, the owner chose to fix the test: it now reads each file's bytes as ISO-8859-1, so binary files are searched too and text files give the same result (the forbidden texts are ASCII). No product file under `app/` changed.

## 4. Document feedback (CTX-Q-8)

1. **Spec 6.7 step 6, `series.py` without `--package`.** The step's command `python3 tests/acceptance/demo-host/series.py tests/acceptance/results/P-40-series-{time}.txt` uses the default `P-34` (spec 6.3 item 3) and would overwrite the committed `tests/acceptance/results/P-34-SB-T-02.json`. Run it as `python3 tests/acceptance/demo-host/series.py --package P-40 tests/acceptance/results/P-40-series-{time}.txt` (Section 8). Likewise step 6's `series.sh` command already passes `--package P-40`.
2. **Spec 6.4 item 3, `SB-S05 ticket` and `SB-S05 incident messages` with `--via control`.** Both are checks of `--deliveries fakes` only; `--via control` needs `--deliveries checklist`, so in every `--ai-cut` run they are listed under `not_run` (as in every control-panel run). SB-T-09's "still sends its ticket and messages" is then evidenced by the result file's `incidents.storm.ticket_key` (set only after Jira answered) and by the ticked checklist; nothing in the driver reads the real Jira issue in this run.
3. **Spec 6.6 item 2, "`null` budget check for SB-D03 and SB-D04".** The scene objects have no budget check field (`{id, start_s, duration_s, budget_s}`) and no criterion judges a scene's budget except SB-D02's; `budget_s` holds the listed 240 and 120 for SB-D03 and SB-D04 as for the others. If `budget_s` was meant to be `null` for those two, it is a one-line change.

## 5. Blocking questions

None.

## 6. Versions introduced (BP-R-08)

None (no new dependency).

## 7. Values recorded under `docs/`

None; spec Section 9 names only owner-run result files and the SL-CP-3 section. The owner committed the day 1 result files (Section 8) and CTX-D-114 themselves.

## 8. Owner-run results

### In this session (done-check item 3, lab profile `test`)

Run on the tooling of `d9bff12` (`a3ff067` adds only this report's draft), 1 December 2026:

| Command | Result |
| --- | --- |
| `deploy/local.sh up --profile test` | exit 0; tenant ready at `demo.vigil.test` (run twice: the session's worker restarted after the first, which stopped Docker; the second with `--no-build` on the same images) |
| `deploy/local.sh e2e` | 56 passed (1.1 min), exit 0 |
| `VIGIL_STORM_RESULTS=$HOME/storm-results tests/acceptance/storm/with-playwright.sh` | the storm driver 33 of 33 `PASS` (`storm-immediate-20261201T183148Z.json`), AR-Q-07 no secret in the log; the suite `storm` 36 passed (3.6 min) and the deep dives 16 passed (28.5 s), exit 0: the same counts as P-39's run (CTX-D-112 (4)) |
| `deploy/local.sh down --volumes` | exit 0; containers and volumes removed |

Section 6.9's session, 16 December 2026, on the local installation (lab profile `test`) with the images of this branch:

| Command | Result |
| --- | --- |
| `deploy/local.sh up --profile test` | exit 0; tenant ready at `demo.vigil.test` |
| `deploy/local.sh e2e control` | 9 passed (7.3 min), among them "DC-S12-08 client names: …" (26.9 s: Asiacell and "Ali Hassan (NOC L1)" on noc-l1's no-access header after the Reset, then the defaults saved and reset); screenshots `control-client-names.png`, `control-client-names-header.png` show the card and the Techfinity mark |
| `deploy/local.sh e2e` | 56 passed (29.1 s), with the default names applied again; `login-1280.png` shows the mark on the login card |
| `deploy/local.sh down --volumes` | exit 0 |

### Owner-run steps (spec Section 6.7)

All of them run on the Mac and AWS; none ran here. In order, with the corrected `series.py` command of Section 4 item 1:

1. `release.yml` on `main` with the release name `p40-1`; on the Mac, on this branch, `deploy/images.sh --local`.
2. `deploy/deploy.sh demo p40-1`; `deploy/status.sh demo`; `tests/acceptance/demo-host/check.sh demo 2>&1 | tee tests/acceptance/results/P-40-aws.txt`.
3. `tests/acceptance/demo-host/secrets.sh demo`; Reset on the control panel.
4. `tests/acceptance/demo-host/e2e.sh demo`; `caffeinate -dims tests/acceptance/demo-host/e2e.sh demo control`; `tests/acceptance/demo-host/e2e.sh demo setup`; `caffeinate -dims tests/acceptance/demo-host/e2e.sh demo editor` (all `| tee -a tests/acceptance/results/P-40-demo-host.txt`).
5. `deploy/gpu.sh start` (refusals noted).
6. Day 1: `caffeinate -dims tests/acceptance/demo-host/series.sh demo --package P-40 --measured spikes/results/storm-timing-20261125T111259Z.json`; "Cut cloud AI: SL-F-4"; `caffeinate -dims tests/acceptance/demo-host/ai-cut.sh demo 2>&1 | tee tests/acceptance/results/P-40-ai-cut-1.txt` beside `tests/acceptance/demo-host/e2e.sh demo deep-dives 2>&1 | tee -a tests/acceptance/results/P-40-demo-host.txt`; "Clear all faults"; tick the five checklists; `python3 tests/acceptance/demo-host/series.py --package P-40 tests/acceptance/results/P-40-series-{time}.txt 2>&1 | tee -a tests/acceptance/results/P-40-demo-host.txt`.
7. Days 2 and 3: Reset; `caffeinate -dims tests/acceptance/demo-host/storm.sh demo --mode immediate --acts pages --with-playwright`; the cut, `ai-cut.sh` into `P-40-ai-cut-{2,3}.txt` beside `e2e.sh demo deep-dives`; "Clear all faults". Once, after a clear: `tests/acceptance/demo-host/storm.sh demo --mode immediate --ai-cut 2>&1 | tee -a tests/acceptance/results/P-40-demo-host.txt`; tick `storm-ai-cut-checklist-*.md`. `deploy/gpu.sh stop` each day.
8. Label `e2e` on the pull request; commit the results; a cloud session "Record the owner-run results of P-40" (or "Fix the failed owner-run results of P-40", spec 6.8).
9. (Not run: CTX-D-117, spec 6.10.) SB-T-08 and SB-T-10: the two recorded rehearsals; `P-40-rehearsal-{n}.txt` with `python3 tests/acceptance/demo-host/rehearsal.py`, `P-40-deep-dives-1.txt` with `python3 tests/acceptance/demo-host/rehearsal.py --deep-dives`.
10. `tests/acceptance/demo-host/secrets.sh demo --remove`; commit; "Record the owner-run results of P-40".

### Owner-run results on `p40-1` (recorded in the fix round, CTX-D-114)

| Step | Date | Result | Files |
| --- | --- | --- | --- |
| 2 `check.sh demo` | 1 Dec 2026 | 16 of 16 `PASS` | `P-40-aws.txt` |
| 4 suites | 1 Dec 2026 | default 50 passed, `control` 8 passed, `setup` 17 passed, `editor` 31 passed | `P-40-demo-host.txt` |
| 6 series (day 1, first try) | 14 Dec 2026 | Not counted (`5ee06b4`): Claude and OpenAI answered HTTP 401 (expired keys) and the local model's GPU host was down, so every run failed `SB-S04 investigation` (`ai_status unavailable`) and `SB-S06 approval page`. Checklists not ticked. | `P-40-series-20261214T190522Z.txt`, `storm-script-20261214T*.json` |
| 6 series (day 1) | 15 Dec 2026 | **Failed.** Run 1: driver 33 of 33, suite 36 passed. Run 2: driver failed at "step 5 Incidents finished within T0 + 360 s" (4 of 7 checks; then SB-S09 and SB-R-06): the storm button lost SL-F-3 (Section 1a; fixed). Runs 3, 4, 5: driver 33 of 33 each; the suite failed one test each from the Mac's link: run 3 "SL-A1-08 …", run 4 "DC-S04-05 …" (its wait fixed), run 5 "SL-A1-05 …" (Section 1a). The five checklists are not ticked. | `P-40-series-20261215T081510Z.txt`, `storm-script-20261215T081519Z.json` to `…085706Z.json`, `storm-checklist-20261215T082544Z.md` to `…090735Z.md`, `P-40-run2-host-logs.txt` |
| 6 `ai-cut.sh` (SB-T-09 part one) | 15 Dec 2026 | `PASS SB-T-09 part one` (control panel faults SL-F-1, SL-F-3, SL-F-4; Claude and OpenAI unreachable in all 20 rounds, Jira, the public name, Teams and SES connected). Counts as one of SB-T-09's three days: the fix touches no AI call, intake or delivery (CTX-D-114 (4), spec 6.8 item 2). | `P-40-ai-cut-1.txt` |
| 6 `e2e.sh demo deep-dives` | 15 Dec 2026 | The first run after the series failed "SL-A2-08 SB-D06" (no audit row "Routing rules saved as revision 2:"): run 5's suite had stopped before "SL-A2-06 SB-D02 step 2 on the routing rules screen" saves revision 2, so the deep dives need a storm whose suite ran to its end. After "Clear all faults", a Reset, `storm.sh demo --mode immediate --acts pages --with-playwright` (driver 29 of 29 `PASS`, suite 36 passed) and the cut again: **16 of 16 passed**; counts with the `ai-cut.sh` run as day 1 of SB-T-09. | `storm-immediate-20261215T110327Z.json`, `storm-checklist-20261215T110711Z.md`, `P-40-demo-host.txt` |

### `p40-2` (15 Dec 2026, committed by the owner in `368b9ef`)

`check.sh demo` 16 of 16; the suites default 50 passed (after a rerun from a Reset: the first run found day 1's storm), `control` 8, `setup` 17, `editor` 31 (`P-40-aws.txt`, `P-40-demo-host.txt`); the OpenAI key stored and `p40-2` redeployed. The series has not run on `p40-2`. `deploy/gpu.sh start` was refused once for capacity ("AWS has no g6.xlarge capacity now; try again in a few minutes (AR-ASM-06).", `P-40-demo-host.txt`, spec 6.7 step 5).

### Owner-run results on `p40-3` (16 and 19 Dec 2026, committed by the owner in `fca5592`, `b6bd3eb` and `9a3e157`)

`p40-3` was built and deployed from this branch as Section 6.9's session listed (CTX-D-115 (4)); `P-40-aws.txt` shows `release: "p40-3"`, `deployed_at: "2026-12-16T07:37:50Z"`, the GPU host running.

| Step | Date | Result | Files |
| --- | --- | --- | --- |
| 2 `check.sh demo` | 16 Dec 2026 | 16 of 16 `PASS` (`http-redirect` to `release`), no `FAIL` | `P-40-aws.txt` |
| 4 suite `control` | 16 Dec 2026 | **9 passed** (7.1 min), among them "DC-S12-08 client names: other names saved, Reset, the header's customer chip and Hira's display name show them; then the defaults again" (done-check item 7). Its first try was refused by the tooling before it ran, as built: `The control panel's client names differ from the defaults: …` (spec 6.9 item 2), then `Run deploy/images.sh --local first (it builds vigil/e2e:local).` | `P-40-demo-host.txt` |
| 4 suites `setup`, `editor` | 16 Dec 2026 | `setup` **17 passed** (1.1 min); `editor` **31 passed** (1.9 min) | `P-40-demo-host.txt` |
| 6 series (SB-T-02) | 16 Dec 2026 | **Passed.** `series.sh demo --package P-40 --measured spikes/results/storm-timing-20261125T111259Z.json`, 20261216T182458Z: five runs, each exit 0, driver 33 of 33 `PASS` and the suite `storm` passed in each (5 of 5); the five checklists ticked (18 of 18 lines each). `series.py --package P-40`: `PASS` `runs_5`, `settings_5`, `drivers_5`, `checklists_5`, `repeatability_5`, `similar_5`, `step_times_5`, `rb_db_01_4_of_5`; "suite storm passed in 5 of 5 runs"; `passed: true`. Times from T0 over the five runs: SB-TL-01 30.7 to 31.4 s, SB-TL-02 71.3 to 71.9 s, SB-TL-03 72.0 to 72.7 s, SB-TL-04 80.9 to 84.1 s, SB-TL-06 391.3 to 391.5 s, approved 481.4 s, SB-TL-08 481.9 to 482.0 s, SB-TL-10 566.9 to 571.9 s; step times diagnostics 0.7 to 0.8 s, AI and messages 8.9 to 12.0 s, action 0.5 to 0.6 s; summary lengths 667, 459, 557, 577, 553. Jira tickets NOC-75 to NOC-84. | `P-40-series-20261216T182458Z.txt`, `P-40-SB-T-02.json`, `storm-script-20261216T182509Z.json` to `…190933Z.json`, `storm-checklist-20261216T183513Z.md` to `…191945Z.md` |
| 6 `ai-cut.sh` (SB-T-09 part one, day 2) | 16 Dec 2026 | `PASS SB-T-09 part one` (19:26 to 19:36 UTC; control panel faults SL-F-1, SL-F-3, SL-F-4; Claude and OpenAI failed in 20 of 20 rounds, Jira, the public name, Teams and SES connected in 20 of 20) | `P-40-ai-cut-2.txt` |
| 6 `e2e.sh demo deep-dives` (day 2) | 16 Dec 2026 | **16 passed** (1.3 min), on the series' fifth storm, whose suite ran to its end. Its first try was refused by the tooling before it ran, as built: `SL-F-4 is not active: press "Cut cloud AI: SL-F-4" first.` | `P-40-demo-host.txt` |
| 7 storm (day 3) | 19 Dec 2026 | `storm.sh demo --mode immediate --acts pages --with-playwright`: driver 29 of 29 `PASS` (Hira Baig's acknowledgement on the Acknowledge page at 06:33:06Z, the approval by Usman Tariq, ticket NOC-86 Done; `SB-S09 dashboard formulas`: time to acknowledge 5.6, time to recover 40.4, alerts suppressed 650, incidents merged 47); the suite `storm` **36 passed** (5.0 min); the checklist ticked (18 of 18) | `storm-immediate-20261219T063105Z.json`, `storm-checklist-20261219T063511Z.md`, `P-40-demo-host.txt` |
| 7 `ai-cut.sh` (SB-T-09 part one, day 3) | 19 Dec 2026 | `PASS SB-T-09 part one` (06:38 to 06:48 UTC; as day 2: Claude and OpenAI failed in 20 of 20 rounds, the other five connected in 20 of 20) | `P-40-ai-cut-3.txt` |
| 7 `e2e.sh demo deep-dives` (day 3) | 19 Dec 2026 | **16 passed** (1.4 min) | `P-40-demo-host.txt` |
| 7 `storm.sh demo --mode immediate --ai-cut` | 19 Dec 2026 | **Passed** (06:50 to 06:52 UTC): Reset, "Cut cloud AI: SL-F-4" active, the SL-T-1 order `claude, openai`, the storm (INC-0002 and INC-0001), "AI unavailable: no_provider_reachable"; `PASS` `SB-S01 storm alerts` (126, 31, 95), `SB-S01 storm alert types`, `SB-S02 storm header`, `SB-S04 routing` (P1, Database Operations, informed VAS Service Owners, "Critical service affected"), `SB-T-09 AI unavailable`; then "Clear all faults: no fault active". `not_run`: `SB-S05 ticket` and `SB-S05 incident messages` (`--via control`, Section 4 item 2); the tickets NOC-88 (storm) and NOC-87 (report) were created; the checklist ticked (8 of 8: the storm's and the report's messages in Teams and the mailboxes). | `storm-ai-cut-20261219T065002Z.json`, `storm-ai-cut-checklist-20261219T065002Z.md`, `P-40-demo-host.txt` |
| 4 default suite | 16 and 19 Dec 2026 | **50 passed** (1.3 min) on 19 Dec after a Reset (the last run in `P-40-demo-host.txt`). Two earlier runs, 45 passed and 5 failed each, are not counted: on 16 Dec after the deep dives, and on 19 Dec before the day's storm, both on a tenant that still held a storm's two incidents (the Reset of spec 6.7 step 3 had not been done, or had not taken effect, before them). The five failures are the tests of the seeded starting state: "SB-V-38 the starting state of the dashboard" (alerts suppressed 650 against 525, incidents merged 47 against 46, time to recover 40.5 against 41.1 min), "DC-S10-04 …" (651 against 526), "DC-U-09 …" and "DC-S02-02 …" ("Includes 2 live incidents" against 1) and "VD-S-04 the empty incident list". A state left by the operator, not a product or test fault; not fixed (spec 6.8 item 1). | `P-40-demo-host.txt` |

SB-T-09's three days (spec 6.7 steps 6 and 7, done-check item 5): 15 Dec 2026 on `p40-1` (it keeps counting, CTX-D-115 (4)), 16 Dec and 19 Dec 2026 on `p40-3`; on each, `ai-cut.sh` ended with `PASS SB-T-09 part one` and `e2e.sh demo deep-dives` passed 16 of 16. The `deploy/gpu.sh` runs of 16 and 19 Dec are not in the result files (no capacity refusal noted).

### Done-check item 5 and item 7: state after the `p40-3` runs

| Item | State |
| --- | --- |
| Every check of `P-40-aws.txt` passes | Done (16 Dec 2026, `p40-3`) |
| The default suites and the suites `control`, `setup` and `editor` passed against the demo host | Done (`p40-3`: default 50, `control` 9, `setup` 17, `editor` 31) |
| `P-40-SB-T-02.json` `passed`; the suite `storm` passed completely in at least one of the five runs | Done (5 of 5) |
| On each of three days `ai-cut.sh` `PASS SB-T-09 part one` and `e2e.sh demo deep-dives` passed | Done (15, 16 and 19 Dec 2026) |
| The `--ai-cut` result file `passed` with its checklist ticked | Done (19 Dec 2026) |
| Two rehearsal results and the deep-dive rehearsal result `passed` (SB-T-08, SB-T-10) | Not held (CTX-D-117): spec 6.7 step 9 is not run (spec 6.10); the owner's report below stands in its place |
| Item 7: the suite `control` passes with the DC-S12-08 test on `p40-3` | Done (16 Dec 2026) |
| Item 7: the owner has seen the Techfinity mark on the header and the login card | Done: the owner confirmed it on 19 Dec 2026 (CTX-D-116 (3)) |

### Rehearsals (spec 6.7 step 9): not held (CTX-D-117)

| Rehearsal | State |
| --- | --- |
| SB-T-08, rehearsal 1 of the primary demo (`P-40-rehearsal-1.txt`) | Not held (CTX-D-117) |
| SB-T-08, rehearsal 2 of the primary demo (`P-40-rehearsal-2.txt`) | Not held (CTX-D-117) |
| SB-T-10, the deep dives SB-D01 to SB-D07 (`P-40-deep-dives-1.txt`) | Not held (CTX-D-117) |

No rehearsal session was held or recorded; no `P-40-rehearsal-{n}.txt`, `P-40-deep-dives-1.txt` or `.json` file was written, and `rehearsal.py` (with and without `--deep-dives`) was not run (spec 6.10 item 1). The company decided long before that no rehearsal session is recorded; client demos are already being given (Asiacell on 15 December 2026, the next on 20 December 2026), and their presentation, timing and order are decided by Techfinity's own people (CTX-D-117).

**The owner's report of 19 December 2026** (CTX-D-117 (1)), from his practice runs of the full demo on the demo installation and from the client demo of 15 December 2026:

- every deep dive SB-D01 to SB-D07 ran and worked as planned;
- in SB-D02 the incident escalated while nobody acknowledged (SL-A2-03), and its two approvals came from two different approvers (DM-R-32);
- in his later practice runs the primary demo ran within its 15 minutes;
- in the client demo the Teams client, the Jira ticket and a mail client were shown (SB-ASM-01).

The automated evidence beside it (CTX-D-117 (1)): the runs on `p40-3` above (SB-T-02's series `20261216T182458Z`; the suite `storm`; the deep dives SB-D03 to SB-D06, 16 of 16 on 15, 16 and 19 December 2026 with SB-T-09 part one; the suites `setup` and `editor` for SB-D01 and SB-D02 steps 1, 4 and 9; the `--ai-cut` storm of 19 December).

**Not measured, accepted by the owner** (CTX-D-117 (2)): the scene times against `30-jazz-storyboard` Section 7.1 and SB-D02's 18:00 (SB-T-08, SB-T-10); the 120 s gap between SB-D02's escalations; that the second approval request reached only Farah Naqvi's channel, mailbox and phone window. DC-ASM-01, DC-ASM-03 and DC-ASM-04 were not reported separately.

Part 4's rows SL-A2-01, SL-A2-03, SL-A2-04, SL-A2-06, SB-T-08, SB-T-10, DM-R-24, DC-ASM-01, DC-ASM-03, DC-ASM-04 and SB-ASM-01 are checked by review against CTX-D-117 (1) and (2) in place of the rehearsal files (spec 6.10 item 2); the SL-CP-3 review checks BP-CR-03 for SB-T-08 and SB-T-10 against this decision (CTX-D-117 (4)).

### Next owner-run steps

Done on 19 Dec 2026: the label `e2e`; the record session; the owner's look at the Techfinity mark; the SL-CP-3 review (Section 12). The pull request's e2e job passed on its re-run (CTX-D-116 (3)).

1. `tests/acceptance/demo-host/secrets.sh demo --remove`, if not yet run.
2. The owner merges the pull request.
3. After the merge, `release.yml` builds the final release from `main`; the owner deploys it with `deploy/deploy.sh demo {release}` on a day without a client demo (spec Section 10 item 10).

## 9. Lines of production code (`tools/loc.sh origin/main HEAD`)

305 (S: at most 800): the fix round's `Connection: close` in `demo/faults/faults.py` (4) and Section 6.9's `demo-control` Java (301: `ClientNames.java` 202, `Panel.java` 43, `ControlController.java` 23, `Bundle.java` 18, `Operations.java` 15). `tools/loc.sh` counts only `.java`, `.ts`, `.tsx`, `.py` and `.sh` files; Section 6.9 also adds 158 lines to the panel's page `demo/control/src/main/resources/static/index.html` and changes 16 lines of the two CSS Modules (8 in each), not counted. With them about 480 against CTX-D-115's estimate of about 360; still S. Everything else the package changes is under `tests/`, `demo/control/src/test/`, `web/src/**/*.test.ts`, `README.md`, `CLAUDE.md` and this report.

## 10. Gate command result

`tools/check-all.sh` on this branch (commit `a3ff067` plus this report), 1 December 2026: `== all checks passed`, exit 0.

| Step | Result |
| --- | --- |
| 0 docker daemon, 1 setup version, 1a test images | passed (setup version 1: see below) |
| 2 Java and web build and tests (`./mvnw -B verify`, 36:02 min) | BUILD SUCCESS: `app` 879 tests (0 failures, 0 errors, 0 skipped), `demo/control` 37; web: Vitest 72 files, 308 tests |
| 3 Python checks and tests | ruff clean; pytest 600 passed, 1 skipped, 42 deselected |
| 4 shellcheck, 5 data checks (49 checks, 0 failed), 6 compose validation, 7 traceability (`tools/trace.py --check`) | passed |

**Fix round** (commit `03a8b3a`'s tree), 15 Dec 2026: `tools/check-all.sh` `== all checks passed`, exit 0.

| Step | Result |
| --- | --- |
| 0 docker daemon, 1 setup version, 1a test images | passed |
| 2 Java and web build and tests (`./mvnw -B verify`, 29:57 min) | BUILD SUCCESS: `app` 879 tests (0 failures, 0 errors, 0 skipped), `demo/control` 38 (37 plus `ClosingFaultAgentIT`); web: Vitest 72 files, 308 tests |
| 3 Python checks and tests | ruff clean; pytest 637 passed, 1 skipped, 6 deselected (more run than in the build session because `demo/faults/` changed, which brings the lab's tests into the gate, CTX-D-036) |
| 4 shellcheck, 5 data checks (49 checks, 0 failed), 6 compose validation, 7 traceability | passed |

**Section 6.9** (CTX-D-115; commit `978a6bf`'s tree), 16 Dec 2026: `tools/check-all.sh` `== all checks passed`, exit 0.

| Step | Result |
| --- | --- |
| 0 docker daemon, 1 setup version, 1a test images | passed |
| 2 Java and web build and tests (`./mvnw -B verify`, 28:29 min) | BUILD SUCCESS: `app` 219 unit tests and 879 integration tests (`SeparationTest` among them, deviation 16), `demo/control` 16 unit tests (with `ClientNamesTest`) and 41 integration tests (with `ClientNamesIT`), 0 failures, 0 errors, 0 skipped; web: Vitest 72 files, 309 tests (with the VD-C-02 test) |
| 3 Python checks and tests | ruff clean; pytest 638 passed, 1 skipped, 6 deselected (with `test_client_names_refusal`) |
| 4 shellcheck, 5 data checks (49 checks, 0 failed), 6 compose validation, 7 traceability | passed |

The first run of this session failed in step 2 on `SeparationTest` and `web/src/app/product-mark.png` (deviation 16); the run above is after its fix.

**The cloud environment.** The environment's setup script (`tools/cloud-setup.sh`, setup version 1) failed when this session's container was built: `curl: (22) The requested URL returned error: 618` from the proxy while downloading Docker Compose, after Temurin 25 had been installed. The same download succeeded later in the session, so the failure was transient and the script needs no change. Its re-run in the session was refused by the session's permission check; with the owner's agreement, its steps were run by hand with the script's pins (Docker Compose 2.40.3 into `/usr/local/lib/docker/cli-plugins`, `shellcheck` from Ubuntu, `/opt/vigil-tools` from `tools/requirements-dev.txt`, gitleaks 8.30.1, each download checked against its checksum file) and `/etc/vigil-cloud-setup.version` written as `1` (`/etc/vigil-cloud-setup.seconds` `0`: the script's run time was not measured).

## 11. Follow-up items for later packages

None from the build. From the pull request's e2e job (CTX-D-116 (3), (7)): "DC-S03-07 countdowns and the observation window were counted" can catch the approval step "Waiting" without its countdown for a moment after the decision, because `WorkspaceController` reads the pending timers and the step executions in two queries; a later package may read them in one snapshot, or the recorder may ignore a sample taken at the decision.

## 12. SL-CP-3 review (`60-build-plan` Section 8.3)

### BP-CR-02 (build session)

`tools/trace.py --check` passes: every row with proof `test` in the part 4 tables of the specs has a test that names its ID; P-40's part 4 rows are all "checked by review". `tools/trace.py` lists the IDs of the earlier documents that no test names and that no spec of a package with a report on `main` marks "checked by review". On this branch, 1 December 2026:

| Prefix | IDs listed |
| --- | --- |
| CTX | 124 |
| SL | 63 |
| PM | 194 |
| DM | 140 |
| DC | 108 |
| AR | 54 |
| SB | 104 |
| VD | 16 |
| DD | 29 |

The full list:

```text
CTX: 124 without a test or a review mark
  CTX-Q-1
  CTX-Q-2
  CTX-Q-3
  CTX-Q-4
  CTX-Q-5
  CTX-Q-6
  CTX-Q-7
  CTX-Q-8
  CTX-D-001
  CTX-D-002
  CTX-D-003
  CTX-D-004
  CTX-D-005
  CTX-D-006
  CTX-D-007
  CTX-D-008
  CTX-D-009
  CTX-D-010
  CTX-D-011
  CTX-D-012
  CTX-D-013
  CTX-D-014
  CTX-D-015
  CTX-D-016
  CTX-D-017
  CTX-D-018
  CTX-D-019
  CTX-D-020
  CTX-D-021
  CTX-D-022
  CTX-D-023
  CTX-D-024
  CTX-D-025
  CTX-D-026
  CTX-D-027
  CTX-D-028
  CTX-D-029
  CTX-D-030
  CTX-D-031
  CTX-D-032
  CTX-D-033
  CTX-D-034
  CTX-D-035
  CTX-D-036
  CTX-D-037
  CTX-D-038
  CTX-D-039
  CTX-D-040
  CTX-D-041
  CTX-D-042
  CTX-D-043
  CTX-D-044
  CTX-D-045
  CTX-D-046
  CTX-D-047
  CTX-D-048
  CTX-D-049
  CTX-D-050
  CTX-D-051
  CTX-D-052
  CTX-D-053
  CTX-D-054
  CTX-D-055
  CTX-D-056
  CTX-D-057
  CTX-D-058
  CTX-D-059
  CTX-D-060
  CTX-D-061
  CTX-D-062
  CTX-D-063
  CTX-D-064
  CTX-D-065
  CTX-D-066
  CTX-D-068
  CTX-D-069
  CTX-D-070
  CTX-D-071
  CTX-D-072
  CTX-D-073
  CTX-D-074
  CTX-D-075
  CTX-D-076
  CTX-D-077
  CTX-D-078
  CTX-D-079
  CTX-D-080
  CTX-D-081
  CTX-D-082
  CTX-D-083
  CTX-D-085
  CTX-D-086
  CTX-D-087
  CTX-D-088
  CTX-D-089
  CTX-D-090
  CTX-D-091
  CTX-D-092
  CTX-D-093
  CTX-D-094
  CTX-D-095
  CTX-D-096
  CTX-D-097
  CTX-D-098
  CTX-D-099
  CTX-D-100
  CTX-D-101
  CTX-D-102
  CTX-D-103
  CTX-D-104
  CTX-D-105
  CTX-D-106
  CTX-D-107
  CTX-D-108
  CTX-D-109
  CTX-D-110
  CTX-D-111
  CTX-D-112
  CTX-D-113
  CTX-O-01
  CTX-O-02
  CTX-O-03
  CTX-O-04
  CTX-O-05
SL: 63 without a test or a review mark
  SL-A3-08
  SL-X-01
  SL-X-02
  SL-X-03
  SL-X-04
  SL-X-05
  SL-X-06
  SL-X-07
  SL-X-08
  SL-X-09
  SL-X-10
  SL-X-11
  SL-X-12
  SL-X-13
  SL-X-14
  SL-X-15
  SL-X-16
  SL-C-01
  SL-C-02
  SL-C-03
  SL-C-04
  SL-C-05
  SL-C-06
  SL-C-07
  SL-C-08
  SL-C-09
  SL-C-10
  SL-C-11
  SL-C-12
  SL-C-13
  SL-C-14
  SL-C-15
  SL-C-16
  SL-C-17
  SL-C-18
  SL-C-19
  SL-ASM-01
  SL-ASM-03
  SL-O-01
  SL-O-02
  SL-O-03
  SL-O-04
  SL-O-05
  SL-O-06
  SL-O-07
  SL-O-08
  SL-O-09
  SL-O-10
  SL-O-11
  SL-O-12
  SL-O-13
  SL-O-14
  SL-O-15
  SL-O-16
  SL-O-17
  SL-O-18
  SL-O-19
  SL-O-20
  SL-O-21
  SL-O-22
  SL-O-23
  SL-F-4
  SL-CR-01
PM: 194 without a test or a review mark
  PM-M01
  PM-M02
  PM-M03
  PM-M04
  PM-M05
  PM-M06
  PM-M07
  PM-M08
  PM-M09
  PM-M10
  PM-M11
  PM-M12
  PM-M13
  PM-M14
  PM-M15
  PM-M16
  PM-M17
  PM-M18
  PM-M19
  PM-M20
  PM-M21
  PM-M22
  PM-M23
  PM-M24
  PM-M25
  PM-M26
  PM-M27
  PM-M28
  PM-M01-L1
  PM-M01-L2
  PM-M02-L1
  PM-M02-L2
  PM-M03-L1
  PM-M04-L1
  PM-M04-L2
  PM-M04-L3
  PM-M05-L1
  PM-M05-L2
  PM-M06-L1
  PM-M06-L2
  PM-M07-L1
  PM-M08-L1
  PM-M08-L2
  PM-M08-L3
  PM-M09-10
  PM-M09-L1
  PM-M09-L2
  PM-M10-L1
  PM-M10-L2
  PM-M10-L3
  PM-M11-L1
  PM-M11-L2
  PM-M11-L3
  PM-M11-L4
  PM-M12-L1
  PM-M12-L2
  PM-M13-L1
  PM-M13-L2
  PM-M14-L1
  PM-M14-L2
  PM-M14-L3
  PM-M15-L1
  PM-M16-L1
  PM-M16-L2
  PM-M17-L1
  PM-M18-L1
  PM-M18-L2
  PM-M19-L1
  PM-M19-L2
  PM-M20-L1
  PM-M20-L2
  PM-M21-L1
  PM-M21-L2
  PM-M22-L1
  PM-M22-L2
  PM-M23-L1
  PM-M24-L1
  PM-M24-L2
  PM-K-11
  PM-K-12
  PM-K-13
  PM-K-14
  PM-WV-01
  PM-WV-02
  PM-WV-03
  PM-WV-04
  PM-I-01
  PM-I-02
  PM-I-03
  PM-I-04
  PM-I-05
  PM-I-08
  PM-I-09
  PM-I-10
  PM-I-11
  PM-I-12
  PM-I-13
  PM-I-14
  PM-I-15
  PM-I-16
  PM-I-17
  PM-I-18
  PM-I-19
  PM-I-20
  PM-I-21
  PM-I-22
  PM-I-23
  PM-I-24
  PM-I-25
  PM-I-26
  PM-I-27
  PM-I-28
  PM-I-29
  PM-I-30
  PM-I-31
  PM-I-32
  PM-I-33
  PM-I-34
  PM-I-35
  PM-I-36
  PM-I-37
  PM-I-38
  PM-I-39
  PM-I-40
  PM-I-41
  PM-I-42
  PM-I-43
  PM-EV-01
  PM-EV-02
  PM-EV-03
  PM-EV-04
  PM-EV-05
  PM-EV-06
  PM-EV-07
  PM-EV-08
  PM-EV-09
  PM-EV-10
  PM-EV-11
  PM-EV-12
  PM-EV-14
  PM-T-L1
  PM-T-L2
  PM-T-L3
  PM-T-L4
  PM-T-L5
  PM-DC-01
  PM-DC-02
  PM-DC-03
  PM-DC-04
  PM-DC-05
  PM-DC-06
  PM-EX-01
  PM-EX-02
  PM-EX-03
  PM-EX-04
  PM-EX-05
  PM-EX-06
  PM-EX-07
  PM-EX-08
  PM-EX-09
  PM-EX-10
  PM-D-01
  PM-D-02
  PM-D-03
  PM-D-04
  PM-D-05
  PM-D-06
  PM-D-07
  PM-D-09
  PM-D-10
  PM-D-11
  PM-D-12
  PM-D-13
  PM-D-14
  PM-ASM-01
  PM-ASM-02
  PM-ASM-04
  PM-O-01
  PM-O-02
  PM-O-03
  PM-O-04
  PM-O-05
  PM-O-06
  PM-O-07
  PM-O-08
  PM-O-09
  PM-O-10
  PM-O-11
  PM-O-12
  PM-O-13
  PM-O-14
  PM-O-15
  PM-O-16
  PM-O-17
DM: 140 without a test or a review mark
  DM-A-01
  DM-A-02
  DM-A-03
  DM-A-04
  DM-A-05
  DM-A-06
  DM-A-07
  DM-A-08
  DM-A-09
  DM-A-10
  DM-A-11
  DM-A-12
  DM-A-13
  DM-A-14
  DM-A-15
  DM-A-16
  DM-A-17
  DM-A-18
  DM-A-19
  DM-A-20
  DM-A-21
  DM-A-22
  DM-A-23
  DM-A-24
  DM-A-25
  DM-A-26
  DM-A-27
  DM-A-28
  DM-V-04
  DM-SM01-T1
  DM-SM01-T2
  DM-SM01-T3
  DM-SM02-T1
  DM-SM02-T2
  DM-SM02-T3
  DM-SM03-T1
  DM-SM03-T2
  DM-SM03-T3
  DM-SM03-T4
  DM-SM04-T1
  DM-SM04-T2
  DM-SM05-T1
  DM-SM05-T2
  DM-SM05-T3
  DM-SM05-T4
  DM-SM05-T5
  DM-SM05-T6
  DM-SM06-T1
  DM-SM06-T2
  DM-SM06-T3
  DM-SM06-T4
  DM-SM07-T1
  DM-SM07-T2
  DM-SM07-T3
  DM-SM07-T4
  DM-SM07-T5
  DM-SM07-T6
  DM-SM08-T1
  DM-SM08-T2
  DM-SM08-T3
  DM-SM08-T4
  DM-SM08-T5
  DM-SM09-T1
  DM-SM09-T2
  DM-SM09-T3
  DM-SM10-T1
  DM-SM10-T2
  DM-SM10-T3
  DM-SM10-T4
  DM-SM10-T5
  DM-SM10-T6
  DM-SM11-T1
  DM-SM11-T2
  DM-SM11-T3
  DM-SM11-T4
  DM-SM11-T5
  DM-SM11-T6
  DM-SM11-T7
  DM-SM11-T8
  DM-SM12-T1
  DM-SM12-T2
  DM-SM12-T3
  DM-SM12-T4
  DM-SM12-T5
  DM-SM12-T6
  DM-SM12-T7
  DM-SM12-T8
  DM-SM12-T9
  DM-SM12-T10
  DM-SM13-T1
  DM-SM13-T2
  DM-SM13-T3
  DM-SM13-T4
  DM-SM15-T1
  DM-SM15-T2
  DM-SM15-T3
  DM-D-01
  DM-D-02
  DM-D-03
  DM-D-04
  DM-D-05
  DM-D-06
  DM-D-07
  DM-D-08
  DM-D-10
  DM-D-11
  DM-D-12
  DM-D-13
  DM-D-14
  DM-D-15
  DM-D-16
  DM-D-17
  DM-D-18
  DM-D-19
  DM-D-20
  DM-D-21
  DM-ASM-01
  DM-ASM-02
  DM-ASM-03
  DM-ASM-04
  DM-ASM-05
  DM-ASM-06
  DM-ASM-08
  DM-L-01
  DM-L-02
  DM-L-03
  DM-O-01
  DM-O-02
  DM-O-03
  DM-O-04
  DM-O-05
  DM-O-06
  DM-O-07
  DM-O-08
  DM-O-09
  DM-O-10
  DM-O-11
  DM-O-12
  DM-O-13
  DM-O-14
DC: 108 without a test or a review mark
  DC-A-01
  DC-A-02
  DC-A-08
  DC-A-09
  DC-A-10
  DC-A-11
  DC-A-12
  DC-A-18
  DC-R-01
  DC-R-02
  DC-R-03
  DC-R-04
  DC-R-05
  DC-R-07
  DC-M-01
  DC-M-02
  DC-M-03
  DC-M-04
  DC-M-05
  DC-M-06
  DC-M-07
  DC-M-08
  DC-M-09
  DC-M-10
  DC-M-11
  DC-M-12
  DC-M-13
  DC-M-14
  DC-M-15
  DC-M-16
  DC-M-17
  DC-M-18
  DC-M-19
  DC-M-20
  DC-M-21
  DC-M-22
  DC-M-23
  DC-M-24
  DC-M-25
  DC-M-26
  DC-M-27
  DC-M-28
  DC-M-29
  DC-M-30
  DC-M-31
  DC-M-32
  DC-M-33
  DC-M-34
  DC-M-35
  DC-M-36
  DC-M-37
  DC-M-38
  DC-M-39
  DC-M-40
  DC-M-41
  DC-M-42
  DC-M-43
  DC-S06-16
  DC-S07-05
  DC-S08-05
  DC-L-01
  DC-L-02
  DC-L-03
  DC-L-04
  DC-L-05
  DC-L-06
  DC-L-07
  DC-L-08
  DC-L-09
  DC-L-10
  DC-L-11
  DC-L-12
  DC-L-13
  DC-L-14
  DC-D-01
  DC-D-02
  DC-D-03
  DC-D-04
  DC-D-05
  DC-D-06
  DC-D-07
  DC-D-08
  DC-D-09
  DC-D-10
  DC-D-11
  DC-D-12
  DC-D-13
  DC-D-14
  DC-D-15
  DC-D-16
  DC-D-17
  DC-A-03
  DC-A-04
  DC-A-05
  DC-A-06
  DC-A-07
  DC-A-13
  DC-A-16
  DC-A-17
  DC-A-19
  DC-ASM-01
  DC-ASM-02
  DC-ASM-03
  DC-ASM-04
  DC-O-01
  DC-O-02
  DC-O-03
  DC-O-04
AR: 54 without a test or a review mark
  AR-A-01
  AR-A-02
  AR-A-03
  AR-A-04
  AR-A-05
  AR-A-06
  AR-A-07
  AR-A-08
  AR-A-21
  AR-A-22
  AR-A-24
  AR-U-05
  AR-M-25
  AR-M-26
  AR-M-27
  AR-M-28
  AR-S-10
  AR-D-01
  AR-D-02
  AR-D-03
  AR-D-04
  AR-D-05
  AR-D-06
  AR-D-07
  AR-D-08
  AR-D-09
  AR-D-10
  AR-D-11
  AR-D-12
  AR-D-13
  AR-D-14
  AR-D-15
  AR-D-16
  AR-D-18
  AR-D-17
  AR-A-09
  AR-A-10
  AR-A-11
  AR-A-12
  AR-A-13
  AR-A-14
  AR-A-15
  AR-A-16
  AR-A-17
  AR-A-18
  AR-A-19
  AR-A-20
  AR-A-23
  AR-ASM-07
  AR-ASM-09
  AR-L-01
  AR-L-02
  AR-L-03
  AR-O-01
SB: 104 without a test or a review mark
  SB-SET-01
  SB-SET-02
  SB-SET-03
  SB-SET-04
  SB-SET-05
  SB-SET-06
  SB-SET-07
  SB-SET-08
  SB-S00
  SB-S01
  SB-S02
  SB-S03
  SB-S04
  SB-S05
  SB-S06
  SB-S07
  SB-S10
  SB-TL-01
  SB-TL-02
  SB-TL-03
  SB-TL-04
  SB-TL-05
  SB-TL-06
  SB-TL-07
  SB-TL-08
  SB-TL-09
  SB-TL-10
  SB-R-01
  SB-R-02
  SB-R-03
  SB-R-04
  SB-R-05
  SB-R-06
  SB-V-01
  SB-V-02
  SB-V-03
  SB-V-04
  SB-V-05
  SB-V-06
  SB-V-07
  SB-V-08
  SB-V-09
  SB-V-10
  SB-V-11
  SB-V-12
  SB-V-13
  SB-V-14
  SB-V-15
  SB-V-16
  SB-V-17
  SB-V-18
  SB-V-19
  SB-V-20
  SB-V-21
  SB-V-22
  SB-V-23
  SB-V-24
  SB-V-25
  SB-V-26
  SB-V-27
  SB-V-28
  SB-V-29
  SB-V-30
  SB-V-31
  SB-V-32
  SB-V-33
  SB-V-34
  SB-V-35
  SB-V-36
  SB-V-37
  SB-V-40
  SB-V-41
  SB-V-42
  SB-D-01
  SB-D-02
  SB-D-03
  SB-D-04
  SB-D-05
  SB-D-06
  SB-D-07
  SB-D-08
  SB-D-09
  SB-D-10
  SB-D-11
  SB-D-12
  SB-D-13
  SB-A-01
  SB-A-02
  SB-A-03
  SB-A-04
  SB-A-05
  SB-A-06
  SB-A-08
  SB-A-07
  SB-O-01
  SB-O-02
  SB-O-03
  SB-D01
  SB-D02
  SB-D03
  SB-D04
  SB-D05
  SB-D06
  SB-D07
VD: 16 without a test or a review mark
  VD-S-11
  VD-S-12
  VD-S-13
  VD-S-14
  VD-D-01
  VD-D-02
  VD-D-03
  VD-D-04
  VD-D-05
  VD-D-06
  VD-D-07
  VD-D-08
  VD-D-09
  VD-D-10
  VD-D-11
  VD-ASM-01
DD: 29 without a test or a review mark
  DD-O-01
  DD-O-02
  DD-F-00
  DD-F-11
  DD-F-12
  DD-R-01
  DD-R-02
  DD-R-03
  DD-R-04
  DD-R-05
  DD-R-06
  DD-R-08
  DD-R-09
  DD-R-11
  DD-K-01
  DD-K-02
  DD-K-08
  DD-K-09
  DD-K-10
  DD-K-12
  DD-K-13
  DD-K-14
  DD-K-15
  DD-K-16
  DD-ASM-01
  DD-ASM-03
  DD-ASM-05
  DD-O-03
  DD-O-04
```

The review of this list is BP-CR-02's second half, made by the Claude project.

### BP-CR-05 (build session)

P-40 builds only the tooling of spec Section 6: the demo-host scripts and their tests under `tests/acceptance/demo-host/`, the storm driver's `--ai-cut` and its tests under `tests/acceptance/storm/`, and the waits of `tests/e2e/deep-dives.spec.ts`. It adds no screen element, operation, field, setting or behaviour to Vigil or to the control panel; `app/`, `web/`, `demo/` and `deploy/` are unchanged, as are the OpenAPI file and the database. It adds no item to list A or B of `01-scope-lock`.

### BP-CR-01, BP-CR-03, BP-CR-04, BP-CR-06, BP-CR-07 and BP-CR-02's review (Claude project, 19 December 2026; CTX-D-116)

Written by the Claude project after the record session (`c92b859`), with the owner's answers of 19 December 2026. Every result below is on the release `p40-3` unless named otherwise; `p40-3` holds this branch's product code (nothing under `app/`, `web/` or `demo/` changed after `978a6bf`).

**Verdict: SL-CP-3 is reached (19 Dec 2026)** under the owner's decision CTX-D-117 (the recorded rehearsals are not held). BP-CR-01 to BP-CR-07 pass; BP-CR-08 is removed with SL-A3-08. Phase E is complete.

| ID | Check | Result |
| --- | --- | --- |
| BP-CR-01 | Every scene SB-S00 to SB-S10 and SB-D01 to SB-D07 runs on the demo installation with its exact values | **Passed under CTX-D-117.**<br>• SB-S01 to SB-S09: SB-T-02's series `20261216T182458Z` (five runs in mode `script`, real Jira, Teams and SES): the driver 33 of 33 checks and the suite `storm` passed in each run, every checklist ticked (18 of 18 lines); SB-S09's dashboard as the storyboard gives.<br>• SB-S00 and SB-S10 (no product behaviour, carried from SL-CP-2) and the primary demo in sequence: the owner's practice runs and the client demo of 15 Dec 2026 (CTX-D-117 (1)).<br>• SB-D01: the suite `setup`, 17 passed.<br>• SB-D02: the suite `editor`, 31 passed (steps 1, 4 and 9); the suite `storm`'s tests "SL-A2-06 SB-D02 step 2 on the routing rules screen", "SL-A2-06 a test replay of the storm incident on the draft of version 2" and "DC-S06-13 a version replay …" in every storm run (steps 2 and 3); steps 6 to 8 (the re-run, the escalations, the two approvers): the owner's practice runs (CTX-D-117 (1)); the 120 s gap and the second request reaching only Farah Naqvi not measured (CTX-D-117 (2)).<br>• SB-D03 to SB-D06: `e2e.sh demo deep-dives` 16 of 16 on 15, 16 and 19 Dec 2026, with SL-F-4 active.<br>• SB-D07: the owner's practice runs (CTX-D-117 (1)); its product behaviour is also tested by "SL-A2-04 not_recovered at the maximum wait; the incident stays open" (`RecoveryStepIT`) and "SL-A2-04 after an execution of the run, a second Approval step is refused" (`ApprovalStepIT`). |
| BP-CR-02 | `tools/trace.py` lists no part 4 ID without its proof; the list of earlier-document IDs with no test is reviewed | **Passed.** `tools/trace.py --check` passes on 19 Dec 2026. The list has the counts of 1 Dec 2026 (above) except CTX 127 (the decisions CTX-D-114, CTX-D-115 and CTX-D-117 added). Review: every listed ID is a decision, quality check, open item, assumption or rule of a round document, a full-product item marked "Later (not built)", a timing value judged by the driver's result files (SB-TL-01 to SB-TL-10), or an item proved by P-40's owner-run review: DC-ASM-01, DC-ASM-03 and DC-ASM-04 stay in it until P-40's report is on `main` (`trace.py` counts review marks only from merged specs). None needs a test that Phase E should have written. |
| BP-CR-03 | Every spike and test that Section 9 assigns to the phase has passed, with its result in a package report | **Passed under CTX-D-117.** Section 9 assigns three tests to P-40 and none to the other packages of Phase E:<br>• **SB-T-09**: passed. `ai-cut.sh` `PASS SB-T-09 part one` with the deep dives 16 of 16 on 15 Dec (`p40-1`, CTX-D-115 (4)), 16 and 19 Dec 2026; the storm under SL-F-4 (`storm-ai-cut-20261219T065002Z.json`) passed with its checklist ticked (Section 8).<br>• **SB-T-08** and **SB-T-10**: the recorded rehearsals are not held; the owner's report and the automated runs stand in their place (CTX-D-117; Section 9's rows as changed in `60-build-plan` v1.47). |
| BP-CR-04 | Every "Document feedback" item of the phase is resolved in the decision log or carried with an owner | **Passed.** P-35: CTX-D-102; P-36: CTX-D-104; P-37: CTX-D-106; P-45: CTX-D-108; P-38: CTX-D-110; P-39: CTX-D-112; P-40's items 1 to 3 (Section 4): CTX-D-116 (2). None is open. |
| BP-CR-05 | Nothing outside list A and list B was built | **Passed.** The build session's text above predates Section 6.9: CTX-D-115 added the control panel's client names (DC-S12-08) and the Techfinity product mark (VD-C-02), a Phase E change request decided by the owner (SL-CR-03, amendment BP-A-41). Nothing else outside list A and list B was built. |
| BP-CR-06 | The owner decides on every change request collected in the phase | **Passed** (19 Dec 2026, CTX-D-116 (5)). CTX-D-115 (client names, the product mark) and CTX-D-117 (no recorded rehearsals) were decided when raised; P-39 L2 stays accepted without change (CTX-D-112 (2)); no other change request is open. |
| BP-CR-07 | Repeatability: SB-T-02 five runs (SL-A3-04) | **Passed.** Five runs in a row on `p40-3`, each from the control panel's Reset (the driver's step 1 through `demo-control`): `repeatability_5` and every other criterion of `P-40-SB-T-02.json` passed. The series of 15 Dec on `p40-1` failed and was repeated after the fix round (CTX-D-114), because a fix of `demo-faults` needs a new series on the release that is merged (spec 6.8 item 2). |
