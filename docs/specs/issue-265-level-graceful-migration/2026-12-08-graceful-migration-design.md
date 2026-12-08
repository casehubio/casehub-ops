# Level — Graceful Migration Topology

**Issue:** casehubio/casehub-ops#265
**Branch:** issue-265-level-graceful-migration

## Summary

A topology test demonstrating that rollback is not symmetric undo. When migrating a database
from self-hosted to managed, the rollback path has more steps than the achieve path: drain
active connections, export state, then destroy — with the export step having no achieve
counterpart. The structural cascade mechanism invalidates dependent services when the
database provider changes.

## Tutorial Theme

A database migrates from self-hosted Postgres to managed Aurora. The rollback path is a
carefully ordered teardown with data preservation. Terraform's destroy is the implicit
reverse of apply with no customisation. CaseHub lets each goal declare exactly what
cleanup means.

## Topology Structure

### Goal Files (new, in `topology-tests/src/test/resources/topologies/use-cases/UC-graceful-migration/`)

**self-hosted-database.yaml:**
- `#@goal(self-hosted-database)`
- `#@outputs(db-connection)` — named output consumed by dependent services
- achieve: `terraform-apply` (1 step)
- rollback: `drain-connections` → `export-data` → `terraform-destroy` (3 steps)

**api-service.yaml:**
- `#@goal(api-service)`
- `#@requires(self-hosted-database, consumes={db-connection:DESTRUCTIVE})`
- achieve: `deploy-service` (1 step)
- rollback: `stop-service` (1 step)

### Graph Shape

```
self-hosted-database ──(db-connection:DESTRUCTIVE)──> api-service
```

## Test Dimensions

### 1. Ordering — strict rollback sequence
- Rollback steps at indices 0=drain-connections, 1=export-data, 2=terraform-destroy

### 2. Data preservation — export step in rollback has no achieve counterpart
- export-data exists in rollback but not in achieve

### 3. Asymmetry — rollback has more steps than achieve
- achieve size = 1, rollback size = 3

### 4. Structural cascade — database change invalidates consumers
- GoalEdge carries ConsumedOutput("db-connection", DESTRUCTIVE)
- causesCascade() returns true

### 5. Cascade invalidation — planner propagates unsatisfied state
- When self-hosted-database is unsatisfied, api-service is also unsatisfied

## Module Mapping

| Artifact | Module |
|----------|--------|
| `GracefulMigrationDimension.java` | `testing/` |
| `self-hosted-database.yaml` | `topology-tests/` (test resources) |
| `api-service.yaml` | `topology-tests/` (test resources) |
| `topology-metadata.yaml` | `topology-tests/` (test resources) |
| `Level24DimensionTest.java` | `topology-tests/` |

## References

- `infra/src/main/resources/META-INF/desiredstate/goals/database.yaml` — production database goal (pattern reference)
- `CredentialChangeDimension` — testing module, consumed output cascade pattern
- casehubio/casehub-ops#256 — parent rollback tutorial track
- casehubio/casehub-desiredstate#286, #289 — blockers (both closed)
