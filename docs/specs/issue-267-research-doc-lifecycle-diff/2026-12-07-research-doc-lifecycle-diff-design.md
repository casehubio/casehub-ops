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
- **Respectful and evidence-based.** The existing research doc already names specific tools throughout (§1-§8). The new section should maintain that consistency — name tools where relevant, but frame comparisons as respectful capability analysis, not competitive positioning. Acknowledge partial capabilities honestly (e.g. Terraform's `when = destroy` provisioners, ArgoCD's PostDelete hooks, Kubernetes Finalizers). The differentiator is CaseHub's first-class declarative approach, not the absence of alternatives.
- **Cite academic literature.** Reference published IaC research where available (e.g. Guerriero et al. 2019 on IaC adoption challenges, drift as a practitioner pain point). The self-healing research doc (`2026-09-08-self-healing-self-governing-infrastructure.md`) sets the citation standard — this section should approach that level.
- **Distinguish current vs planned.** Features that exist today (goal YAML rollback blocks, reconciliation-loop CloudEvents for achieve steps) must be clearly separated from planned features (per-step rollback CloudEvents desiredstate#288, reliable failure propagation desiredstate#286). Present planned features as design goals, not current capabilities.

## Structural Change

Insert a new §8 before the existing §8 ("What Makes This Positioning Distinct"), which becomes §9. The new section lays out the evidence; the existing comparison table summarises it.

## New §8: Lifecycle-Aware Desired State

### 8.1 Co-located Lifecycle

**Contribution:** `achieve:` and `rollback:` live in the same goal file. The cleanup declaration can't drift from the provisioning declaration because they're the same artifact.

**Industry context:** In current IaC approaches, resource destruction is typically either implicit (the reverse of creation, with no customisation per resource) or defined in separate artifacts (a rollback playbook, a teardown script) that must be maintained independently. The separation creates drift — provisioning evolves while cleanup lags behind (Guerriero et al. 2019 identify drift between provisioning and cleanup as a practitioner pain point in IaC adoption).

Some tools offer partial lifecycle hooks: Terraform supports `provisioner "local-exec" { when = destroy }` for running commands during destruction, and ArgoCD (v2.10+) introduced PostDelete resource hooks. However, these are secondary mechanisms — provisioner blocks in Terraform are explicitly discouraged by HashiCorp and can't reference other resource state during destroy; ArgoCD's hooks are separate Kubernetes resources, not co-located with the managed application. CaseHub's `rollback:` block is first-class: same file, same artifact, same review cycle as `achieve:`.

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

**Industry context:** Most dependency-graph-based IaC runtimes treat all dependencies uniformly. A change to a node triggers re-evaluation of resources that depend on its outputs. Tools like Terraform offer partial controls — `ignore_changes` prevents specific attribute changes from triggering action, and only attributes marked `ForceNew` in the provider schema cause recreation rather than in-place update. But there is no first-class distinction between "this dependency carries a value" and "this dependency determines the shape of the child resource."

**Evidence:** The desiredstate runtime's `ConsumedOutput` type classifies each dependency edge with an `ImpactKind`:
- `NONE` — value dependency: new value slots in, no teardown needed
- `DESTRUCTIVE` — structural dependency: parent's output determines child's shape, tear down and rebuild
- `CHECK` — programmatic: delegates to a `GoalInvalidationCheck` SPI for domain-specific decisions

Goal files declare dependencies via `@requires`/`@provides` annotations. When a parent goal's output changes, the runtime walks the dependency graph and applies the declared impact kind per edge. Only `DESTRUCTIVE` edges trigger child re-provisioning. This per-edge classification is the novel contribution — existing tools apply impact decisions per-resource or per-attribute, not per-dependency-edge.

### 8.3 Explicit Side-Effect Cleanup

**Contribution:** Rollback steps are real actions — API calls, deregistrations, data exports — not just "delete the resource." Each goal declares what cleanup actually means for that specific resource.

**Industry context:** Resource deletion in IaC is typically symmetric: the runtime reverses the creation action. This works for infrastructure primitives (VMs, networks) but fails for resources with external side effects. Deregistering a phone number from an SMS gateway, exporting audit data before deactivating a compliance pipeline, draining connections before terminating a server — these are domain-specific cleanup actions that can't be inferred from the creation step.

Existing tools offer varying degrees of custom cleanup: Terraform's `when = destroy` provisioners execute shell commands during resource destruction; Kubernetes Finalizers allow controllers to execute arbitrary cleanup logic before a resource is deleted; Pulumi's `ComponentResource.delete()` method co-locates create and delete logic in the same class. CaseHub's contribution is making this declarative and first-class — the `rollback:` block is YAML-declared, domain-specific, ordered, and conditional, without requiring imperative code or controller-side logic.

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

**Evidence — infra `web-server.yaml` (pre-destroy drain with provider-conditional branching):**
```yaml
rollback:
  - drain-connections:
      target: ${each.ip}
      port: 8080
      timeout: 60s
  - when: ${each.provider} == 'aws'
    terraform-destroy:
      type: aws_instance
      id: ${each.id}
  - when: ${each.provider} == 'azure'
    terraform-destroy:
      type: azurerm_linux_virtual_machine
      id: ${each.id}
```

Connections are drained before the instance is destroyed, and the destroy action branches by provider. The rollback sequence is explicit, ordered, and conditional — a single goal file handles multi-cloud cleanup declaratively.

### 8.4 Audit Trail

**Contribution:** The reconciliation loop emits CloudEvents at every achieve step today. The design extends this to per-step rollback events (desiredstate#288, planned), giving the audit trail full coverage of both provisioning and cleanup transitions.

**Industry context:** IaC state files typically record current state, not transition history. Logs capture runtime output but are unstructured and difficult to correlate. For regulated environments, auditors need continuous posture evidence — not point-in-time snapshots, but a structured record of every state transition and its outcome.

**Current state:** The reconciliation loop already emits CloudEvents for achieve steps — goal transitions, provisioner invocations, and fault policy decisions are all recorded. The declarative `rollback:` blocks in goal YAML are parsed and stored as `GoalDefinition.rollback` (a `List<ResolvedStep>`).

**Planned (desiredstate#288):** Per-step rollback CloudEvents — each rollback step will emit a CloudEvent with the goal name, step index, outcome, triggering change, and timestamp. This depends on desiredstate#286 (fix GoalNodeProvisioner swallowing rollback failures, currently OPEN/Critical).

**Evidence:** The compliance module's value proposition rests on this: the audit trail IS the compliance record. The existing research doc (§2) identifies continuous compliance as the largest market gap in the GRC space. Once per-step rollback events land, every lifecycle transition — provisioning, drift detection, and cleanup — will be a structured, queryable audit record.

### Market Positioning Paragraph

Position lifecycle-aware desired state as the enabler for continuous compliance posture. The existing research doc identifies this as the largest market gap in GRC. Lifecycle-aware management is the bridge: "baseline" mode (achieve) and "incident" mode (rollback) are both declared, both audited, both governed. The compliance module's audit-logging goal demonstrates the pattern — rollback is not "undo everything" but "transition to the appropriate decommissioned state while preserving what regulators require."

### Evidence Summary

Reference existing topology levels as the operational foundation that lifecycle-aware management builds upon:
- **Level 07** (topology-mutations) — declarative add/remove with prune-before-grow ordering (demonstrates the dependency-aware transition planning that rollback extends)
- **Level 08** (fleet-observability) — health probes, degradation → recovery transitions (demonstrates the continuous reconciliation loop that emits lifecycle events)

Reference planned topology levels as future demonstrations of the lifecycle-aware capabilities specifically:
- **ops#263** — Credential change scenario: co-located lifecycle in action
- **ops#264** — Compliance framework switch: surgical invalidation vs uniform re-evaluation
- **ops#265** — Graceful migration: rollback ≠ destroy, asymmetric cleanup

Reference the goal YAML files directly as evidence that EXISTS today — the 21 goal files across 4 domains (container, infra, compliance, deployment) with `rollback:` blocks are concrete, reviewable artifacts.

## Updates to Existing §8 (Becomes §9)

Add three rows to the comparison table. The table already names specific tools — maintain consistency with the existing table format.

| Capability | Terraform | Kubernetes | ArgoCD | CaseHub |
|---|---|---|---|---|
| Co-located lifecycle (achieve + rollback) | Partial (`when = destroy` provisioners) | ❌ | Partial (PostDelete hooks, separate resources) | ✅ |
| Surgical invalidation (structural vs value deps) | Partial (`ForceNew`/`ignore_changes` per-attribute) | ❌ | ❌ | ✅ |
| Explicit side-effect cleanup | Partial (`when = destroy` provisioners) | Partial (preStop, Finalizers) | Partial (PostDelete hooks) | ✅ |

Rationale for "Partial" ratings:
- **Terraform** `when = destroy` provisioners: can execute shell commands during destroy, but are explicitly discouraged by HashiCorp, can't reference other resource state during destroy, and are secondary to the resource lifecycle — not first-class declarations. `ForceNew`/`ignore_changes` offer per-attribute control but not per-dependency-edge impact classification.
- **Kubernetes** preStop hooks and Finalizers: preStop can execute arbitrary commands; Finalizers allow controllers to block deletion and run custom cleanup. But both require imperative code (controller-side logic or exec commands), not user-facing declarations.
- **ArgoCD** PostDelete hooks (v2.10+): can execute arbitrary cleanup as Kubernetes Jobs, but are defined as separate resources with hook annotations — not co-located with the managed application, so they can drift.

## Cross-Repo Commit

This task modifies a file in casehub-parent from the ops session. The HANDOFF.md in the ops workspace must be updated with the cross-repo commit details.

## References

### Project
- casehubio/casehub-ops#267 — this issue
- casehubio/casehub-ops#256 — lifecycle-aware rollback epic
- `docs/specs/lifecycle-aware-rollback/2026-12-07-lifecycle-aware-rollback-design.md` — rollback design spec (source of the 4-point framework)
- `docs/research/2026-06-12-platform-evolution-desiredstate-ras-deployment.md` — target research doc in casehub-parent
- desiredstate#281 — structural dependency edges
- desiredstate#282 — declarative rollback actions
- desiredstate#288 — per-step rollback CloudEvents (OPEN/planned)
- desiredstate#286 — fix GoalNodeProvisioner rollback failure handling (OPEN/Critical)
- `ConsumedOutput.java`, `ImpactKind.java`, `GoalInvalidationCheck.java` — structural dependency implementation in casehub-desiredstate-goal-api
- `deployment/src/main/resources/META-INF/desiredstate/goals/agent.yaml` — co-located lifecycle evidence
- `compliance/src/main/resources/META-INF/desiredstate/goals/audit-logging.yaml` — asymmetric cleanup evidence
- `infra/src/main/resources/META-INF/desiredstate/goals/web-server.yaml` — pre-destroy drain evidence
- Topology levels 07, 08 — operational foundation demonstrations
- ops#263, #264, #265 — planned rollback demonstration levels

### Academic
- Guerriero et al. (2019) "Adoption, Support, and Challenges of Infrastructure-as-Code: Insights from Industry" — ICSA. Identifies drift between provisioning and cleanup as a practitioner pain point.
- Dalla Palma et al. (2020) "Within-Project Defect Prediction of Infrastructure-as-Code Using Product and Process Metrics" — empirical study on IaC quality.
- Rahman et al. (2021) "Security Smells in Ansible and Chef Scripts: A Replication Study" — identifies security patterns in IaC related to cleanup and lifecycle management.

### Review Findings Addressed
- R1-01: Fixed fabricated `GoalDependencyResolver` → actual `ConsumedOutput`/`ImpactKind` implementation
- R1-02/R1-03: Acknowledged Terraform `when = destroy` provisioners and ArgoCD PostDelete hooks as partial capabilities
- R1-04: Acknowledged Kubernetes Finalizers alongside preStop
- R1-05: Separated current vs planned capabilities in §8.4
- R1-06: Used actual web-server.yaml content with provider-conditional `when:` clauses
- R1-07: Clarified topology levels 07/08 as operational foundation, not lifecycle-aware demonstrations
- R1-09: Softened Terraform dependency chain claim, acknowledged `ForceNew`/`ignore_changes`
- R1-10: Resolved tool-neutral/tool-specific tension — prose now names tools respectfully
- R1-11: Added academic citations
