# Rollback Idempotency Verification Suite

**Issue:** casehubio/casehub-ops#261
**Epic:** casehubio/casehub-ops#256 (Phase 2)
**Upstream contract:** casehubio/casehub-desiredstate#289
**Date:** 2026-12-08

## Problem

The desiredstate platform defines an idempotency contract for `NodeProvisioner.deprovision()`: it must be safe to call multiple times for the same node. If the resource is already absent, return success. The ops module has 21 goal files across 4 domains with rollback blocks, but no tests verify that each domain's provisioner actually honors this contract.

## Scope

Two idempotency dimensions:

1. **Already-rolled-back**: deprovision → deprovision again → both succeed, second call produces no additional side effects
2. **Already-absent**: deprovision on a resource that was never provisioned → succeeds silently

Out of scope (deferred to #266):
- Concurrent re-execution (two threads simultaneously)
- Partial state (resource in intermediate state)

## Coverage

All 21 goal files × 2 dimensions = 42 test methods. Exhaustive — not sampling.

## Architecture

One `*RollbackIdempotencyTest` per domain module, alongside existing `*GoalDefinitionTest` and `*NodeProvisionerTest`:

| Module | Test class | Goals | Stubs reused |
|--------|-----------|-------|-------------|
| container | `ContainerRollbackIdempotencyTest` | app-container, database-container, container-network, volume (4) | `RecordingPodmanClient` |
| deployment | `DeploymentRollbackIdempotencyTest` | application, agent, channel, case-type, trust-policy, endpoint, pool, detection (8) | `StubDeploymentTarget`, `StubAgentRegistry`, `StubChannelOperations`, `StubEndpointRegistry`, `NoOpPoolOperations` |
| infra | `InfraRollbackIdempotencyTest` | database, vpc, web-server (3) | `TrackingBackend`, `AlwaysAutoApproveEvaluator` |
| compliance | `ComplianceRollbackIdempotencyTest` | access-policy, audit-logging, consent-tracking, data-classification, ict-risk-assessment, monitoring-agent (6) | `StubEvidenceCollector`, `StubLedgerRepository` |

## Test Pattern

### Setup (`@BeforeEach`)

1. Load all domain goals via `GoalYamlParser` + `InMemoryGoalRegistry`
2. Create the domain's `NodeProvisioner` with its recording/stub client
3. Build `DesiredNode` instances for each goal using domain spec types

### Per-goal test methods

Two tests per goal:

**`*RollbackIsIdempotent`**: Pre-populate stub with existing resource → call `deprovision()` → assert `DeprovisionResult.Success` → call `deprovision()` again → assert `Success` → verify recorder shows no additional side effects from second call.

**`*RollbackOnAbsentSucceeds`**: Empty stub state (no pre-existing resources) → call `deprovision()` → assert `DeprovisionResult.Success`.

### Shared helper

```java
private void deprovisionTwice(String nodeId, NodeSpec spec) {
    var node = new DesiredNode(NodeId.of(nodeId), spec, HumanGating.NONE);
    var ctx = new DeprovisionContext("tenant", graph(node));
    var first = provisioner.deprovision(node, ctx);
    assertThat(first).isInstanceOf(DeprovisionResult.Success.class);
    var second = provisioner.deprovision(node, ctx);
    assertThat(second).isInstanceOf(DeprovisionResult.Success.class);
}
```

## Stub Behavior

Existing stubs are reused without behavior changes. If a provisioner throws or returns failure when deprovisioning an already-absent resource, that is the test surfacing a real idempotency gap — the provisioner needs fixing, not the stub.

The only stub changes permitted are infrastructure fixes (e.g., NPE from a missing map entry) — not behavior changes that paper over provisioner bugs.

## Goal Inventory

### Container (4 goals)

| Goal | Rollback steps |
|------|---------------|
| app-container | podman-stop, podman-remove |
| database-container | podman-exec (drain connections), podman-stop, podman-remove |
| container-network | podman-network-disconnect-all, podman-network-remove |
| volume | podman-volume-unmount, podman-volume-remove |

### Deployment (8 goals)

| Goal | Rollback steps |
|------|---------------|
| application | deregister-service, undeploy |
| agent | revoke-credentials, deregister |
| channel | drain-messages, close-channel, deregister |
| case-type | archive-open-cases, deactivate |
| trust-policy | revoke-policy, notify-affected-agents |
| endpoint | remove-from-routing, deregister |
| pool | drain-pool, deregister |
| detection | archive-pending-detections, deactivate |

### Infra (3 goals)

| Goal | Rollback steps |
|------|---------------|
| database | rds-create-snapshot, terraform-destroy |
| vpc | terraform-verify-no-attachments, terraform-destroy |
| web-server | drain-connections, terraform-destroy (conditional on provider) |

### Compliance (6 goals)

| Goal | Rollback steps | Notes |
|------|---------------|-------|
| access-policy | deactivate-policy, archive-policy-config | |
| audit-logging | deactivate-pipeline | Asymmetric — no data deletion (regulatory) |
| consent-tracking | export-consent-records, deactivate-consent-tracker | GDPR Art. 17 |
| data-classification | archive-classification, remove-classification-metadata | |
| ict-risk-assessment | archive-assessment-results, deactivate-risk-framework | |
| monitoring-agent | deregister-collector, deprovision | |

## References

- casehubio/casehub-desiredstate#289 — idempotency contract definition
- casehubio/casehub-ops#256 — lifecycle-aware rollback epic
- casehubio/casehub-ops#266 — rollback failure resilience (concurrent, partial state)
- GoalDefinition.java — `rollback()` returns `List<ResolvedStep>`
- ResolvedStep.java — sealed interface, rollback steps are typically `PluginStep`
- ContainerGoalDefinitionTest.java — existing pattern for goal loading and rollback step validation
- PodmanNodeProvisionerTest.java — `RecordingPodmanClient` pattern
- DeploymentNodeProvisionerTest.java — stub provisioner infrastructure
- InfraNodeProvisionerTest.java — `TrackingBackend` pattern
- ComplianceNodeProvisionerTest.java — compliance stub infrastructure
