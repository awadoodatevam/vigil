# P-35 — Report: Workflow drafts, validation, versions and rollback

| Field | Value |
| --- | --- |
| Package | P-35 Workflow drafts, validation, versions and rollback (spec `docs/packages/P-35.md`) |
| Branch | `p-35-workflow-drafts-versions` |
| Pin date (BP-R-08) | 29 November 2026 |
| Built by | Claude Code, cloud session in the environment `vigil` (Temurin 25.0.4.1) |
| State | Built; the gate command passes (Section 10). Done-check item 3 in this session (lab profile `test`): `deploy/local.sh up`, `deploy/local.sh e2e`, `with-playwright.sh` and `deploy/local.sh down --volumes` all passed (Section 8). `tools/loc.sh` 1,919 (size M). No owner-run steps. Fix round 1 (Claude project review, 30 Nov 2026): M1, L1, L2 built; the gate passes again (Section 10). |

## 1. What was built

Fix round 1 (Claude project review, 30 Nov 2026): M1, L1, L2. M1: a draft save refuses a Condition branch label that is not a Key ("steps[i].parameters.branches[k].label: not a key"; uniqueness and `otherwise` stay with the validation; seed part 16's check unchanged). L1: `publishDraft` answers `NOT_FOUND` for a tenant without a workflow (its first transaction reads the workflow before the draft), as AR-I-43, AR-I-44 and AR-I-46 do. L2: `WorkflowPartCheck.outputs` adds a catalogue output only when it is not already listed, so a branch labelled `otherwise` gives one `condition_branch_connected` violation for 'otherwise'.

| Part | Requirement IDs |
| --- | --- |
| **Data** (spec 6.2): migration `workflows/V20261129120000__workflows_create_draft_tables.sql`: `workflows.workflow_draft` (actor columns `created_by_*`, `updated_by_*` as `workflow_version`'s; `revision >= 1`; `state` `open`/`published`; the check `(state = 'published') = (published_version_id IS NOT NULL)`; the unique index `(tenant_id, workflow_id) WHERE state = 'open'`; `SELECT, INSERT, UPDATE`) and `workflows.validation_result` (`SELECT, INSERT`). Both tables in `table-classes.csv` (stateful, immutable). | DM-E-46, DM-E46-R1, DM-E-48, AR-Q-06, AR-Q-08 |
| **Drafts** (spec 6.3, `WorkflowEditing`, `WorkflowRecords`): `WorkflowService.draft`, `openDraft` → `OpenedDraft{draft, created}`, `saveDraft` → the new revision; open and save need `edit_workflow` (`IdentityService.hasPermission`), lock the workflow row (`SELECT … FOR UPDATE`), open answers the open draft or inserts one from the active version (revision 1); save refuses no open draft or another revision (`CONFLICT`) and a content of a shape the editor cannot send (`BAD_REQUEST`, details `problems`), stores the stored form and the next revision; neither writes an audit event or publishes an event. | DM-SM-06, DM-E-46, DM-E46-R1, SL-WE-07, PM-M11-03, DM-V-05, DM-C-07, SL-A2-06 |
| **Shape check on save** (spec 6.3 items 4, 5): `WorkflowPartCheck.checkDraft`, the P-41 check with a draft mode (Section 3 item 1), which refuses a Condition branch label that is not a Key (fix round 1, M1); the stored form `{steps, connections}` in the order sent with exactly the fields of item 4, `null` parameters left out, a single `in`/`not_in` value as a list of one. | DM-V-05 |
| **Validation** (spec 6.4, `Validation`): a pure function of the stored content and `References` (every team and diagnostic definition with name and state, the current generation's component and service keys, the alert types, read in the publish's first transaction); the seven rules of DM-E48-R1 with the messages of DC-TX-07 in rule, step, output/parameter order (a step's outputs from `WorkflowPartCheck.outputs`, each named once, so a branch labelled `otherwise` and the catalogue's `otherwise` are one output; fix round 1, L2); every result stored as a `validation_result`. | DM-E-48, DM-E48-R1, DC-TX-07, SL-WE-08, PM-M11-04, DM-R-68 |
| **Change list** (spec 6.5 item 1, `ChangeList`): added, changed, removed lines in DC-A-14's order with DC-TX-08's details and the value texts of Section 6.5 item 1; `details` cut to 300 code points. | DC-TX-08, DC-A-14, DM-E-47, SL-WE-09 |
| **Publish and rollback** (spec 6.5 items 2 to 6): `publishDraft` (`publish_workflow`): transaction 1 reads the workflow (`NOT_FOUND` for a tenant without one; fix round 1, L1), then the open draft at the revision (`CONFLICT` otherwise), validates and stores the result; transaction 2 locks the workflow, re-reads the draft at the revision (`CONFLICT`), refuses violations (`INVALID` "The draft has {n} {problem or problems}. Fix them to publish.", details `violations`) or inserts the next version (`origin` `draft`, `origin_ref` the draft, change list against the active version), makes it active, marks the draft `published`, appends `configuration_changed` (subject `WorkflowVersion`, "Workflow version {n} published from a draft.", details `{area, before, after}` with name, active version id and number) and publishes `WorkflowVersionPublished`. `rollback` (`publish_workflow`): unknown number `NOT_FOUND`, the active version `CONFLICT`, otherwise version active + 1 with `origin` `rollback`, `origin_ref` the chosen version, its content, the change list, "Workflow version {k} published (rollback to version {m}).", the event; an open draft is not changed. `versions` newest first. | DM-E-47, DM-SM-06, PM-M11-05, PM-M11-06, SL-B-03, SL-A2-06, DM-C-07, DC-TX-10, AR-E-12, PM-EV-13 |
| **Display names** (spec 6.6, `StepCatalogue`): the step type, parameter, allowed value and Condition field display names of DC-TX-05, DC-TX-01 and DC-TX-06; `WorkflowService.stepTypeDisplays()` with the records `StepTypeDisplay`, `ParameterDisplay`, `ValueText`. | DC-TX-05 |
| **`vigil-identity`**: `IdentityService.teams(tenant)` (every team with `active`, by key). | AR-I-50 |
| **Public operations** (spec 6.7, `WorkflowController`, `WorkflowAnswers`, `vigil-api.yaml`): AR-I-40 `GET /api/v1/workflow`; AR-I-41 `GET /api/v1/workflow/step-types`; AR-I-42 `GET /api/v1/workflow/versions`; AR-I-43 `POST /api/v1/workflow/draft` (201 started, 200 open); AR-I-44 `PUT /api/v1/workflow/draft`; AR-I-45 `POST /api/v1/workflow/draft/publish`; AR-I-46 `POST /api/v1/workflow/versions/{number}/rollback`; AR-I-50 `GET /api/v1/reference/editor`; each with its permission (`@RequiresPermission`) and its schemas in the OpenAPI file. | AR-I-40, AR-I-41, AR-I-42, AR-I-43, AR-I-44, AR-I-45, AR-I-46, AR-I-50 |
| **Live topic** (`LiveProducers`): `WorkflowVersionPublished` → a notice on the topic `workflow` with the version id, for active tenants. | AR-I-04, AR-E-12, PM-EV-13 |
| **Module rules**: `vigil.workflows` may use `servicemap :: api` and `intake :: api` (`package-info.java`, `ModuleStructureTest`'s row). | AR-Q-01 |
| **README** "Module code": the `vigil-workflows` interfaces, `WorkflowVersionPublished`, `IdentityService.teams` and the `vigil-api` operations with "P-35 (built)"; the test support. | BP-DC-06 |

Checked by review (spec part 4): **DD-F-06** — `06-workflow.yaml`'s `s-approve-2` has `position: {x: 2090, y: 300}` (CTX-D-101 (12)) in the branch's first commit; the data checks pass (gate step 5).

## 2. Tests added

| Test | IDs |
| --- | --- |
| `vigil.workflows.ValidationTest` (new, 11): the demo versions 1 and 2 valid; one method per rule (`one_trigger` none and two; `reachable_from_trigger`; `no_unconnected_step`; `condition_branch_connected` on a branch and on `otherwise`, and for a branch labelled `otherwise` exactly one violation for 'otherwise' (fix round 1, L2); `action_guarded` without an Approval and with an output that ends, and with a loop back; `cycle_has_wait` without and with a Wait step); every `parameter_valid` text; the order; "SL-WE-08 each violation names the step it concerns, and the Condition output". | DM-E48-R1, DC-TX-07, SL-WE-08 |
| `vigil.workflows.ChangeListTest` (new, 5): DC-A-14's order (version 1 → 2, 2 → 1, added and removed); every part in order and every value form; a position alone; the cut to 300; "DC-A-14 a step added at the end of steps is listed before the changed steps". | DC-TX-08, DM-E-47, DC-A-14 |
| `vigil.workflows.StepCatalogueTest` (adds 1): the display names of step types, parameters, allowed values and Condition fields. | DC-TX-05 |
| `vigil.workflows.DraftIT` (new, 7, demo bundle): the seven tests of spec Section 7; "DM-V-05 a save refuses content the editor cannot send" also covers a branch label that is not a Key ("Critical service!", fix round 1, M1). | DM-SM-06, DM-E46-R1, SL-WE-07, DM-E-46, DM-V-05, DM-C-07, PM-M11-03 |
| `vigil.workflows.PublishIT` (new, 12, demo bundle): the nine tests of spec Section 7 and three named by the IDs `tools/trace.py --check` needs (Section 3 item 14) — "SL-WE-09 the version history holds who published each version, when, and its changes", "DM-E-48 every validation the service runs is stored with its draft revision", "PM-EV-13 every published version, from a draft or a rollback, is announced"; among them DD-K-07 (version 2 from `draft_changes_for_version_2` of `06-workflow.yaml` with exactly the three lines), the audit event, one publication, the 422 with "The draft has 2 problems. Fix them to publish.", a save between the validation and the publish (409), rollback 2 → 1 as version 3, the refusals, an open draft through a rollback, the permission. | DD-K-07, DM-E-47, SL-WE-09, SL-B-03, PM-M11-04, PM-M11-05, PM-M11-06, DC-TX-10, DM-C-07, AR-E-12, PM-EV-13, DM-R-68, DM-SM-06, SL-A2-06 |
| `vigil.workflows.WorkflowRunIT` (adds 1): "SL-A2-06 an incident created after the publish runs version 2": the run's version is version 2 and its path is `s-trigger` … `s-similar`, `s-approve`, `s-approve-2`, `s-action`, `s-recover`, `s-resolve`. | SL-A2-06 |
| `vigil.api.WorkflowApiIT` (new, 10, demo bundle, `admin`, `presenter`, `noc-l1`): the ten tests of spec Section 7; "AR-I-46 rollback answers, 404 and 409" also sends AR-I-43 to AR-I-46 on a tenant without a workflow (a `TestTenants` tenant with a user holding `edit_workflow` and `publish_workflow`): each 404 `not_found` (fix round 1, L1). | AR-I-40 to AR-I-46, AR-I-50, AR-I-07, AR-I-04 |
| `vigil.api.ContractIT` (new scenarios in its existing methods): every response of the eight operations on the demo tenant of the contract test. | AR-I-08 |
| `vigil.api.LiveProducersIT` (a new row in its existing tests): `WorkflowVersionPublished` → `workflow {version id}` within 1 s, and delivered twice. | AR-I-04, AR-Q-05 |
| `vigil.identity.IdentityIT` (adds 1): "AR-I-50 teams lists every team of the tenant with its state". | AR-I-50 |
| `ModuleStructureTest` (the `workflows` row), `PrivilegeIT` and `TenantColumnIT` (the two tables through `table-classes.csv`). | AR-Q-01, AR-Q-06, AR-Q-08 |

Test support: `DemoWorkflowFixture` (vigil-app with tenants seeded from the demo bundle), `DemoContents` (versions 1 and 2 of `06-workflow.yaml`, Durations without `_s`), `TestContent` (small contents and the demo references), `WorkflowFixture.create` with users.

## 3. Deviations from the spec and readings

1. **Shape check** (spec 6.3 item 4, Section 11 row 2): reused, not copied: `WorkflowPartCheck` gained a draft mode (`checkDraft`), so the texts and their order are the P-41 check's (unknown parameter names before the values, as for seed part 16). Draft texts (complete list): `content: not an object`; `steps: not a list`; `connections: not a list`; `steps[i]: not an object`; `steps[i].step_id: not a key` / `used more than once`; `steps[i].type: not a step type`; `steps[i].label: must be 1 to 60 characters`; `steps[i].position: x and y must be integers`; `steps[i].parameters: not an object`; `steps[i].parameters.{name}: not a parameter of {type}`; `…{name}: one of {values}` (Enum); `…{name}: not a list`, `…{name}[k]: one of {values}` / `not a key` / `used more than once` (lists); `…{name}: not an integer` (Duration); `…branches: not a list`, `…branches[k]: not an object`, `…branches[k].label: not a key` (fix round 1, M1; was "not a text"), `…branches[k].comparisons: not a list`, `…comparisons[m]: not an object`, `….field: not a condition field`, `….operator: not an operator of {field}`, `….value: one value` / `not a text` / `not an integer` / `true or false`; `connections[j]: not an object`, `….from_step_id: not a step`, `….to_step_id: not a step`, `….from_output: not an output of {step_id}`, `connections[j]: a second connection from {step_id} {output}`. The seed check's texts and behaviour are unchanged (`WorkflowImportIT`, `SeedImportIT` pass unchanged). This replaced a first, separate check class to keep `tools/loc.sh` under 2,000 (Section 9).
2. **`ContractIT`** (spec Section 7 "unchanged; covers the new operations"): its `answersMatchTheFile` test needs a scenario for every response of the file, so the new operations got scenarios in its existing methods (no new test method), as P-43 did; they run on the contract test's demo-bundle tenant (host `hooks.test`) as `admin`, `presenter` (403 for the writes) and `noc-l1` (403 for the reads).
3. **AR-Q-05 of the new listener** (spec 6.5 item 6, Section 7 `DoubleDeliveryIT`): `DoubleDeliveryIT` holds only the helper's own tests; the live producers' double delivery is `LiveProducersIT`'s "AR-Q-05 each producer delivered twice …", which gained the `WorkflowVersionPublished` row.
4. **`WorkflowService`'s records** (spec 6.3 item 1 "with the records they answer"): `WorkflowDraftView`, `DraftState`, `OpenedDraft`; the display names through a new read `stepTypeDisplays()` (records `StepTypeDisplay`, `ParameterDisplay`, `ValueText`) rather than new components of `StepTypeDefinition`/`StepParameter`, so `StepCatalogueTest`'s P-41 tables stay unchanged. `Workflows` keeps its one-argument constructor beside the injected one for the same reason (`new Workflows(null)` in that test).
5. **A missing comparison value** (spec 6.4 item 7): the problem "'{value}' is not a valid value for {field}" has no value to name; the text uses DC-TX-00's word for an empty list: "'none' is not a valid value for Owner team" (Section 4 item 1).
6. **A branch without comparisons** (DM-V-04 "at least 1", the DC-TX-05 default branch has none): "Branches: at least one is needed", once per such branch.
7. **`action_guarded` (b)**: "a step it already passed" is read as the Action step itself, a step from which the Action step can be reached, or a step already on the path from the Action step (a loop after it); reaching a Recovery check step ends the search on that path.
8. **`cycle_has_wait`**: a step is reported when a path of non-Wait steps leads from it back to itself (every step of such a cycle).
9. **AR-I-50's order** ("each by name"): teams, diagnostics, services, components and alert types are ordered by name (alert types by display name) in code point order, ties by key; the levels in level order, their teams by name.
10. **404 and 400 of the operations**: AR-I-42 and AR-I-43 to AR-I-46 also answer 404 `not_found` for a tenant without a workflow (as AR-I-40); AR-I-45 since fix round 1 (L1), its first transaction reading the workflow before the draft (it answered 409 before), proved with AR-I-43, AR-I-44 and AR-I-46 in `WorkflowApiIT`; a rollback path number that is not a whole number of at least 1 is 404 `not_found`; a body that is not an object with an integer `revision` of at least 1 (AR-I-44, AR-I-45) or without `content` (AR-I-44) is 400 `bad_request`; other body members are ignored.
11. **Change list**: Set parameters (`eligible_teams`, `named_teams`, `recipients`) are compared as sets, so a new order alone is not a change; when a step's type changes, the parameters of the new type, then those only of the old type, are compared.
12. **Publish** leaves the draft's `updated_by` as the last saver and sets its `updated_at`.
13. **`WorkflowRunIT`**: tenant A gets a user `admin` with `edit_workflow` and `publish_workflow` (`WorkflowFixture.create` with users), and the new test imports the demo diagnostic definitions (part 12) into it first, because the validation refuses version 2 without active diagnostics (`s-diagnose`).
14. **Tests added beyond spec Section 7's list**: `tools/trace.py --check` needs a test name starting with each part-4 ID of proof `test`; SL-WE-08, SL-WE-09, DM-E-48, DC-A-14 and PM-EV-13 had their proof only inside tests named by other IDs, so five small tests named by them were added (Section 2).

## 4. Document feedback (CTX-Q-8)

1. `40-demo-cut` DC-TX-07 / spec 6.4 item 7: "'{value}' is not a valid value for {field display name}" is also the text for "a missing value", where there is no value to name. Built as "'none' …" (Section 3 item 5); a document text for it may be wanted.
2. Spec Section 7: `ContractIT` "unchanged" cannot hold with "covers the new operations" (its file coverage needs scenarios); `DoubleDeliveryIT` has no listener table (Section 3 items 2, 3).

## 5. Blocking questions

None.

## 6. Versions introduced (BP-R-08, pin date 29 November 2026)

None (no new dependency).

## 7. Values recorded under `docs/`

None (spec Section 9).

## 8. Owner-run results

None (no owner-run steps). Done-check item 3, run in this session:

- `deploy/local.sh up --profile test`: exit 0 ("Tenant … is ready at demo.vigil.test.").
- `deploy/local.sh e2e`: **54 passed** (34.9 s), exit 0.
- `VIGIL_STORM_RESULTS=$HOME/storm-results tests/acceptance/storm/with-playwright.sh` (mode `immediate`): exit 0; the storm driver passed 33 of 33 checks (result file `storm-immediate-20261129T195003Z.json`), "AR-Q-07 passed: no secret of the installation in the log of this run.", and the 33 `@storm` Playwright tests passed (3.3 min): the storm still runs on version 1.
- `deploy/local.sh down --volumes`: exit 0.

## 9. Lines of production code (`tools/loc.sh origin/main HEAD`)

**1,919** after fix round 1 (1,911 before it; size M, at most 2,000; BP-R-05). The spec estimated about 1,300; the larger parts are the validation (about 300), the editing service (about 320), the controller and its answers (about 370), the change list (about 220) and the records (about 160). A first version with a separate shape check class counted 2,492; the shape check now reuses `WorkflowPartCheck` (Section 3 item 1).

## 10. Gate command result

Fix round 1: `tools/check-all.sh` (no arguments, cloud session, 29 Nov 2026 (UTC), on the fix round's code): **exit 0, "all checks passed"**. Step (2): Java unit tests 214, integration tests 814, `demo/control` 13 and 37, Vitest 226, all passed; step (3): ruff clean, pytest 620 passed, 1 skipped, 6 deselected (the lab tests ran); step (4) shellcheck clean; step (5) 49 data checks, 0 failed; steps (6) and (7) passed.

Before the fix round: `tools/check-all.sh` (no arguments, cloud session, 29 Nov 2026, on the branch's last code commit): **exit 0, "all checks passed"**. Step (2): Java unit tests 214, integration tests 814, `demo/control` 13 and 37, Vitest 226 in 58 files, all passed; step (3): ruff clean, pytest 620 passed, 1 skipped, 6 deselected (the lab tests ran: the branch changes `docs/31-demo-data/`); step (4) shellcheck clean; step (5) 49 data checks, 0 failed; steps (6) and (7) passed.

## 11. Follow-up items for later packages

- P-36: the validation before a test replay can use `WorkflowEditing`'s references and `Validation.of` and store a `validation_result`; a failed replay's reason "The draft has {n} {problem or problems}." (DC-A-15).
- P-37: the editor reads AR-I-40 to AR-I-46 and AR-I-50 and the topic `workflow`; the DC-TX-05 defaults, card summaries and notes; the editor assigns step ids never used in the workflow (DM-V-05, CTX-D-101 (3)).

## 12. Pull request

Opened with the GitHub tool after the gate passed: title "P-35: Workflow drafts, validation, versions and rollback", base `main`, head `p-35-workflow-drafts-versions`.
