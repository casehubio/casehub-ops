# Goal System Alignment — Design Spec

**Issue:** casehubio/casehub-ops#252
**Branch:** issue-252-goal-system-alignment
**Date:** 2026-12-05

## Overview

Migrate all casehub-ops domain modules from procedural GoalCompilers to the
desiredstate declarative goal system: YAML goals with `#@` annotations, backward
chaining, and GOAP+ A* planning. Add a GOAL test phase (Levels 17-21) proving
five planning capabilities with meaningful domain scenarios.

Full port. No wrappers, adapters, bridges, or remnants of old code.

## Background

The desiredstate project has evolved a comprehensive goal system:

- **Annotations:** `@Goal`, `@Provides`, `@Requires`, `@SatisfiedWhen`, `@Achieve`
  (Java) and `#@goal`, `#@provides`, `#@requires`, `#@cost`, `#@benefit`,
  `#@effect`, `#@precondition`, `#@condition`, `#@approval-required` (YAML)
- **Planners:** `BackwardChainingGoalPlanner` (dependency graph resolution) and
  `GoapGoalPlanner` (A* search with cost optimization, soft preconditions, ternary
  world state). Strategy auto-selected based on GOAP metadata presence.
- **Compilation:** `GoalGraphCompiler` compiles `ResolvedGoalGraph` into
  `DesiredNode` + `Dependency` for the reconciliation loop
- **Discovery:** `GoalDiscovery` scans `META-INF/desiredstate/goals/` on classpath

All five ops GoalCompilers follow the identical pattern: iterate domain entries,
build `DesiredNode` + `Dependency` lists procedurally, return
`CompilationResult.single(factory.of(nodes, deps))`. This procedural approach
can't express capability-based resolution, cost optimization, conditional goals,
or annotation-driven governance.

Infra has YAML goal files and planner tests but hasn't connected them to
production — the `InfraGoalCompiler` still uses the old pattern.

## Part 1: Domain Migration

### Scope

Five domain modules migrated. For each:

