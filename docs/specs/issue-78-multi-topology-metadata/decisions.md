# Design Decisions — #234 Claudony Domain Topology Rewrite

## D1: Redesign scope — full domain-boundary absorption

**Choice:** Absorb pool management, fault recovery, and adaptation rules from the standalone claudony domain into the generic deployment domain. Levels 10/12/14 use `casehub_application`/`pool` with `deploymentTarget: claudony`.
**Alternatives:**
- Pragmatic rewrite — keep claudony_app/claudony_pool, just update images and test pattern. Defers the domain boundary question but creates two parallel paths to deploy to claudony indefinitely.
- Split — file redesign as separate epic, do image-only rewrite for #234. Delays architectural clarity with no functional benefit since the rewrite touches all the same files either way.
**Rationale:** Pool management, fault recovery, and adaptation are not claudony-specific capabilities — they apply to any deployment target. Having them locked in the claudony domain means rebuilding them for every new target. The claudony module already integrates with the deployment domain via `ClaudonyDeploymentTarget` (implements `ApplicationDeploymentTarget`); absorption completes what's already partially done. Note: Levels 10 and 14 are new topology tests (not rewrites of existing tests); Level 12 has existing tests that are rewritten.
**Trade-offs:** Larger change scope. Claudony module loses its standalone domain identity. `CrossDomainCompositionEngine` loses one use case (claudony↔deployment composition) but remains validated by other domains (infra, compliance, iot). Must verify no external consumers depend on `claudony_app`/`claudony_pool` node types directly.
**Sources:** `api/.../ApplicationDeploymentTarget.java`, `claudony/.../ClaudonyNodeProvisioner.java`, `claudony/.../ClaudonyGoalCompiler.java`, `topology-tests/` Level 12
**Exploration:** quick
**Status:** revised

## D2: Pool modeling — use existing deployment `pool` node type

**Choice:** Use the existing `pool` node type already defined in the deployment module (`PoolNodeSpec`). `claudony_pool` absorbs into `pool` — the claudony module provides a `PoolOperations` implementation that bridges to the fleet API.
**Alternatives:**
- Invent a new `casehub_pool` type — duplicates existing infrastructure.
- Pool config embedded on `casehub_application` — conflates single-instance deployment with fleet management.
**Rationale:** The deployment domain already anticipated this need. `PoolNodeSpec` has `agentId`, `backend`, `minActive`/`maxActive`, `scaling`, and `eviction` — infrastructure-richer than `claudony_pool`.
**Gap (from review):** `PoolNodeSpec` lacks a parent-app association field. `claudony_pool` has `appName` because pools are sub-resources of apps in the fleet API. `PoolNodeSpec` needs an `applicationId` field (or equivalent graph-edge mechanism) to link pools to their parent application. This is an enhancement to the existing type.
**Trade-offs:** `backend` field on `PoolNodeSpec` implies independent pool-backend routing. For claudony pools, `backend` should match the parent app's deployment target — it's redundant but consistent with the SPI pattern.
**Sources:** `api/.../deployment/PoolNodeSpec.java`, `deployment/.../PoolProvisionHandler.java`, `deployment/.../PoolDriftChecker.java`, `api/.../claudony/ClaudonyPoolNodeSpec.java`
**Exploration:** quick
**Status:** revised

## D3: Pool SPI — promote and use PoolOperations interface

