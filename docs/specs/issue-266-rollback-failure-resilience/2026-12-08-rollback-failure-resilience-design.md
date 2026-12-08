# Rollback Failure Resilience Tests

**Issue:** casehubio/casehub-ops#266
**Epic:** casehubio/casehub-ops#256 (Phase 4)
**Upstream hardening:** casehubio/casehub-desiredstate#285 (#286–#292, all closed)
**Date:** 2026-12-08

## Problem

The desiredstate runtime now has rollback failure resilience — failure propagation (#286), rollback-specific states (#287), per-step CloudEvents (#288), retry with backoff (#290), crash recovery (#291), and provision-vs-rollback fencing (#292). The ops module has no tests exercising these paths. The existing rollback tests verify structural correctness (goal YAML step names, ordering, asymmetry) and idempotency (deprovision twice → both succeed), but nothing tests what happens when deprovision fails.

Operators won't trust automated rollback until they can see evidence that failure modes are handled.

## Scope

**In scope:** Deployment domain provisioner behavior under deprovision failure conditions — partial failure, retry, concurrent access, observability.

**Out of scope:**
- Reconciliation loop integration (crash recovery flow, checkpoint persistence, fencing lock behavior) — tested in desiredstate's own test suite (`ReconciliationLoopFencingTest`, `ReconciliationLoopRollbackCheckpointTest`)
- Other domains (container, infra, compliance) — same SPI contract, simpler provisioners; pattern proven on deployment applies to all
- Goal-level YAML structure — covered by `CredentialChangeDimension`, `GracefulMigrationDimension`
- Idempotency — covered by `DeploymentRollbackIdempotencyTest` (#261)

## API Shape (Actual vs Issue Description)

The issue description references `ROLLBACK_PARTIAL` and `DeprovisionResult.PartialFailure`. The actual desiredstate APIs differ:

| Issue description | Actual API | Why |
|---|---|---|
| `DeprovisionResult.PartialFailure` | `DeprovisionResult.Failed(reason)` | Per-step outcomes are tracked via `RollbackStepCallback` CloudEvents, not in the result type |
| `ROLLBACK_PARTIAL` state | `NodeLifecycleState.ROLLBACK_FAILED` | No partial state; failed rollback enters `ROLLBACK_FAILED`, retry re-executes full deprovision |
| "Retry only the failed step" | `RollbackRetryPolicy` retries full deprovision | Step idempotency ensures completed steps are no-ops on retry |

Tests exercise the actual API behavior.

## Infrastructure Change

### FailableNodeProvisioner extension

**File:** `topology-tests/src/test/java/io/casehub/ops/topology/reconciliation/FailableNodeProvisioner.java`

Add deprovision failure injection mirroring the existing `failNode()` pattern:

```java
private final Map<String, AtomicInteger> deprovisionFailureBudgets = new ConcurrentHashMap<>();

public void failDeprovision(String nodeId, int times) {
    deprovisionFailureBudgets.put(nodeId, new AtomicInteger(times));
}
```

Modify `deprovision()` to check the budget:

```java
@Override
public DeprovisionResult deprovision(DesiredNode node, DeprovisionContext context) {
    deprovisioned.add(node);
    AtomicInteger budget = deprovisionFailureBudgets.get(node.id().value());
    if (budget != null && budget.getAndDecrement() > 0) {
        return new DeprovisionResult.Failed("injected deprovision failure for " + node.id().value());
    }
    return new DeprovisionResult.Success();
}
```

Update `clear()` to also clear `deprovisionFailureBudgets`.

The existing `FailableNodeProvisionerTest` gains two new test methods verifying the deprovision failure budget works symmetrically with provision failure.

## Test Class

**File:** `deployment/src/test/java/io/casehub/ops/deployment/DeploymentRollbackResilienceTest.java`

**Setup:** Same provisioner wiring as `DeploymentRollbackIdempotencyTest` — `DeploymentNodeProvisioner` with stub registries, handlers, stores.

### Partial failure (3 tests)

**1. `deprovisionFails_returnsFailedResult`**

Configure a node to fail deprovision → call `deprovision()` → assert `DeprovisionResult.Failed` with error message containing the node ID.

Exercises: `DeprovisionResult.Failed` variant is correctly propagated through the provisioner.

**2. `deprovisionFailsThenSucceeds_secondCallSucceeds`**

Configure fail budget of 1 → first call returns `Failed` → second call returns `Success`. Verifies the provisioner doesn't enter a permanently-broken state after a failure.

Exercises: Transient failure recovery — the provisioner can succeed after a previous failure.

**3. `multipleNodes_oneFailsOthersSucceed`**

Provision 3 nodes (agent, channel, endpoint). Configure the channel to fail deprovision. Deprovision all three → agent and endpoint succeed, channel fails. No cross-contamination.

Exercises: Failure isolation — one node's deprovision failure doesn't affect other nodes.

### Retry behavior (3 tests)

**4. `deprovisionWithRetry_eventualSuccess`**

Configure fail budget of 2 for a node. Use `NodeStepExecutor` with `RollbackRetryPolicy(maxRetries=3)` to execute deprovision. Verify the deprovision eventually succeeds after 2 failures + 1 success.

Exercises: `NodeStepExecutor.deprovisionWithRetry()` with an ops provisioner.

**5. `deprovisionWithRetry_allRetriesExhausted`**

Configure fail budget of 5. Use `RollbackRetryPolicy(maxRetries=3)`. Verify the final result is `Failed` after all retries exhausted.

Exercises: Retry exhaustion path — the provisioner correctly reports final failure.

**6. `deprovisionTimeout_returnsFailedWithTimeoutReason`**

Create a provisioner that blocks deprovision for longer than the configured `stepTimeout`. Use `RollbackRetryPolicy` with a short timeout (e.g. 100ms). Verify the result is `Failed` with a timeout-related message.

Exercises: Per-step timeout in `NodeStepExecutor.callDeprovision()` via `CompletableFuture.orTimeout()`.

Note: This test requires a custom provisioner (not `FailableNodeProvisioner`) that introduces a `Thread.sleep()` in `deprovision()`. Can be an anonymous inner class or a small `SlowDeprovisionProvisioner` local to the test.

### Concurrent safety (2 tests)

**7. `concurrentDeprovision_sameNode_bothComplete`**

Two threads call `deprovision()` on the same node simultaneously → both return `Success` (idempotent under concurrency). No `ConcurrentModificationException`, no corrupted state.

Exercises: Thread safety of provisioner deprovision under concurrent access.

**8. `concurrentDeprovision_sameNode_oneFails_otherSucceeds`**

Configure fail budget of 1. Two threads race to deprovision → one gets `Failed`, the other gets `Success`. Verify: exactly one failure, exactly one success, deprovisioned list records both attempts.

Exercises: Atomic failure budget decrement under contention (ConcurrentHashMap + AtomicInteger).

### Observability (3 tests)

**9. `deprovisionFailure_cloudEventTrailComplete`**

Deprovision a node that fails → verify `ROLLBACK_STEP_FAILED` CloudEvent is emitted via `ReconciliationEventEmitter` or the provisioner's `RollbackStepCallback`. Event data must include: nodeId, stepIndex, success=false, errorMessage, durationMs > 0.

Exercises: `RollbackStepEventData` correctness under failure.

Note: This test may need to wire a `RollbackStepCallback` or use `CapturingTransitionExecutor` depending on how the event emitter is accessed. If the deployment provisioner doesn't directly emit CloudEvents (they're emitted by the runtime's `GoalNodeProvisioner`), this test verifies the provisioner returns the correct `DeprovisionResult.Failed` that the runtime translates into events. The CloudEvent emission path itself is tested in desiredstate.

**10. `deprovisionSuccess_cloudEventTrailComplete`**

Successful deprovision → verify the provisioner returns `DeprovisionResult.Success` with correct execution metadata. The runtime translates this into `ROLLBACK_STEP_SUCCEEDED` CloudEvents.

Exercises: Success path metadata — confirms the provisioner returns the information the runtime needs to emit correct events.

**11. `rollbackFailed_stateIsQueryable`**

After a deprovision failure, verify that re-reading actual state via `DeploymentActualStateAdapter` correctly reports the node's status. The node was provisioned, deprovision failed → the node is still present in the registry, actual state adapter reports `PRESENT` (not absent, not unknown).

Exercises: Actual state consistency after deprovision failure — the adapter doesn't lie about node state when cleanup was incomplete.

## Test Dependencies

| Dependency | Source | Status |
|---|---|---|
| `DeprovisionResult.Failed` | desiredstate api | Available |
| `NodeLifecycleState.ROLLBACK_FAILED` | desiredstate api | Available |
| `RollbackRetryPolicy` | desiredstate api | Available |
| `NodeStepExecutor.deprovisionWithRetry()` | desiredstate runtime-core | Available |
| `RollbackStepEventData` | desiredstate api | Available |
| `DesiredStateEventTypes.ROLLBACK_STEP_*` | desiredstate api | Available |
| `FailableNodeProvisioner.failDeprovision()` | ops topology-tests | **Needs adding** |

## File Inventory

| File | Action |
|---|---|
| `topology-tests/.../FailableNodeProvisioner.java` | Modify — add `failDeprovision()` and `deprovisionFailureBudgets` |
| `topology-tests/.../FailableNodeProvisionerTest.java` | Modify — add 2 tests for deprovision failure budget |
| `deployment/.../DeploymentRollbackResilienceTest.java` | **New** — 11 test methods |

## References

- `deployment/.../DeploymentRollbackIdempotencyTest.java` — existing pattern for per-node deprovision testing
- `deployment/.../DeploymentLifecycleIntegrationTest.java` — provisioner wiring reference
- `topology-tests/.../FailableNodeProvisioner.java` — test double to extend
- `topology-tests/.../ReconciliationTestBase.java` — utility methods (not used directly but informs approach)
- desiredstate `DeprovisionResult.java` — sealed interface: Success, Failed, PendingApproval
- desiredstate `NodeLifecycleState.java` — ROLLING_BACK (transient), ROLLBACK_FAILED (persistent)
- desiredstate `RollbackRetryPolicy.java` — retry configuration record
- desiredstate `NodeStepExecutor.java` — `deprovisionWithRetry()` implementation
- desiredstate `RollbackStepEventData.java` — CloudEvent data for per-step outcomes
- desiredstate `ReconciliationLoopFencingTest.java` — runtime fencing tests (proves we don't need to retest)
- desiredstate `ReconciliationLoopRollbackCheckpointTest.java` — runtime crash recovery tests
- casehubio/casehub-ops#256 — epic: lifecycle-aware desired state
- casehubio/casehub-ops#261 — idempotency verification suite (predecessor)
- casehubio/casehub-desiredstate#285 — runtime hardening epic (all closed)
