# HANDOFF — casehub-ops

## Last Session

Completed #261 (M/Med) and #262 (S/Low) — rollback idempotency verification.

**#261 — Rollback idempotency suite:** 42 exhaustive tests across 4 domains verifying every goal's deprovision is safe to call twice and on absent resources. One test class per domain module reusing existing stub infrastructure. No provisioner bugs found — all 21 goals pass both dimensions.

**#262 — UC09/UC10 rollback extensions:** Extended `MonitoringEscalationDimension` and `ComplianceEscalationDimension` with rollback step assertions. Added `casehub-ops-compliance` dependency to topology-tests. Verified audit-logging asymmetry (deactivate only, no data deletion).

**Decisions:** `AlwaysAutoApproveEvaluator` isolates idempotency from approval flow in deployment tests. Container tests clear `RecordingPodmanClient.existingContainers` between deprovision calls to simulate state transition.

## Branch State

- `issue-261-rollback-idempotency` — done, stacked from main
- `issue-262-uc09-uc10-rollback` — done, stacked on #261

Both items done on their branches, waiting for `work end` to land.

## Immediate Next Step

#263 — Level credential change topology (M/Med). Phase 3 E2E topology level, blocked by desiredstate#286 (stop swallowing rollback failures). Check desiredstate#286 status before starting.

## References

- `docs/specs/issue-261-rollback-idempotency/2026-12-08-rollback-idempotency-verification-design.md` — #261 design spec
- `docs/blog/2026-12-08-mdp01-every-rollback-step-twice.md` — diary entry
- `.notes/JOURNAL.md` — session details and findings
