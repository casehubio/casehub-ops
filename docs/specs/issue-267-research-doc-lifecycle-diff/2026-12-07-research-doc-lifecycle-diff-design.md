# Research Doc: Lifecycle-Aware Desired State Differentiation

**Issue:** casehubio/casehub-ops#267
**Date:** 2026-12-07

## Scope

Extend the existing platform research doc (`docs/research/2026-06-12-platform-evolution-desiredstate-ras-deployment.md` in casehub-parent) with a new section articulating lifecycle-aware desired state as a novel contribution beyond what current IaC approaches offer.

## Target File

`casehub-parent/docs/research/2026-06-12-platform-evolution-desiredstate-ras-deployment.md`

The issue references a path at `docs/superpowers/research/2026-06-07-desired-state-management-research.md` — this file does not exist. The correct target is the doc above, which contains the platform evolution research including the §8 comparison table.

## Framing Principles

- **Academic, not competitive.** This is a research document describing novel properties of a desired-state runtime. It describes what CaseHub's approach contributes to the field, not what's wrong with existing tools.
- **Complementary positioning.** CaseHub augments existing IaC tooling (the doc already says this in §1). The lifecycle-aware properties are capabilities that sit above what current generation tools provide, not replacements for them.
- **No tool-bashing.** Describe industry-wide patterns and their limitations abstractly ("traditional IaC tools", "configuration management approaches", "current generation desired-state runtimes"). Reference academic literature on IaC limitations where available rather than calling out specific products.

## Structural Change

Insert a new §8 before the existing §8 ("What Makes This Positioning Distinct"), which becomes §9. The new section lays out the evidence; the existing comparison table summarises it.

## New §8: Lifecycle-Aware Desired State

### 8.1 Co-located Lifecycle

**Contribution:** `achieve:` and `rollback:` live in the same goal file. The cleanup declaration can't drift from the provisioning declaration because they're the same artifact.

**Industry context:** In current IaC approaches, resource destruction is typically either implicit (the reverse of creation, with no customisation per resource) or defined in separate artifacts (a rollback playbook, a teardown script) that must be maintained independently. The separation creates drift — provisioning evolves while cleanup lags behind.

**Evidence — deployment `agent.yaml`:**
```yaml
achieve:
  - provision:
      type: agent
      spec:
        name: ${agent.name}
        role: ${agent.role}
        capability: ${agent.capability}

rollback:
  - revoke-credentials:
      agent: ${agent.name}
  - deregister:
      type: agent
      name: ${agent.name}
```

Credential revocation and deregistration are declared alongside provisioning. A developer editing the achieve block sees the rollback block in the same file. If the provisioning changes, the rollback is right there to update.

### 8.2 Surgical Invalidation