**Choice:** Promote `PoolOperations` from its current location (nested interface in `PoolProvisionHandler`) to a top-level SPI type in the `api/` module. The claudony module provides a CDI implementation that delegates to `ClaudonyFleetClient`.
**Alternatives:**
- Invent `PoolManagementTarget` interface — duplicates `PoolOperations` which already defines the right operations.
- Extend `ApplicationDeploymentTarget` — violates ISP.
**Rationale:** `PoolOperations` has the right contract shape (getPool/createPool/updatePool/destroyPool). Promoting it to a first-class SPI enables cross-module implementation while validating the contract against a real backend.
**Impedance mismatch (from review):** The `PoolOperations` CRUD contract assumes independent pool lifecycle, but claudony pools are sub-resources of apps — provisioning means get-parent-app, modify pool list, update-app. Concurrent pool operations on the same parent app race on the read-modify-write cycle. The claudony implementation must handle this internally (optimistic locking or serialization). The `PoolOperations` contract should document that implementations may batch operations within a parent resource.
**Depends on:** D2 (pool node type)
**Sources:** `deployment/.../PoolProvisionHandler.java` (nested `PoolOperations`), `claudony/.../ClaudonyFleetClient.java`
**Exploration:** quick
**Status:** revised

## D4: Fault policy — extend existing DeploymentFaultPolicy

**Choice:** Extend the existing `DeploymentFaultPolicy` to include pool-related node types in its `nodeTypes` set. Use the existing `deployment-review` node type for fault escalation (replacing `claudony_review` for absorbed faults). No new fault policy class or generic review node type needed.
**Alternatives:**
- Create a new configurable `DeploymentFaultPolicy` — unnecessary, it already exists with the same `ThresholdFaultPolicy.builder()` pattern as `ClaudonyFaultPolicy`.
- Create a generic `human_review` type — breaks existing per-domain review node pattern (`deployment-review`, `iot-review`, etc.). Each carries domain-specific context.
**Rationale:** `DeploymentFaultPolicy` already uses `ThresholdFaultPolicy` with tier-3 escalation to `deployment-review`. Adding `pool` to its `nodeTypes` set is the only change needed. Per-node YAML-configurable thresholds are out of scope for #234 — the existing build-time threshold configuration is sufficient.
**Sources:** `deployment/.../DeploymentFaultPolicy.java`, `deployment/.../DeploymentReviewSpec.java`, `claudony/.../ClaudonyFaultPolicy.java`
**Exploration:** quick
**Status:** revised (simplified — was over-designed)

## D5: Level 12 adaptation — keep full RAS integration

**Choice:** Preserve the full RAS integration for Level 12 (AdaptationRuleCompiler, LlmTriggerEvaluator, TenantAdaptationState, ActiveSituation). Update adaptation rule templates to produce `casehub_application` nodes instead of `claudony_app` nodes.
**Alternatives:**
- Simplify to generic signal triggers — loses the concrete use case that makes Level 12 compelling.
- Defer Level 12 to a separate issue — unnecessary since the adaptation mechanism is structurally the same.
**Rationale:** Level 12 demonstrates runtime topology mutation driven by intelligent situation assessment. The adaptation rule compiler and `AdaptationRuleSpec` are already in the deployment domain (`io.casehub.ops.api.deployment` and `service/` module) — the only claudony-specific part is the test's use of `ClaudonyAppNodeSpec` as the output type.
**Non-mechanical template rewrite (from review):** `ClaudonyAppNodeSpec` (name, displayName, description, image, config) maps to `CaseHubApplicationSpec` (applicationId, source, image, runtime, config, dependencies, replicas) with different field names and structure. The adaptation rule YAML templates need substantive rewriting, not just a type swap. The LLM config fields (`llm.role`, `llm.domain`, etc.) move to `CaseHubApplicationSpec.config`.
**Sources:** `topology-tests/` Level 12 test, `api/.../deployment/AdaptationRuleSpec.java`, `service/.../AdaptationRuleCompiler.java`
**Exploration:** quick
**Status:** revised (clarified scope)

## D6: Test infrastructure — new DimensionTest dimensions

