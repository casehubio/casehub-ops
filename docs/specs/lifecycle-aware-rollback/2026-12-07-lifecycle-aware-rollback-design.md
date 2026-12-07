# Lifecycle-Aware Desired State: Declarative Rollback as the Terraform/Ansible Differentiator

**Epic:** casehubio/casehub-ops#256
**Runtime hardening:** casehubio/casehub-desiredstate#285
**Date:** 2026-12-07

## Problem

The desiredstate platform supports `rollback:` blocks in goal YAML (desiredstate#282) and structural dependency invalidation (desiredstate#281). The ops module has 21 goal files with `achieve:` blocks and zero `rollback:` blocks. The runtime has critical gaps in rollback execution that make it untrustworthy for production use.

## The Differentiator

Terraform and Ansible both manage desired state, but neither handles the full lifecycle:

### 1. Co-located lifecycle

Terraform's destroy is the implicit reverse of apply — not customisable per resource. Ansible's rollback is a separate playbook that drifts from the provisioning playbook. CaseHub's `achieve:` and `rollback:` live in the same goal file. The cleanup declaration can't drift from the provisioning declaration because they're the same artifact.

### 2. Surgical invalidation

When a credential changes, Terraform recreates the entire dependency chain. CaseHub's structural dependency edges (desiredstate#281) distinguish value dependencies (new value slots in, no reset needed) from structural dependencies (parent's output determines child's shape — tear down and rebuild). Only structurally-affected goals are invalidated.

### 3. Explicit side-effect cleanup

Terraform can delete a resource but can't call an API during destroy. Changing a phone number in Terraform destroys the registration resource, but the old number stays registered with the external service. CaseHub's `rollback:` steps are real actions — API calls, deregistrations, data exports — declared per goal.

### 4. Audit trail

The reconciliation loop emits CloudEvents at every step. With per-step rollback events (desiredstate#288), the audit trail shows exactly what cleanup ran, when, what triggered it, and what the outcome was. This is what SOC2/GDPR auditors want to see — not point-in-time snapshots, but continuous posture evidence.

## Runtime Hardening (desiredstate#285)

Audit of the desiredstate runtime found critical gaps:

| Issue | Gap | Severity |
|-------|-----|----------|
| #286 | GoalNodeProvisioner swallows rollback failures, always returns Success | **Critical** |
| #287 | No ROLLING_BACK/ROLLBACK_FAILED/ROLLBACK_PARTIAL node states | High |
| #288 | No per-step rollback CloudEvents | High |
| #289 | No idempotency contract for NodeProvisioner.deprovision() | High |
| #290 | No retry/timeout for rollback steps | Medium |
| #291 | rollbackInProgress flag not persisted — crash loses rollback state | Medium |
| #292 | No provision-vs-rollback fencing — interleaving possible | Medium |
| #293 | No manual resolution API for failed rollback | Medium |

#286 is the critical path — it unblocks all ops rollback testing.

## Domain Rollback (ops#256)

### Container domain (ops#257) — 4 goals

| Goal | Rollback actions |
|------|-----------------|
| app-container | podman-stop (graceful SIGTERM), podman-remove |
| database-container | drain connections, podman-stop, podman-remove |
| container-network | disconnect containers, network-remove |
| volume | unmount, volume-remove |

### Infra domain (ops#258) — 3 goals

| Goal | Rollback actions |
|------|-----------------|
| database | snapshot-before-destroy, terraform-destroy |
| web-server | drain connections, terraform-destroy |
| vpc | verify-no-attachments, terraform-destroy |

### Compliance domain (ops#259) — 6 goals, intentionally asymmetric

| Goal | Rollback actions | Notes |
|------|-----------------|-------|
| monitoring-agent | stop agent, deregister from collector | |
| access-policy | deactivate enforcement, archive config | |
| audit-logging | deactivate pipeline only | **Retention stays** — regulatory requirement |
| data-classification | remove metadata, archive scheme | |
| consent-tracking | export records, then deactivate | GDPR Art. 17 |
| ict-risk-assessment | archive results, deactivate framework | |

### Deployment domain (ops#260) — 8 goals

| Goal | Rollback actions |
|------|-----------------|
| application | undeploy, deregister from service registry |
| agent | deregister, revoke credentials |
| channel | drain messages, close, deregister handler |
| case-type | archive open cases, deactivate |
| trust-policy | revoke, notify affected agents |
| endpoint | deregister, remove from routing |
| pool | drain members, deregister |
| detection | archive pending, deactivate rule |

## Testing Strategy

### Unit tests

- **Parsing correctness** (all goals): GoalYamlParser produces correct rollback step types and counts
- **Idempotency verification** (ops#261): every rollback step re-executed twice with no errors
- **Asymmetry verification** (compliance): audit-logging rollback does NOT include data deletion

### Integration tests

- **Failure propagation** (needs desiredstate#286): failed rollback step is visible in TransitionResult
- **Structural cascade**: parent change invalidates correct downstream goals
- **Ordering**: rollback completes before re-provision starts

### E2e topology levels (tutorial-themed)

| Level | Theme | Teaches |
|-------|-------|---------|
| ops#263 | The credential change | Co-located lifecycle, why Ansible can't do this |
| ops#264 | The compliance framework switch | Surgical invalidation vs all-or-nothing rebuild |
| ops#265 | The graceful migration | Rollback ≠ destroy, asymmetric cleanup |

### Hardening tests (ops#266)

- Partial failure: step 2 of 3 fails → steps 1 and 3 still execute
- Crash recovery: restart mid-rollback → resumes from last checkpoint
- Concurrent safety: provision + rollback don't interleave
- Timeout/retry: transient failure recovers, permanent failure enters ROLLBACK_FAILED
- Observability: every failure scenario has a complete CloudEvent trail

## Execution Phases

**Phase 1 — Foundation (no runtime dependency):**
Goal YAML rollback blocks (#257-#260), documentation (#267-#268)

**Phase 2 — Unit testing (after Phase 1):**
Idempotency verification (#261), extend UC09/UC10 (#262)

**Phase 3 — E2e topology levels (after desiredstate#286):**
Credential change (#263), compliance switch (#264), graceful migration (#265)

**Phase 4 — Hardening (after desiredstate#285 completes):**
Failure resilience tests (#266)

## References

- desiredstate#281 — Incremental goal graph with structural dependency edges
- desiredstate#282 — Declarative rollback actions for goals with side effects
- GoalDefinition.java — rollback field (List<ResolvedStep>)
- GoalYamlParser.java — rollback: block parsing
- GoalNodeProvisioner.java:50-68 — current (broken) deprovision implementation
- ReconciliationLoop.java:345 — rollback() method
- ReconciliationLoop.java:650 — rollbackInProgress volatile boolean
- SimpleTransitionExecutor.java:13-47 — accidental continue-on-error
- docs/superpowers/research/2026-06-07-desired-state-management-research.md — market analysis
