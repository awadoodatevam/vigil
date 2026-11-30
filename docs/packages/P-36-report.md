# P-36 — Report: Test replay

| Field | Value |
| --- | --- |
| Package | P-36 Test replay (spec `docs/packages/P-36.md`) |
| Branch | `p-36-test-replay` |
| Pin date (BP-R-08) | 30 November 2026 |
| Built by | Claude Code, cloud session in the environment `vigil` (Temurin 25.0.4.1) |
| State | Built; the gate command passes (Section 10). Done-check item 3 in this session (lab profile `test`): `deploy/local.sh up`, `deploy/local.sh e2e`, `with-playwright.sh` and `deploy/local.sh down --volumes` all passed (Section 8). `tools/loc.sh` 1,977 (size M). No owner-run steps. |

## 1. What was built

| Part | Requirement IDs |
| --- | --- |
| **Data** (spec 6.2): migration `engine/V20261130100000__engine_add_test_mode_fields.sql`: `engine.workflow_run.routing_result jsonb` with the check `mode = 'test' OR routing_result IS NULL` (Section 3 item 15), `engine.step_execution.simulated_at timestamptz` (BP-A-36). Migration `workflows/V20261130100100__workflows_create_test_replay_result.sql`: `workflows.test_replay_result` with the columns of spec 6.2 item 2, the checks (version exactly for `version`; draft and revision exactly for `draft`; failure reason exactly when `failed`; `finished_at` exactly when not `running`; the actor columns as `workflow_draft`'s), an index `(tenant_id, source_incident_id)`, `SELECT, INSERT, UPDATE`. The table joins `table-classes.csv` (stateful). | DM-E-49, DM-E-50, DM-E-51, AR-Q-06, AR-Q-08 |
| **Test-mode start** (spec 6.3 item 1, `Engine.startTestRun`): from vigil-workflows only, in the caller's transaction; a run `mode = test` with the test replay id, the version or the draft and its revision, its own content, `routing_result`, `simulated_now` = the source incident's `stable_at`; the Trigger step completed at once with `simulated_at` = the clock start; `RunStarted` (mode `test`, the test replay id); the hand-off after the commit. `StepExecutionView.simulatedAt`. | PM-M11-08, DM-E-50, DM-E-51, AR-E-10 |
| **Test-mode steps on the run executors** (spec 6.3 item 2, `RunSteps`, `TestRuns`): part (1) as for live runs (no incident check in test mode), with `simulated_at` = the run's `simulated_now` on each new step execution; part (2) asks no step handler (no start, evaluate, cancel, reconcile, proposal or approver request) and computes the step in `TestModeSteps`; part (3) stores the named output, `test_note`, `step_state`, `result_ref`, `refusal_reason` and the run's `simulated_now` = the step's end. No test-mode step waits; no durable timer. The retries and restart procedure are those of live runs. | PM-M12-09, DM-R-48, DM-C-09, AR-E-10 |
| **Step limit** (spec 6.3 item 3): a test-mode run whose 1,000th step execution completed and would start another ends `failed` with `step_limit_reached`. | DM-R-47 |
| **Test-mode steps** (spec 6.3 item 4, `TestModeSteps`): every step type of DM-R-49 with the reads of DM-R-48 (incident; `latestSearchResult`; `escalationPolicy`; `registeredAction` active; `target`; `teams`) and the engine's own records; stored results of the source incident's first live run (same type, for an AI task the same `task`), each used once, in order, kept in `step_state`; the simulated proposal decided at the first Approval step execution (DM-R-29's conditions and order) and kept in its `step_state`; the Action guard of DM-R-31 (`ActionGuard.refusalFor`) with the simulated proposal and approvals and, as the last execution, the latest Action step execution it did not refuse; the simulated escalation level in each Escalation step execution's `step_state`; Condition on the incident with the dry-run severity, owner and informed teams, the simulated acknowledgement and level; every note of DC-TX-09 (team names in team key order, durations "{n} s" with commas, "+{m}:{ss}" from the clock start rounded down, cut to 300). | DM-R-46, DM-R-47, DM-R-48, DM-R-49, DC-TX-09 |
| **Events** (spec 6.3 item 5): `RunStarted`, `StepChanged`, `RunFinished` of test-mode runs with mode `test` and the test replay id. | AR-E-10, DM-R-59 |
| **Test replays** (spec 6.4, `TestReplays`, `TestReplayRecords`, `TestReplayListener`): `WorkflowService.testReplayCandidates`, `startTestReplay`, `testReplay` with the records `TestReplayCandidate`, `TestReplayView`, `TestReplayStep`, `TestReplaySubject`, `TestReplayState`. Candidates: `open`, `resolved`, `closed` with a live run, newest first. Start (`run_test_replay`, checked again with `IdentityService.hasPermission`), in one transaction that locks the workflow row: the subject (unknown version `NOT_FOUND`, no open draft at the revision `CONFLICT`), the incident (`NOT_FOUND`), the validation of a draft (`Validation.of` with `WorkflowEditing`'s references, stored as a `validation_result`; violations → `failed` "The draft has {n} {problem or problems}."), a `forming` or `merged` incident, an incident without a live run (`failed` with the texts of DC-TX-11), otherwise the routing dry run (`TEST_REPLAY`), the result `running` with its evaluation, the test run and `test_run_id`. A result created `failed` finishes at its start and publishes `TestReplayFinished`. End: the `RunFinished` listener of test-mode runs (active tenants) ends the `running` result with its path (the completed step executions in order), `completed`, or `failed` with "The test run failed: {end detail}." or "The test run stopped after 1,000 steps.", and publishes `TestReplayFinished`; a result no longer `running` is left as it is. No audit event. | PM-M11-08, PM-M11-04, DM-E-49, DM-E49-R2, DM-SM-16, DM-R-68, DC-TX-11, DC-A-15, DM-C-09, AR-E-15, AR-Q-05, SL-A2-06 |
| **Public operations** (spec 6.5, `TestReplayController`, `vigil-api.yaml`): AR-I-47 `GET /api/v1/test-replays/candidates` (`run_test_replay`); AR-I-48 `POST /api/v1/test-replays` (`run_test_replay`; 201 `{test_replay_id}` for running and failed results, 400, 404, 409); AR-I-49 `GET /api/v1/test-replays/{test_replay_id}` (`view`; the result with `incident_number`, the subject's number, `routing` with the rules revision, severity and team names, and path lines with position, label, display names, `simulated_at`, `offset_s` and note); each with its schemas. | AR-I-47, AR-I-48, AR-I-49 |
| **Live topic** (spec 6.5 item 4, `LiveProducers`): test-mode run events → one notice on `test-replay:{test replay id}` only; `TestReplayFinished` → one notice on `test-replay:{id}`; active tenants only. | AR-I-04, DM-R-59 |
| **Tests stay apart**: the reads of runs (workspace, list, dashboard, stages) keep filtering by mode; a replay writes no audit event and changes no live record. | DC-U-14, DM-C-09 |
| **README** "Module code": `EngineService.startTestRun`, the `vigil-workflows` test replay interfaces, `TestReplayFinished` and the `vigil-api` operations with "P-36 (built)"; the test support. | BP-DC-06 |

## 2. Tests added

| Test | IDs |
| --- | --- |
| `vigil.engine.TestModeStepsTest` (new, 4): "DM-R-49 each step type's output in test mode" (every case of spec 6.3 item 4 with and without stored results, every no-proposal case of DM-R-29, the guard's refusals); "DC-TX-09 every test replay note" (each row once, with the demo Notification note); "DM-R-47 the simulated clock moves by stored durations, timers and waits only, never backwards"; "DM-R-46 Condition reads the dry-run result, the simulated acknowledgement and level". | DM-R-49, DC-TX-09, DM-R-47, DM-R-46 |
| `vigil.engine.TestRunIT` (new, 6, `EngineFixture` with `TestHandlers`): the six tests of spec Section 7, among them the loop through a Wait step that ends `failed` with `step_limit_reached` after exactly 1,000 step executions. | DM-R-48, PM-M12-09, DM-E-50, DM-E-51, AR-E-10, DM-R-47 |
| `vigil.workflows.TestReplayIT` (new, 12, demo bundle): the twelve tests of spec Section 7; the SL-A2-06 test checks the storm incident (P1, `db-ops`, acknowledged 200 s after `s-wait-ack` started), the dry run after `routing_change_for_sl_a2_06` (P1, `db-ops`, informed `customer-care`, `vas-service-owners`, rules revision 2), the path `s-trigger` … `s-resolve` with `s-approve-2`, the demo Notification note, "Simulated escalation to level 1: NOC Shift Lead (not acknowledged within 120 s). Acknowledged at +3:20.", both approval notes, `s-action` `succeeded`, `completed`, and no handler call or audit event; DC-TX-11 has all five texts (the step-limit replay of a valid looping draft included). | SL-A2-06, PM-M11-08, PM-M11-04, DM-E49-R2, DM-R-68, DC-TX-11, DC-A-15, DM-SM-16, DM-E-49, DM-C-09, AR-E-15, AR-Q-05 |
| `vigil.api.TestReplayApiIT` (new, 7, demo bundle, `admin`, `presenter`, `noc-l1`): the seven tests of spec Section 7. | AR-I-47, AR-I-48, AR-I-49, AR-I-07, AR-I-04, DM-R-59, DC-U-14 |
| `vigil.api.ContractIT` (new scenarios called from its existing `scenarios()`): every response of the three operations on the contract test's demo tenant. | AR-I-08 |
| `vigil.api.LiveProducersIT` (changed test-mode part): the three test-mode events give `test-replay:{id}` notices and nothing on the live topics; a `TestReplayFinished` row; both in "AR-Q-05 each producer delivered twice …". | AR-I-04, AR-Q-05 |
| `PrivilegeIT`, `TenantColumnIT` (the new table through `table-classes.csv`). | AR-Q-06, AR-Q-08 |

Test support: `DemoWorkflowFixture(host, beans…)` (extra bean classes); `ReplayFixture` (a demo-bundle tenant on a `MutableClock` with `TestHandlers`; the storm incident created as vigil-correlation creates one, its first live run on version 1, the acknowledgement 200 s after `s-wait-ack` started, the similarity search of PI-1001's values; forming, merged and never-run incidents; the routing change; drafts; replays).

## 3. Deviations from the spec and readings

1. **`StepExecutionView.simulatedAt`** (spec 6.3 item 1): added as the record's last component; the record keeps a constructor with the earlier 18 components (`simulatedAt` `null`), so `ActionGuardTest` stays unchanged (done-check item 4).
2. **The Action guard in test mode** (spec 6.3 item 4 "Action"): `ActionGuard` gained `refusalFor`, the same four conditions in the same order with the third one ("the latest approval is for this run's proposal") given as a predicate; the live `refusal` delegates to it with the request's proposal, so live behaviour and texts are unchanged; test mode passes "every simulated approval approves the simulated proposal". A refused test-mode Action step also stores `refusal_reason`, as a live one does (DM-E-51).
3. **`step_state` in test mode**: only the first Approval step execution keeps `{"simulated_proposal": …}`; later ones have none. A step without a stored result has no `step_state`.
4. **Escalation readings**: `escalate_now` without any escalation level (no policy) leaves by `next` with no note and level unchanged; a `wait_for_acknowledgement` step that escalated through every remaining level ends at the last timer with its sentences.
5. **Wait, event mode, acknowledged before the step**: the note is "Acknowledged at +{m}:{ss}." with the acknowledgement's own offset, and the step ends at its start (the clock never moves backwards).
6. **Notification without any team**: "Simulated: would notify none." (DC-TX-00, an empty list is "none").
7. **`startTestRun` arguments**: exactly one of version and draft (with its revision) is required (`IllegalArgumentException` otherwise); the source incident needs a `stable_at`.
8. **A test run ending neither `finished` nor `step_limit_reached`**: "The test run failed: {end detail}."; the end reason's key stands in when `end_detail` is empty (not reachable today: only `step_failed_repeatedly` has this path, and test runs are never cancelled). The step limit leaves `end_detail` empty.
9. **Candidates order** ("newest first (`created_at`, then number)"): `created_at` descending, then number descending.
10. **AR-I-48 body**: a missing body is 400 like a body that is not an object; other fields are ignored; the number field that does not belong to the kind is not read (`{subject_kind: version, draft_revision: 1}` is 400 for the missing `version_number`). The request schema in the OpenAPI file allows extra properties for that reason.
11. **AR-I-49 display texts**: `named_output_display_text` is the catalogue's output display text, a Condition branch output its label ("otherwise" for `otherwise`); `offset_s` is rounded down; a path line's `note` is `null` for a step without one; `routing` is `null` for a result without an evaluation (a result created `failed`).
12. **`ContractIT`**: the scenarios are in a new helper `testReplayScenarios()` called from the existing `scenarios()` (no new test method), as P-35's `workflowScenarios()`. The 201 scenario replays a `forming` incident created on the contract test's demo tenant (a result created `failed`); the 409 scenario names draft revision 99 (there is no open draft after P-35's publish scenarios).
13. **`TestReplayIT` data** (spec Section 7): the storm incident is created through `IncidentService` as vigil-correlation creates one (as `InvestigationFixture` does), with hypothesis `srv-db-01` and the affected services of `srv-db-01` and `db-subscriber`, so routing gives P1, `db-ops`, informed `vas-service-owners`. The acknowledgement of DM-E35-R1 needs a notified team, so the fixture's Notification test handler records `noc-l1` notified during the live run. The similarity match is made with `KnowledgeService.search` on PI-1001's alert types, services and component, the search `ActionsFixture.match` makes (see Section 4 item 1). "DM-R-68 … never-run incidents": an incident created, opened and resolved in one transaction, so `WorkflowsIncidentListener` finds it no longer startable. DC-TX-11's fourth text: a replay started in a test transaction in which the test sets its run `failed` (`step_failed_repeatedly`) and publishes `RunFinished`, as the spec says.
14. **Surefire excludes `*IT`** (`app/pom.xml`): Surefire's default include pattern `**/Test*.java` also matched the spec's class names `TestRunIT`, `TestReplayIT` and `TestReplayApiIT`, so the unit test phase ran them without Failsafe's `-Djdk.httpclient.allowRestrictedHeaders=host` (the first gate run failed on `TestReplayApiIT` there: "restricted header name: Host"). The Surefire plugin now excludes `**/*IT.java` (and inner classes, its default exclude) so every `*IT` runs only under Failsafe (BP-R-10); no version changes. No earlier test class matched both patterns.
15. **The `routing_result` check** (spec 6.2 item 1 "set exactly for `mode = 'test'`, a check"): the check is `mode = 'test' OR routing_result IS NULL` (only test-mode runs have one); `startTestRun` always sets it (`TestRunIT` "DM-E-50 …"). The check "exactly" refused the test-mode rows that the earlier tests `EngineReadsIT` and `WorkspaceIT` insert directly without one, and done-check item 4 requires them to pass unchanged (Section 4 item 2).
16. **Size**: `tools/loc.sh` is 1,977 (estimate about 1,200): `TestModeSteps` (about 490 lines: every step type, the notes, the copy of the incident for Condition) and `TestReplays` with its records and the controller came out larger than estimated. Repeated constructor calls were compacted to stay within size M; no behaviour was left out.

## 4. Document feedback (CTX-Q-8)

1. Spec Section 7 names `ActionsFixture` for the similarity match of the demo-bundle tenant of `TestReplayIT`; `ActionsFixture` creates its own tenant (`NotificationsFixture`), so it cannot be used on a demo-bundle tenant. The test makes the same search (`KnowledgeService.search` with PI-1001's values) on the demo tenant. Wording only; no document change needed.
2. Spec 6.2 item 1 asks for `routing_result` "set exactly for `mode = 'test'`, a check", and done-check item 4 for every earlier test unchanged; `EngineReadsIT` and `WorkspaceIT` (P-17, P-29) insert test-mode runs without a routing result, so the two cannot both hold. Built: the check "only test-mode runs have one" (Section 3 item 15). If the stricter check is wanted, a later package changes those two tests and adds a migration.

## 5. Blocking questions

None.

## 6. Versions introduced (BP-R-08, pin date 30 November 2026)

None (no new dependency).

## 7. Values recorded under `docs/`

None (spec Section 9).

## 8. Owner-run results

None (no owner-run steps). Done-check item 3, run in this session:

- `deploy/local.sh up --profile test`: exit 0 ("Tenant … is ready at demo.vigil.test.").
- `deploy/local.sh e2e`: **54 passed** (21.2 s), exit 0.
- `VIGIL_STORM_RESULTS=$HOME/storm-results tests/acceptance/storm/with-playwright.sh` (mode `immediate`): exit 0; the storm driver passed 33 of 33 checks (result file `storm-immediate-20261130T045508Z.json`), "AR-Q-07 passed: no secret of the installation in the log of this run.", and the 33 `@storm` Playwright tests passed (3.3 min): live runs are unchanged.
- `deploy/local.sh down --volumes`: exit 0.

## 9. Lines of production code (`tools/loc.sh origin/main HEAD`)

1,977 (size M: at most 2,000, BP-R-05). By file: `TestModeSteps` about 490, `TestReplays` about 370, `TestReplayController` 238, `TestReplayRecords` 205, `TestRuns` 141, `Engine` 108, the rest (records, events, `EngineRecords`, `RunSteps`, `ActionGuard`, `LiveProducers`, `StepExecutionView`) under 100 each. Migrations, the OpenAPI file and tests are not counted.

## 10. Gate command result

`CLAUDE_CODE_REMOTE=true tools/check-all.sh`: **all checks passed**, exit 0 (commit `a0ee3ea` plus this report). Step (2) `./mvnw -B verify` BUILD SUCCESS in 23:41 min: Surefire 218 tests, Failsafe 839 tests, 0 failures, 0 errors (with the web build and its tests); step (3) ruff clean, pytest 584 passed, 1 skipped, 42 deselected (the lab tests are skipped: no change to the lab, BP-R-12 step (3)); steps (4) to (7) passed (shellcheck, data checks, compose validation, traceability).

Earlier runs in this session: the first gate run failed in Surefire on `TestReplayApiIT` (Section 3 item 14); the second failed in Failsafe on `EngineReadsIT` (2) and `WorkspaceIT` (1) because of the stricter `routing_result` check (Section 3 item 15). Both were fixed before the passing run.

## 11. Follow-up items for later packages

1. P-37: the test replay dialog and panel of DC-S06-13 on AR-I-47 to AR-I-49 and the topic `test-replay:{id}` (the screen re-reads the result on each notice); the "Test" labels of DM-E49-R1; the panel's own texts (heading, states, routing line, footer); "+{m}:{ss}" from `offset_s`.
2. Later (DC-L-04): test replay history and the test path on the canvas; no list or delete operation exists.
3. A replay of the step limit takes about 10 s to 15 s in the cloud session (1,000 step executions, each with its `StepChanged` events).
