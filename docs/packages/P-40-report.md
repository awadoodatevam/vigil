# P-40 — Report: Full demo hardening

| Field | Value |
| --- | --- |
| Package | P-40 Full demo hardening (spec `docs/packages/P-40.md`) |
| Branch | `p-40-full-demo-hardening` |
| Pin date (BP-R-08) | 1 December 2026 |
| Built by | Claude Code, cloud session in the environment `vigil` (Temurin 25.0.4.1); the environment's setup script failed at container start (Section 10) and its steps were run by hand |
| State | Built; the gate command passes (Section 10). Done-check item 3 in this session (lab profile `test`): Section 8. `tools/loc.sh` 0. The owner-run steps of spec Section 6.7 are open; the SL-CP-3 review (Section 13) is written by the build session for BP-CR-02 and BP-CR-05 and by the Claude project for the rest. |

## 1. What was built

The demo-host and driver tooling of spec Section 6 (CTX-D-113 (2) to (7)); nothing under `app/`, `web/`, `demo/` or `deploy/` changed.

| Requirement | Built |
| --- | --- |
| SL-A2-05, SB-T-09 (tooling) | `tests/acceptance/demo-host/e2e.sh {installation} deep-dives` (spec 6.2 item 3): reads the control panel's active faults as `ai-cut.sh` does, refuses unless SL-F-4 is active (`SL-F-4 is not active: press "Cut cloud AI: SL-F-4" first.`) and unless `storm-driver-done` is in `~/.vigil-demo/{installation}/e2e` (`Run storm.sh first.`), exit 1 in both cases; then runs `--grep "(?=.*@storm)(?=.*@ai-down)"` in that run folder (container `vigil-demo-e2e-deep-dives`). |
| SB-T-02 (tooling) | `e2e.sh`: the suite `storm` runs `--grep @storm --grep-invert @ai-down`; the run without a suite runs `--grep-invert "@local|@ai-down|@storm|@control|@live|@editor|@setup"`; any other suite keeps `--grep "@{suite}"` (spec 6.2 items 1, 2). `storm.sh` removes `storm-driver-done` and `storm-driver-failed` from the run folder before the driver and writes one of them after it (spec 6.3 item 1). `series.sh` and `series.py` take `--package P-34|P-40` (default `P-34`): the manifest `{package}-series-{UTC start}.txt` (its first comment line also names the package) and the verdict `{package}-SB-T-02.json`; usage lines gain `[--package P-34|P-40]` (spec 6.3 item 3). |
| SB-T-09, SL-A2-05 (storm part) | `storm.sh --ai-cut` passes `--ai-cut` to the driver and refuses it (usage, exit 2) with `--with-playwright`, `--live` and `--mode script`; usage gains `[--ai-cut]` (spec 6.3 item 2). The storm driver's `--ai-cut` (spec 6.4): `parse_arguments` accepts it only with `--via control` (otherwise `--ai-cut needs --via control.`, exit 2); the run is step 1 Reset, the button `cut-cloud-ai` and `/api/state` every 1 s until SL-F-4 is active (60 s), AR-I-61 `PUT /api/v1/ai/task-assignments/SL-T-1` `{"provider_keys": ["claude", "openai"]}` as `admin` (200 expected), step 2, step 4 (AR-I-63 read first, then the storm button), step 5, a wait of at most 120 s for AR-I-25 `unavailable`/`no_provider_reachable` and AR-I-63's increased `unreachable` counts, the checks `SB-S01 storm alerts`, `SB-S01 storm alert types`, `SB-S02 storm header`, `SB-S04 routing`, `SB-T-09 AI unavailable`, `SB-S05 ticket`, `SB-S05 incident messages` in that order, then in every case the button `clear` and `/api/state` every 1 s until no fault is active (300 s). The result file `storm-ai-cut-{UTC start}.json` (`ai_cut: true`) and the checklist `storm-ai-cut-checklist-{UTC start}.md`. `tests/acceptance/storm/README.md` describes it. |
| SL-A2-01 to SL-A2-08 on the demo host (tooling) | `tests/e2e/deep-dives.spec.ts`: every wait for a re-run's result or warning allows 180 s when `VIGIL_BASE_URL` is not the local installation's `http://demo.vigil.test:8080`, as before otherwise (spec 6.5 item 1; deviation 2). The SB-D05 test already accepted the demo host's values (spec 6.5 item 2), so it is unchanged. |
| SB-T-10, DM-R-24 (a) to (c) (tooling) | `rehearsal.py --deep-dives {file}` (spec 6.6 item 2): the items `date`, `SB-D01` to `SB-D07`, `end`, `escalation-1`, `escalation-2` (`HH:MM:SS`), `approval-2-only-dbops-lead`, `SB-D01-values` to `SB-D07-values` in this order; writes `{file}.json` with `date`, `scenes` (`id`, `start_s`, `duration_s`, `budget_s` 180, 1080, 240, 120, 120, 120, 720), `escalation_gap_s`, `criteria` (`d02_within_budget`, `escalations_120`, `approval_2_lead_only`, `values_yes`) and `passed`; errors `Line {n}: {reason}`, exit 2. Without the option it is P-34's (spec 6.6 item 1). |
| SB-T-08, DC-ASM-01, DC-ASM-03, DC-ASM-04, SB-ASM-01, SB-ASM-03, SL-A3-04, SL-CP-3 | Owner-run (Section 8); P-34's `rehearsal.py`, `ai-cut.sh` and the series scripts are used as they are. |
| Done-check 1 | `CLAUDE.md`'s Commands row "Runs against the demo installation" names `e2e.sh … deep-dives`, `storm.sh … --ai-cut`, `series.sh --package`, `series.py --package`, `rehearsal.py --deep-dives` (`docs/packages/P-40.md` Section 6.7); `README.md`'s demo-host line; `tests/acceptance/storm/README.md`. |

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

