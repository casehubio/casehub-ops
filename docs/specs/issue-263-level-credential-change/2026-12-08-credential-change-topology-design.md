# Level — Credential Change Topology

**Issue:** casehubio/casehub-ops#263
**Branch:** issue-263-level-credential-change

## Summary

A topology test demonstrating co-located lifecycle: when a provider goal's output changes,
the consumer goal is invalidated, rolled back (using the old value), and re-provisioned
(using the new value). This is the first test in the codebase to exercise the `GoalOutput`,
`ConsumedOutput`, and `ImpactKind.DESTRUCTIVE` cascade mechanism in the desiredstate goal API.

## Tutorial Theme

A service registers with an external API using credential A. The user changes the credential
to B. The topology detects the structural dependency, invalidates the downstream goal, rolls
back the old registration (deregister credential A), and re-provisions with credential B.

**Teaches:** Co-located lifecycle — rollback and provision live in the same goal file.
Ansible needs a separate playbook for deregister. Terraform can't call an API during destroy.

## Topology Structure

### Goal Files (new, in `topology-tests/src/test/resources/topologies/use-cases/UC-credential-change/`)

**credential-provider.yaml:**
- `#@goal(credential-provider)`
- `#@provides(service:credential)`
- `#@outputs(api-credential)` — declares a named output that consumers can depend on
- achieve: provision the credential
- rollback: revoke the credential

**api-registration.yaml:**
- `#@goal(api-registration)`
- `#@requires(credential-provider, consumes={api-credential:DESTRUCTIVE})` — structural dependency
  on the provider's output with DESTRUCTIVE impact (output change forces rollback + re-provision)
- achieve: register with API using credential
- rollback: deregister from API using old credential

**topology-metadata.yaml:**
- Standard metadata linking the two goal files

### Graph Shape

```
credential-provider ──(api-credential:DESTRUCTIVE)──> api-registration
```

The edge carries a `ConsumedOutput("api-credential", ImpactKind.DESTRUCTIVE)`.
`GoalEdge.causesCascade()` returns `true` for this edge.

## Test Dimensions

All verified in a single `CredentialChangeDimension` class.

### 1. Correctness — structural dependency detection

- Parse both goal files via `GoalYamlParser`
- Register in `InMemoryGoalRegistry`
- Plan via `GoalResolver.plan("api-registration", registry, goal -> false)`
- Verify the edge between credential-provider and api-registration carries
  `ConsumedOutput("api-credential", ImpactKind.DESTRUCTIVE)`
- Verify `GoalEdge.causesCascade()` is `true`
- Verify api-registration's rollback steps reference deregistration (old credential),
  distinct from achieve steps (registration with new credential)

### 2. Ordering — topological order and rollback-before-provision

- Verify credential-provider appears before api-registration in the resolved graph
- This ordering ensures: on credential change, rollback of api-registration (deregister old)
  completes before re-provision (register new) starts

### 3. Audit trail — distinct step names for lifecycle events

- Verify achieve and rollback steps have distinct names (e.g., `register-api` vs `deregister-api`)
- Verify the credential-provider goal's outputs list contains `api-credential`
- These distinct names enable CloudEvents to show the full lifecycle:
  invalidation -> rollback -> re-provision

### 4. Cascade invalidation via planner

- Phase 1: Plan with all goals satisfied (`goal -> true`) — verify no unsatisfied goals
- Phase 2: Plan with credential-provider unsatisfied (`goal -> !"credential-provider".equals(goal.name())`)
  — verify api-registration is also unsatisfied (cascade through structural dependency)
- This simulates what happens when the credential output changes: the provider is invalidated,
  which cascades to the consumer

## Level Test

`Level22DimensionTest` (or next available number) in `topology-tests/src/test/java/.../env/`:
- `@DimensionTest` with `DeployDimension` + `CredentialChangeDimension`
- Same pattern as Level20 (DriftReconciliationDimension) and Level21 (ConditionalGoalDimension)

## Module Mapping

| Artifact | Module |
|----------|--------|
| `CredentialChangeDimension.java` | `testing/` |
| `credential-provider.yaml` | `topology-tests/` (test resources) |
| `api-registration.yaml` | `topology-tests/` (test resources) |
| `topology-metadata.yaml` | `topology-tests/` (test resources) |
| `Level22DimensionTest.java` | `topology-tests/` |

## References

- `GoalEdge.causesCascade()` — desiredstate-goal-api, determines cascade behavior
- `ConsumedOutput`, `ImpactKind` — desiredstate-goal-api, structural dependency types
- `GoalYamlParser.resolveOutputs()` / `resolveRequires()` — YAML parsing for `#@outputs` and `consumes`
- `DriftReconciliationDimension` — testing module, pattern for planner-based assertions
- `CapabilityResolutionDimension` — testing module, pattern for graph topology assertions
- `MonitoringEscalationDimension` — testing module, pattern for rollback step verification
- casehubio/casehub-desiredstate#286 — blocker (closed), rollback step failure propagation
- casehubio/casehub-ops#256 — parent issue for rollback tutorial track