1. **Write YAML goal files** in `src/main/resources/META-INF/desiredstate/goals/`
2. **Delete the old GoalCompiler** — no adapters, no fallbacks
3. **Wire goal discovery** — classpath scanning picks up YAML goals via `GoalDiscovery`
4. **Compile via GoalGraphCompiler** — resolved goals become DesiredNode/Dependency graphs
5. **Retain runtime SPI** — `ActualStateAdapter`, `NodeProvisioner`, `FaultPolicy` are
   unchanged (they execute what the planner decides, they don't plan)

### Per-Domain Details

#### Deployment (`DeploymentGoalCompiler` → YAML goals)

Currently compiles `DeploymentTopology` entries into nodes for coordinators,
reviewers, fleet members, channels. YAML goals declare:

- `#@goal(coordinator)` with `#@provides(service:coordination)`
- `#@goal(fleet-member)` with `#@requires(coordinator)`, `for-each: ${topology.fleet}`
- `#@goal(channel)` with `#@requires(coordinator)`, `for-each: ${topology.channels}`
- `#@goal(reviewer)` with `#@requires(coordinator)`, `for-each: ${topology.reviewers}`

`DeploymentActualStateAdapter`, `DeploymentNodeProvisioner`, `DeploymentFaultPolicy`
stay. `DeploymentGoalCompiler` deleted.

#### Compliance (`ComplianceGoalCompiler` → YAML goals)

Currently compiles compliance controls with hardcoded `HumanGating.NONE`. YAML goals:

- `#@goal(monitoring-agent)` with `#@provides(compliance:monitoring)`
- `#@goal(access-policy)` with `#@approval-required`, `#@provides(compliance:access-control)`
- `#@goal(audit-logging)` with `#@provides(compliance:audit-trail)`
- Framework-conditional goals: `#@condition(${framework.soc2})` etc.

#### Container (`ContainerGoalCompiler` → YAML goals)

Currently compiles container specs for Podman. YAML goals:

- `#@goal(app-container)` with `#@requires(network:container-network)`
- `#@goal(container-network)` with `#@provides(network:container-network)`
- `#@goal(database-container)` with `#@provides(service:persistence)`, `#@cost(2)`
- Alternative provisioning paths with different `#@cost`/`#@precondition` values

#### Claudony (`casehub-ops-claudony`)

Claudony has no SPI quad — it's a fleet HTTP client and an
`ApplicationDeploymentTarget`. Its standalone desiredstate domain with
`claudony_app`/`claudony_pool` node types needs YAML goal definitions if it
participates in goal-based compilation. Otherwise it remains a deployment
target consumed by other domains' goals.

#### Infra (cleanup)

Already has YAML goals (`vpc.yaml`, `database.yaml`, `web-server.yaml`) in test
resources. Migration:

1. Move YAML goals from test to main resources
2. Delete `InfraGoalCompiler`
3. Wire `GoalDiscovery` in production CDI
4. Existing `InfraGoalDefinitionTest` already validates the path

### Existing Level Verification

All 14 existing topology test levels (01-16) currently compile through
GoalCompilers. After migration, compilation flows through YAML goals +
GoalGraphCompiler. Each level needs a verification pass:

- Run the dimension test
- Confirm assertions pass with the new compilation path
- No assertion changes expected — runtime behavior (provisioning, channels,
  governance) is unchanged; only the planning path changes

Level 16 (`playbook-approval-gate`) gains its dimension test as part of this
work, absorbing issue #245 (blocker qhorus#528 resolved 2026-11-22).

## Part 2: GOAL Phase — Levels 17-21

Fourth phase in the topology test progression. Existing phases: Deploy (01-10),
Operate (05-14), Govern (15-16). The GOAL phase proves planning intelligence
that procedural GoalCompilers couldn't express.

### Level 17: Capability-Based Resolution (Deployment)

**Scenario:** An agent topology declares capabilities it needs, not concrete
providers. Goals use `#@requires(service:persistence)` and
`#@requires(service:llm-inference)`. The `GoalRegistry` has PostgreSQL providing
`service:persistence` and a claudony fleet providing `service:llm-inference`.
The backward chaining planner resolves capability requirements to concrete goals
and builds the dependency-ordered graph.

**What this proves:** Decoupling what an application needs from how it's
provisioned. Terraform modules are explicit references (`module.postgres`). You
can't say "I need persistence" and let the platform decide.

**Dimension:** `CapabilityResolutionDimension`
- Asserts resolved graph contains expected concrete providers
- Asserts dependency ordering is correct (providers before consumers)
- Asserts capability satisfaction (all requirements met)

**Container spec:** 1 coordinator + fleet members (varies by resolution)

### Level 18: GOAP+ Cost Optimization (Container)

**Scenario:** An application container can be deployed through three paths:
- Local Podman: `#@cost(2)`, `#@precondition(podman-socket=present)`
- Cloud Docker: `#@cost(5)`, `#@precondition(cloud-credentials=present)`
- Managed K8s: `#@cost(10)`, `#@precondition(k8s-cluster=present)`

Each has `#@effect(app-running=present)`. GOAP+ A* evaluates the world state,
finds the cheapest viable path. If only K8s credentials are available, it picks
K8s despite higher cost. If Podman socket is present, it picks the cheapest path.

**What this proves:** Alternative execution paths with cost optimization.
Ansible runs the playbook you wrote. GOAP+ plans the optimal path given current
world state.

**Dimension:** `CostOptimizationDimension`
- Parameterized across world-state configurations (all available, only K8s, only Podman)
- Asserts correct path selection per configuration
- Asserts cost ordering (cheapest viable path chosen)

**Container spec:** 1 container (provisioning path varies)

### Level 19: Human Gating as Annotation (Compliance)

**Scenario:** SOC2 control deployment with three goals:
- `install-monitoring`: auto-provisions (`HumanGating.NONE`)
- `configure-access-policy`: `#@approval-required` → `HumanGating.PROVISION_ONLY`
- `enable-audit-logging`: auto-provisions

The goal system generates WorkItems for human-gated goals and auto-provisions
the rest. Dependency ordering respects the gating boundary.

**What this proves:** Per-goal governance without code changes. Terraform gates
the entire `terraform apply`, not individual resources. `#@approval-required` is
granular and tracked in the case audit trail.

**Dimension:** `HumanGatingDimension`
- Asserts WorkItem creation for `configure-access-policy`
- Asserts automatic provisioning for ungated goals
- Asserts correct dependency ordering across the gating boundary

**Container spec:** 1 coordinator (compliance controls are provisioned objects, not containers)

### Level 20: Goal-Driven Drift Reconciliation (Deployment)

**Scenario:** A 3-agent fleet is provisioned. One agent's configuration drifts —
its `satisfied-when` probe fails. The goal system detects the unsatisfied goal,
replans with only the drifted agent in scope, and produces a minimal remediation
plan (1 goal, not 3).

**What this proves:** Minimal replanning on drift. `terraform plan` on drift
replans the entire state file. Goal-driven reconciliation replans only the
unsatisfied subgraph — the other 2 agents are untouched.

**Dimension:** `DriftReconciliationDimension`
- Provisions 3-agent fleet, all goals satisfied
- Injects drift on one agent (probe failure)
- Asserts minimal replan (1 goal in remediation, not 3)
- Asserts reconciliation restores satisfied state

**Container spec:** 3 containers (coordinator + 2 fleet members)

### Level 21: Conditional Goals (Compliance)

**Scenario:** Same compliance topology, three framework configurations: SOC2,
GDPR, DORA. Goals use `#@condition(${framework.soc2})`,
`#@condition(${framework.gdpr})`, `#@condition(${framework.dora})`.

SOC2 activates: access controls, audit logging, change management.
GDPR activates: data classification, consent tracking, right-to-erasure.
DORA activates: ICT risk assessment, incident reporting, resilience testing.

**What this proves:** Semantic conditional activation of entire goal subgraphs
from the same YAML definitions. Terraform does this with
`count = var.is_production ? 1 : 0` on individual resources. `#@condition`
activates coherent subgraphs based on domain semantics.

**Dimension:** `ConditionalGoalDimension`
- Parameterized across {soc2, gdpr, dora}
- Asserts correct goal subset activated per framework
- Asserts correct dependency ordering within subgraph
- Asserts no cross-contamination (SOC2 goals absent when running GDPR)

**Container spec:** 1 coordinator

## Part 3: Queue Item Disposition

- **#244** (path traversal hardening): Independent security fix. Orthogonal
  to goal system migration. Handle separately.
- **#245** (Level 16 dimension test): Absorbed. Level 16 gets its dimension
  test as part of this work. Blocker qhorus#528 resolved.
- **#246** (deduplicate playbook resolution): Verify during migration. The
  duplication between `TopologyCompilerService` and `TopologyTestBase` should
  collapse when playbook resolution moves to `GoalPreFlightAdapter`. If
  superseded, close the issue.

## Risk and Failure Modes

**Most likely:** A GoalCompiler does something beyond simple node/dependency
construction — conditional logic, dynamic node generation, domain-specific
graph manipulation. Response: fix the goal system, not work around it.

**Graph shape differences:** `GoalGraphCompiler` may produce different NodeId
naming or dependency ordering than old GoalCompilers. Response: adjust YAML
goals, not test assertions.

**Runtime context at compile time:** `forEach` or `#@condition` may need
runtime values unavailable at compilation. Response: wire `VariableResolver`
SPI for the domain.

## Dependencies

### desiredstate modules consumed

| Module | Artifact | Purpose |
|--------|----------|---------|
| `goal/api` | `casehub-desiredstate-goal-api` | `GoalPlanner`, `GoalDefinition`, `GoalRegistry` |
| `goal/core` | `casehub-desiredstate-goal-core` | `InMemoryGoalRegistry` |
| `goal/yaml` | `casehub-desiredstate-goal-yaml` | `GoalYamlParser`, `GoalDiscovery` |
| `goal/resolver` | `casehub-desiredstate-goal-resolver` | `GoalResolver` (backward chaining + GOAP+) |
| `goal/adapter-ds` | `casehub-desiredstate-goal-adapter` | `GoalGraphCompiler` |
| `goal/adapter-playbook` | `casehub-desiredstate-goal-playbook` | `GoalPreFlightAdapter` |
| `goal/probe` | `casehub-desiredstate-goal-probe` | `ConditionProbeEvaluator` |
| `goal/runtime` | `casehub-desiredstate-goal-runtime` | CDI beans for Quarkus |

### External blockers

None. qhorus#528 (Level 16 blocker) resolved 2026-11-22.

## References

- `InfraGoalDefinitionTest` — proves YAML → planner → compilation path
- `GoalGraphCompiler` (desiredstate goal/adapter-ds) — compilation bridge
- `GoalYamlParser` (desiredstate goal/yaml) — YAML goal parsing with #@ annotations
- `BackwardChainingGoalPlanner` / `GoapGoalPlanner` (desiredstate goal/resolver, goal/planner-goap) — planning strategies
- Annotation reference guide (desiredstate docs/) — all #@ annotations
- casehubio/casehub-ops#244, #245, #246 — existing queue items
- qhorus#528 — Level 16 blocker (closed)
- Topology test levels 01-16 — existing test infrastructure
