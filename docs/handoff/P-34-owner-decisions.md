# P-34 — Owner decisions for the SL-CP-2 review

| Field | Value |
| --- | --- |
| Package | P-34 Primary demo hardening (spec `docs/packages/P-34.md`, report `docs/packages/P-34-report.md`) |
| Date | 29 November 2026 |
| Decided by | Abdul Wadood (owner, CTX-C-01) |
| Recorded by | Claude Code, build session on the branch `p-34-primary-demo-hardening`, at the owner's request of 29 November 2026 |
| Used by | The P-34 report's SL-CP-2 review (Section 13): BP-CR-06, and how BP-CR-08 and SB-T-08 are recorded |

## Decisions (complete list)

| ID | Decision | Basis |
| --- | --- | --- |
| P34-OD-1 | **SL-C-01 (WhatsApp messaging) is not considered at SL-CP-2.** WhatsApp stays outside the scope. SL-CR-02 is not invoked, so nothing enters or leaves list A. | `01-scope-lock` SL-C-01 (may be added only at SL-CP-2, under SL-CR-02); SL-CR-03; `60-build-plan` BP-CR-06; P-34 spec Section 10 item 10 |
| P34-OD-2 | **No other change request was collected in Phase D (P-33, P-34).** BP-CR-06 records P34-OD-1 only. | SL-CR-03; BP-CR-06; the P-33 report and CTX-D-098 record no change request |
| P34-OD-3 | **The SL-CP-2 review is written now, from the results that exist, by the build session**, in place of the Claude project (P-34 spec Section 9). BP-CR-08 (the backup video of the primary demo) and SB-T-08 (two rehearsals with the senior manager) stay **open** until the rehearsal files and `P-34-backup-video.txt` are committed. **SL-CP-2 is not reached** until both pass. The review is then completed in a session "Record the owner-run results of P-34". | P-34 spec Sections 6.7, 6.8 steps 9 and 10, 8 item 5, 9; `60-build-plan` Section 8.3 |

## Notes

- `CLAUDE.md` lets a build session change, under `docs/`, only its package report and the values its spec names under "Recorded by this package". This file is outside both; it was written because the owner asked for it on 29 November 2026. No round document (`docs/00-` to `docs/60-`) or spec is changed by these decisions. A decision log entry in `docs/00-context.md` (CTX-D-…) for them is left to the Claude project.