`test_storm.py` gains the fake `AiCutWorld` (a subclass of the existing `World`: the cut and clear buttons, AR-I-61, AR-I-25 unavailable, AR-I-63 counts, the `created` timeline entry). Playwright: `deep-dives.spec.ts`'s waits (Section 1); its tests keep their names and their local results (Section 8).

## 3. Deviations from the spec

1. **An earlier test's expected value changed.** `test_demo_host.py::test_e2e_urls` (P-32) asserted the old `--grep-invert "@local|@ai-down|@storm|@control|@live"`; spec 6.2 item 1 changes that pattern, so the test now expects `…|@editor|@setup`. Nothing else of it changed. Done-check item 4 allows only additions; this one change is the direct consequence of item 1.
2. **`rerun()`'s wait in `deep-dives.spec.ts`.** Spec 6.5 item 1 says every wait for a re-run's result allows 180 s on the demo host, "60 s as now otherwise". Besides the two 60 s waits (the warning in SB-D03 step 3, the local model's result in step 4), the helper `rerun()` waits for the re-run to end (the button enabled again) with 90 s; with a local model answering in up to 180 s this wait would end the test first. It now allows 180 s on the demo host and keeps its 90 s locally.
3. **The `--ai-cut` checklist has no "no message" lines.** The checklist of a normal run ends with SB-TL-05's lines "no message in Teams channel / mailbox of {escalation team}". The `--ai-cut` run does not acknowledge the incident (spec 6.4 item 2), so the workflow's 600 s acknowledgement timer (`s-wait-ack`) escalates it after the run, and those lines could not be ticked; SB-TL-05 is not among the `--ai-cut` checks (spec 6.4 item 3). Its checklist holds the storm's and the report's incident messages only.
4. **The "AI unavailable" wait counts from step 5.** Spec 6.4 item 3 says "within 120 s after the incident opens". AR-I-22's incident header has no opening time, so the check `SB-T-09 AI unavailable` compares the investigation's `ai_status_changed_at` with the incident's `created` timeline entry (AR-I-30); the driver's wait for it ends 120 s after step 5 first saw the incident (no earlier than 120 s after the opening).
5. **`parse_arguments`' answer.** It still answers the 5-tuple `(mode, deliveries, acts, via, measured)` (as a tuple subclass with the attribute `ai_cut`), so P-27's to P-32's tests that compare it with plain tuples are unchanged; for `--ai-cut` without `--via control` it answers the refusal text, which `main` prints with exit 2. The driver's `USAGE` line is unchanged (`test_usage` asserts it); `--ai-cut` is described in the module's docstring and the README.
6. **`Session.put` in `storm_api.py`.** AR-I-61 is a `PUT`; the driver's session had only `get` and `post`.

## 4. Document feedback (CTX-Q-8)

1. **Spec 6.7 step 6, `series.py` without `--package`.** The step's command `python3 tests/acceptance/demo-host/series.py tests/acceptance/results/P-40-series-{time}.txt` uses the default `P-34` (spec 6.3 item 3) and would overwrite the committed `tests/acceptance/results/P-34-SB-T-02.json`. Run it as `python3 tests/acceptance/demo-host/series.py --package P-40 tests/acceptance/results/P-40-series-{time}.txt` (Section 8). Likewise step 6's `series.sh` command already passes `--package P-40`.
2. **Spec 6.4 item 3, `SB-S05 ticket` and `SB-S05 incident messages` with `--via control`.** Both are checks of `--deliveries fakes` only; `--via control` needs `--deliveries checklist`, so in every `--ai-cut` run they are listed under `not_run` (as in every control-panel run). SB-T-09's "still sends its ticket and messages" is then evidenced by the result file's `incidents.storm.ticket_key` (set only after Jira answered) and by the ticked checklist; nothing in the driver reads the real Jira issue in this run.
3. **Spec 6.6 item 2, "`null` budget check for SB-D03 and SB-D04".** The scene objects have no budget check field (`{id, start_s, duration_s, budget_s}`) and no criterion judges a scene's budget except SB-D02's; `budget_s` holds the listed 240 and 120 for SB-D03 and SB-D04 as for the others. If `budget_s` was meant to be `null` for those two, it is a one-line change.

## 5. Blocking questions

None.

## 6. Versions introduced (BP-R-08)

None (no new dependency).

## 7. Values recorded under `docs/`

None; spec Section 9 names only owner-run result files and the SL-CP-3 section.

## 8. Owner-run results

### In this session (done-check item 3, lab profile `test`)

RESULTS_PLACEHOLDER

### Owner-run steps (spec Section 6.7, open)

All of them run on the Mac and AWS; none ran here. In order, with the corrected `series.py` command of Section 4 item 1:

1. `release.yml` on `main` with the release name `p40-1`; on the Mac, on this branch, `deploy/images.sh --local`.
2. `deploy/deploy.sh demo p40-1`; `deploy/status.sh demo`; `tests/acceptance/demo-host/check.sh demo 2>&1 | tee tests/acceptance/results/P-40-aws.txt`.
3. `tests/acceptance/demo-host/secrets.sh demo`; Reset on the control panel.
4. `tests/acceptance/demo-host/e2e.sh demo`; `caffeinate -dims tests/acceptance/demo-host/e2e.sh demo control`; `tests/acceptance/demo-host/e2e.sh demo setup`; `caffeinate -dims tests/acceptance/demo-host/e2e.sh demo editor` (all `| tee -a tests/acceptance/results/P-40-demo-host.txt`).
5. `deploy/gpu.sh start` (refusals noted).
6. Day 1: `caffeinate -dims tests/acceptance/demo-host/series.sh demo --package P-40 --measured spikes/results/storm-timing-20261125T111259Z.json`; "Cut cloud AI: SL-F-4"; `caffeinate -dims tests/acceptance/demo-host/ai-cut.sh demo 2>&1 | tee tests/acceptance/results/P-40-ai-cut-1.txt` beside `tests/acceptance/demo-host/e2e.sh demo deep-dives 2>&1 | tee -a tests/acceptance/results/P-40-demo-host.txt`; "Clear all faults"; tick the five checklists; `python3 tests/acceptance/demo-host/series.py --package P-40 tests/acceptance/results/P-40-series-{time}.txt 2>&1 | tee -a tests/acceptance/results/P-40-demo-host.txt`.
7. Days 2 and 3: Reset; `caffeinate -dims tests/acceptance/demo-host/storm.sh demo --mode immediate --acts pages --with-playwright`; the cut, `ai-cut.sh` into `P-40-ai-cut-{2,3}.txt` beside `e2e.sh demo deep-dives`; "Clear all faults". Once, after a clear: `tests/acceptance/demo-host/storm.sh demo --mode immediate --ai-cut 2>&1 | tee -a tests/acceptance/results/P-40-demo-host.txt`; tick `storm-ai-cut-checklist-*.md`. `deploy/gpu.sh stop` each day.
8. Label `e2e` on the pull request; commit the results; a cloud session "Record the owner-run results of P-40" (or "Fix the failed owner-run results of P-40", spec 6.8).
9. SB-T-08 and SB-T-10: the two recorded rehearsals; `P-40-rehearsal-{n}.txt` with `python3 tests/acceptance/demo-host/rehearsal.py`, `P-40-deep-dives-1.txt` with `python3 tests/acceptance/demo-host/rehearsal.py --deep-dives`.
10. `tests/acceptance/demo-host/secrets.sh demo --remove`; commit; "Record the owner-run results of P-40".

## 9. Lines of production code (`tools/loc.sh origin/main HEAD`)

0 (S: at most 800). The package changes only `tests/`, `README.md`, `CLAUDE.md` and this report.

## 10. Gate command result

GATE_PLACEHOLDER

## 11. Follow-up items for later packages

None from the build. The owner-run steps, any fix round (spec 6.8) and the SL-CP-3 review follow.

## 12. SL-CP-3 review (`60-build-plan` Section 8.3)

### BP-CR-02 (build session)

TRACE_PLACEHOLDER

### BP-CR-05 (build session)

P-40 builds only the tooling of spec Section 6: the demo-host scripts and their tests under `tests/acceptance/demo-host/`, the storm driver's `--ai-cut` and its tests under `tests/acceptance/storm/`, and the waits of `tests/e2e/deep-dives.spec.ts`. It adds no screen element, operation, field, setting or behaviour to Vigil or to the control panel; `app/`, `web/`, `demo/` and `deploy/` are unchanged, as are the OpenAPI file and the database. It adds no item to list A or B of `01-scope-lock`.

### BP-CR-01, BP-CR-03, BP-CR-04, BP-CR-06, BP-CR-07

Written by the Claude project after the last recording session (spec Section 9).