**Contribution:** Structural dependency edges (desiredstate#281) distinguish value dependencies from structural dependencies. When a value changes, the new value slots in — no teardown needed. When a structural dependency changes (parent's output determines child's shape), only structurally-affected goals are invalidated and rebuilt.

**Industry context:** Most dependency-graph-based IaC runtimes treat all dependencies uniformly. A change to any node in the graph triggers re-evaluation of the entire transitive closure. This is correct but wasteful — a credential rotation, for example, affects the value flowing through a dependency edge but does not change the structural shape of dependent resources.

**Evidence:** The desiredstate runtime's `GoalDependencyResolver` tracks `@requires`/`@provides` annotations on goal files. When a parent goal's output changes, the resolver walks the dependency graph and marks only structurally-dependent children for re-provisioning. Value-dependent children receive the updated value without teardown.

### 8.3 Explicit Side-Effect Cleanup

**Contribution:** Rollback steps are real actions — API calls, deregistrations, data exports — not just "delete the resource." Each goal declares what cleanup actually means for that specific resource.

**Industry context:** Resource deletion in IaC is typically symmetric: the runtime reverses the creation action. This works for infrastructure primitives (VMs, networks) but fails for resources with external side effects. Deregistering a phone number from an SMS gateway, exporting audit data before deactivating a compliance pipeline, draining connections before terminating a server — these are domain-specific cleanup actions that can't be inferred from the creation step.

**Evidence — compliance `audit-logging.yaml` (intentionally asymmetric):**
```yaml
achieve:
  - provision:
      type: audit-logging
      spec:
        name: compliance-audit
        retentionDays: ${audit.retentionDays}

rollback:
  - deactivate-pipeline:
      name: compliance-audit
```

Rollback deactivates the pipeline but does NOT delete retained audit data — a regulatory requirement (SOC2, GDPR). This asymmetry between achieve and rollback is declared explicitly. Implicit resource deletion would destroy the data.

**Evidence — infra `web-server.yaml` (pre-destroy drain):**
```yaml
rollback:
  - drain-connections:
      target: ${each.ip}
      port: 8080
      timeout: 60s
  - terraform-destroy:
      type: aws_instance
      id: ${each.id}
```

Connections are drained before the instance is destroyed. The rollback sequence is explicit and ordered — drain first, then destroy.

### 8.4 Audit Trail

**Contribution:** The reconciliation loop emits CloudEvents at every step. With per-step rollback events (desiredstate#288), the audit trail shows exactly what cleanup ran, when, what triggered it, and what the outcome was.

**Industry context:** IaC state files typically record current state, not transition history. Logs capture runtime output but are unstructured and difficult to correlate. For regulated environments, auditors need continuous posture evidence — not point-in-time snapshots, but a structured record of every state transition and its outcome.

**Evidence:** Each rollback event is a CloudEvent with the goal name, step index, outcome, triggering change, and timestamp. The compliance module's value proposition rests on this: the audit trail IS the compliance record. The existing research doc (§2) identifies continuous compliance as the largest market gap in the GRC space.

### Market Positioning Paragraph

Position lifecycle-aware desired state as the enabler for continuous compliance posture. The existing research doc identifies this as the largest market gap in GRC. Lifecycle-aware management is the bridge: "baseline" mode (achieve) and "incident" mode (rollback) are both declared, both audited, both governed. The compliance module's audit-logging goal demonstrates the pattern — rollback is not "undo everything" but "transition to the appropriate decommissioned state while preserving what regulators require."

### Evidence Summary

Reference existing topology levels as demonstrations:
- **Level 07** (topology-mutations) — declarative add/remove with prune-before-grow ordering
- **Level 08** (fleet-observability) — health probes, degradation → recovery transitions

Reference planned topology levels as future demonstrations:
- **ops#263** — Credential change scenario: co-located lifecycle in action
- **ops#264** — Compliance framework switch: surgical invalidation vs uniform re-evaluation
- **ops#265** — Graceful migration: rollback ≠ destroy, asymmetric cleanup

## Updates to Existing §8 (Becomes §9)

Add three rows to the comparison table. The table already names specific tools — maintain consistency with the existing table format, but the new §8 prose should stay tool-neutral.

| Capability | Terraform | Kubernetes | ArgoCD | CaseHub |
|---|---|---|---|---|
| Co-located lifecycle (achieve + rollback) | ❌ | ❌ | ❌ | ✅ |
| Surgical invalidation (structural vs value deps) | ❌ | ❌ | ❌ | ✅ |
| Explicit side-effect cleanup | ❌ | Partial (preStop) | ❌ | ✅ |

Kubernetes gets "Partial" for side-effect cleanup because `preStop` hooks exist but are limited to container lifecycle, not arbitrary resource cleanup.

## Cross-Repo Commit

This task modifies a file in casehub-parent from the ops session. The HANDOFF.md in the ops workspace must be updated with the cross-repo commit details.

## References

- casehubio/casehub-ops#267 — this issue
- casehubio/casehub-ops#256 — lifecycle-aware rollback epic
- `docs/specs/lifecycle-aware-rollback/2026-12-07-lifecycle-aware-rollback-design.md` — rollback design spec (source of the 4-point framework)
- `docs/research/2026-06-12-platform-evolution-desiredstate-ras-deployment.md` — target research doc in casehub-parent
- desiredstate#281 — structural dependency edges
- desiredstate#282 — declarative rollback actions
- desiredstate#288 — per-step rollback CloudEvents
- `deployment/src/main/resources/META-INF/desiredstate/goals/agent.yaml` — co-located lifecycle evidence
- `compliance/src/main/resources/META-INF/desiredstate/goals/audit-logging.yaml` — asymmetric cleanup evidence
- `infra/src/main/resources/META-INF/desiredstate/goals/web-server.yaml` — pre-destroy drain evidence
- Topology levels 07, 08 — existing demonstrations
- ops#263, #264, #265 — planned rollback demonstration levels