**Choice:** Create three new dimension classes for the DimensionTest framework: `PoolDimension` (convergence, scaling, self-healing), `FaultDimension` (recovery, escalation), `AdaptationDimension` (RAS-triggered topology mutation). `@ContainerSpec` entries specify the claudony fleet service container; managed apps are deployed by the reconciliation loop through the fleet API.
**Alternatives:**
- Keep manual ReconciliationLoop wiring with `@ServiceCluster` — diverges from the universal runtime test pattern established in Levels 01-09.
**Rationale:** Consistency with the DimensionTest pattern. New dimensions verify domain-specific behavior while reusing the same test infrastructure.
**Timing strategy (from review):** Pool scaling and fault escalation are multi-step processes with intermediate states, unlike the one-shot deploy events in `DeployDimension`/`FleetDimension`. Dimensions need: (1) polling-based convergence assertions with configurable timeout, (2) clear intermediate state checkpoints (e.g. "pool scaling from 2→4: 2 provisioned, 2 pending"), (3) deterministic fault injection (use `FailableClaudonyProvisioner` behind `PoolOperations` to control failure timing). Design details go in the spec.
**Sources:** `topology-tests/.../DimensionTest.java`, existing dimensions, Levels 06-09 tests
**Exploration:** quick
**Status:** revised (added timing strategy)

## D7: Pool declaration pipeline — ops-owned schema with platform bridge

**Choice:** The ops deployment goal compiler reads pool declarations from its own YAML schema (via `DeploymentGoals.pools()`, which already exists). A separate integration bridge maps platform `PoolDeclaration` entries to ops pool YAML — this bridge is an integration concern, not a goal compiler concern.
**Alternatives:**
- Direct compilation from `PoolDeclaration` — creates tight coupling between platform's agent config schema and ops topology compilation. `PoolDeclaration` has 11+ fields; `PoolNodeSpec` shares only 5. Platform schema changes would break ops compilation.
- Keep layers disconnected — misses the architectural story but avoids coupling.
**Rationale:** Ops defines what pool infrastructure looks like (`PoolNodeSpec`). Platform defines what pools apps want (`PoolDeclaration`). The mapping between them is an integration concern — it belongs in a bridge (potentially in the topology YAML itself or a manifest adapter), not in the goal compiler. This respects the boundary rule: ops depends on `casehub-platform-api` for cross-cutting concerns, not for domain-specific type coupling.
**Trade-offs:** Two schemas for similar concepts — but they serve different layers (app config vs infrastructure provisioning) and their field sets are genuinely different.
**Depends on:** D2 (pool node type)
**Sources:** `deployment/.../DeploymentGoals.java`, platform `agent-config-core/.../PoolDeclaration.java`, ops `api/.../deployment/PoolNodeSpec.java`
**Exploration:** quick
**Status:** revised (decoupled from platform schema)

## D8: Claudony module fate — thin SPI implementation provider

**Choice:** The claudony module survives as a thin SPI implementation provider. It retains:
- `ClaudonyDeploymentTarget` (implements `ApplicationDeploymentTarget`)
- `ClaudonyPoolOperations` (new — implements `PoolOperations`, bridges to fleet API)
- `ClaudonyFleetClient` + `HttpClaudonyFleetClient` (fleet API client)
- Fleet-specific types internal to the target implementation

It loses its standalone domain identity:
- `ClaudonyGoalCompiler` — removed (deployment domain's goal compiler handles `pool` nodes)
- `ClaudonyActualStateAdapter` — logic migrates to deployment domain's adapter using `PoolOperations`
- `ClaudonyNodeProvisioner` — pool provisioning logic migrates to `ClaudonyPoolOperations`
- `ClaudonyFaultPolicy` — removed (`DeploymentFaultPolicy` handles pool faults)
- `ClaudonyNodeTypes` — `claudony_app`/`claudony_pool` types deprecated

Both `ClaudonyDeploymentTarget` and `ClaudonyPoolOperations` share the same `ClaudonyFleetClient` instance. Concurrent app/pool operations target the same fleet API — the implementation must handle this (the fleet API's read-modify-write for pools is serialized within `ClaudonyPoolOperations`).
**Sources:** All claudony module files
**Exploration:** quick
**Status:** captured
