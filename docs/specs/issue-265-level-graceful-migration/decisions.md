# Decisions — issue-265-level-graceful-migration

## D1: New test-scoped goal files with outputs/consumes

**Choice:** Create new goal files for self-hosted-database and api-service rather than
reusing the production infra database.yaml.
**Alternatives:**
- Reuse production database.yaml — has only 2 rollback steps (snapshot + destroy), issue
  requires 3 (drain + export + destroy) to demonstrate ordering and asymmetry
**Rationale:** The issue's teaching point is rollback asymmetry (3 rollback vs 1 achieve).
The production database.yaml has 2 rollback steps, not 3. The structural cascade via
consumed outputs also requires declaring `#@outputs(db-connection)` which the production
goal lacks. Same approach as #263.
**Trade-offs:** Test-scoped goals don't test production artifacts directly.
**Sources:** infra database.yaml, CredentialChangeDimension (#263)
**Exploration:** quick
**Status:** captured
