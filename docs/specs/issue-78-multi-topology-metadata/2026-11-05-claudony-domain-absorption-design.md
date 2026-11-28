# Design: Claudony Domain Absorption into Deployment Domain

**Issue:** casehubio/casehub-ops#234
**Date:** 2026-11-05
**Scope:** Absorb claudony standalone domain into deployment domain. Complete `pool` node type with production `PoolOperations` implementation. Rewrite/create Levels 10, 12, 14 topology tests using universal runtime.

---

## 1. Problem Statement

The claudony module currently serves two roles:

1. **Deployment target** — `ClaudonyDeploymentTarget` implements `ApplicationDeploymentTarget`, used by Levels 01-09 via `casehub_application` with `deploymentTarget: claudony`
2. **Standalone domain** — its own SPI quad (`ClaudonyGoalCompiler`, `ClaudonyActualStateAdapter`, `ClaudonyNodeProvisioner`, `ClaudonyFaultPolicy`) managing `claudony_app`/`claudony_pool` node types

Role 2 locks pool management, fault recovery, and adaptation into a claudony-specific domain. These capabilities apply to any deployment target — keeping them claudony-specific means rebuilding them for every new target.

The deployment module already has a `pool` node type (`PoolNodeSpec`), a `PoolProvisionHandler`, a `PoolDriftChecker`, and a `PoolOperations` SPI — all designed and prepared with no production implementation. This design completes that infrastructure.

## 2. Architecture After Absorption

### 2.1 Claudony Module — Thin SPI Provider

The claudony module retains:
- `ClaudonyDeploymentTarget` — implements `ApplicationDeploymentTarget` (unchanged)
- `ClaudonyPoolOperations` — **new** — implements `PoolOperations`, bridges to `ClaudonyFleetClient`
- `ClaudonyFleetClient` + `HttpClaudonyFleetClient` — fleet API client (unchanged)

The claudony module loses:
- `ClaudonyGoalCompiler` — deployment domain's goal compiler handles `pool` nodes
- `ClaudonyActualStateAdapter` — deployment domain's adapter queries via `PoolOperations`
- `ClaudonyNodeProvisioner` — pool logic migrates to `ClaudonyPoolOperations`
- `ClaudonyFaultPolicy` — `DeploymentFaultPolicy` handles pool faults
- `claudony_app` / `claudony_pool` node types — replaced by `casehub_application` / `pool`

### 2.2 Pool Infrastructure — Completing Existing SPIs

#### PoolNodeSpec Enhancement

Add `applicationId` field to `PoolNodeSpec` — links pool to parent application. Required because pools are sub-resources of applications in the fleet API (and conceptually in any deployment target):

```java
// PoolNodeSpec — existing fields plus new applicationId
@NodeTypeId("pool")
public record PoolNodeSpec(
    String applicationId,    // NEW — parent casehub_application reference
    String agentId,
    String backend,
    int minActive,
    int maxActive,
    String workingDir,
    WorkingDirPolicy workingDirPolicy,
    PoolScalingSpec scaling,
    EvictionStrategy eviction
) implements DeploymentNodeSpec {
    @Override
    public String nodeId() {
        return applicationId + ":" + agentId + "-pool";
    }
}
```

The `nodeId()` incorporates `applicationId` to prevent collisions when multiple applications declare pools with the same `agentId`. This mirrors `ClaudonyPoolNodeSpec.nodeId()` which scopes by parent: `"claudony_pool:" + appName + ":" + agentId`.

#### Pool Auto-Dependency in Goal Compiler

`DeploymentGoalCompiler` gains a dedicated `compilePoolEntries()` method that adds automatic dependencies from each pool to its parent application node:

```java
private void compilePoolEntries(List<GoalEntry<PoolNodeSpec>> entries,
                                List<DesiredNode> nodes, List<Dependency> deps) {
    for (var entry : entries) {
        var spec = entry.spec();
        var poolId = NodeId.of(spec.nodeId());
        var appId = NodeId.of(spec.applicationId()); // CaseHubApplicationSpec.nodeId() returns applicationId
        nodes.add(new DesiredNode(poolId, spec, HumanGating.NONE));
        deps.add(new Dependency(poolId, appId)); // auto-dependency on parent app
        for (String dep : entry.dependsOn()) {
            deps.add(new Dependency(poolId, NodeId.of(dep))); // user-declared deps additive
        }
    }
}
```

The auto-dependency is additive — any user-declared `dependsOn` entries are also honoured. The dependency target `NodeId.of(spec.applicationId())` matches `CaseHubApplicationSpec.nodeId()` which returns `applicationId`. The existing generic `compileEntries()` call for pools is replaced with `compilePoolEntries(goals.pools(), nodes, dependencies)`.

#### PoolOperations Promotion

Promote `PoolOperations` from nested interface in `PoolProvisionHandler` to a top-level SPI type in the `api/` module. The promoted interface follows the `InfraBackend` CDI pattern established in the infra module:

```java
// api/.../deployment/PoolOperations.java
public interface PoolOperations {
    String backendId();
    Optional<PoolInfo> getPool(String applicationId, String poolId);
    PoolInfo createPool(PoolCreateRequest request);
    PoolInfo updatePool(String applicationId, String poolId, PoolUpdateRequest request);
    void destroyPool(String applicationId, String poolId);
}
```

**CDI resolution:** `PoolProvisionHandler` uses `@Any Instance<PoolOperations>` for runtime dispatch, following the `InfraNodeProvisioner` pattern:

```java
@ApplicationScoped
public class PoolProvisionHandler {
    private final Map<String, PoolOperations> backends;

    @Inject
    public PoolProvisionHandler(@Any Instance<PoolOperations> backends) {
        this.backends = backends.stream()
                .collect(Collectors.toMap(PoolOperations::backendId, b -> b));
    }

    public ProvisionResult provision(PoolNodeSpec spec, ProvisionContext context) {
        var ops = backends.get(spec.backend());
        if (ops == null) {
            return new ProvisionResult.Failed("No PoolOperations for backend: " + spec.backend());
        }
        var existing = ops.getPool(spec.applicationId(), spec.agentId());
        // ...create or update logic using Optional...
    }
}
```

**Contract changes from the nested interface:**
- `getPool()` preserves `Optional<PoolInfo>` — both `PoolProvisionHandler.provision()` and `PoolDriftChecker.check()` depend on `.isEmpty()` for create-vs-update and presence detection
- All methods gain `applicationId` parameter to scope pools under their parent application
- `backendId()` added for runtime backend dispatch
- `PoolCreateRequest` gains `applicationId` field

**Full blast radius of the contract change:**
- `PoolProvisionHandler.provision()` / `deprovision()` — add `applicationId` to all `ops.*()` calls
- `PoolDriftChecker` — gains its own `@Any Instance<PoolOperations>` injection with `Map<String, PoolOperations>` keyed by `backendId()`, mirroring `PoolProvisionHandler`. Resolves the backend from `poolSpec.backend()` in `check()`. The drift checker is a single `@ApplicationScoped` bean registered for ALL `pool` nodes regardless of backend, so it needs its own backend resolution — `DeploymentActualStateAdapter` discovers drift checkers independently of provisioners:

```java
@Inject
public PoolDriftChecker(@Any Instance<PoolOperations> allOps) {
    this.backends = allOps.stream()
            .collect(Collectors.toMap(PoolOperations::backendId, o -> o));
}

@Override
public NodeStatus check(NodeSpec spec, String tenancyId) {
    if (!(spec instanceof PoolNodeSpec poolSpec)) return NodeStatus.UNKNOWN;
    var ops = backends.get(poolSpec.backend());
    if (ops == null) return NodeStatus.UNKNOWN;
    var actual = ops.getPool(poolSpec.applicationId(), poolSpec.agentId());
    // ...drift detection logic...
}
```

- `PoolCreateRequest` — add `applicationId` field
- `PoolUpdateRequest` — unchanged (applicationId is a path parameter, not a payload field)
- `PoolInfo` — unchanged (applicationId is a lookup parameter, not a response field)
- `StubPoolOperations` in `PoolProvisionHandlerTest` — implement `backendId()`, update signatures
- `StubPoolOperations` in `PoolDriftCheckerTest` — implement `backendId()`, update signatures
- `NoOpPoolOperations` in `DeploymentNodeProvisionerTest` — implement `backendId()`, update signatures

#### ClaudonyPoolOperations Implementation

```java
@ApplicationScoped
public class ClaudonyPoolOperations implements PoolOperations {
    private final ClaudonyFleetClient fleetClient;
    private final ConcurrentHashMap<String, ReentrantLock> appLocks = new ConcurrentHashMap<>();

    @Inject
    public ClaudonyPoolOperations(ClaudonyFleetClient fleetClient) {
        this.fleetClient = fleetClient;
    }

    @Override
    public String backendId() { return "claudony"; }

    @Override
    public Optional<PoolInfo> getPool(String applicationId, String poolId) {
        // Read from fleet API — no lock needed for reads
    }

    @Override
    public PoolInfo createPool(PoolCreateRequest request) {
        var lock = appLocks.computeIfAbsent(request.applicationId(), k -> new ReentrantLock());
        lock.lock();
        try {
            // 1. fleetClient.getApp(applicationId)
            // 2. Add pool to app spec's pool list
            // 3. fleetClient.updateApp(applicationId, updatedSpec)
        } finally {
            lock.unlock();
        }
    }
    // updatePool, destroyPool follow the same per-app locking pattern
}
```

**CDI resolution:** `backendId()` returns `"claudony"`, matching `PoolNodeSpec.backend()` in YAML. No `@Named` annotation — the `InfraBackend` pattern uses `@Any Instance<>` with runtime `backendId()` dispatch, not CDI qualifiers.

**Concurrency:** Per-`applicationId` locking via `ConcurrentHashMap<String, ReentrantLock>`. Operations on different applications proceed concurrently; operations on the same application are serialized to prevent read-modify-write races on the parent app spec. Read-only operations (`getPool()`) do not acquire the lock. This is appropriate because the fleet client is a single-process in-JVM client — for a distributed deployment, optimistic concurrency with retry would be the right pattern, but that is not the current architecture.

### 2.3 Fault Policy — One-Line Extension

`DeploymentFaultPolicy` already exists with the same `ThresholdFaultPolicy` pattern as `ClaudonyFaultPolicy`. The only change: add `NodeType.of("pool")` to the existing `nodeTypes` set. Escalation uses the existing `deployment-review` node type.

### 2.4 Adaptation Rules (Level 12)

The adaptation infrastructure (`AdaptationRuleCompiler`, `AdaptationRuleSpec`) is already in the deployment domain (`io.casehub.ops.api.deployment` and `service/` module). The only claudony-specific part is the Level 12 test's use of `ClaudonyAppNodeSpec` as the template output type.

Template rewrite — field mapping:

| ClaudonyAppNodeSpec | CaseHubApplicationSpec |
|---------------------|----------------------|
| `name` | `applicationId` |
| `displayName` | (dropped — not needed for infrastructure) |
| `description` | (dropped) |
| `image` | `image` (universal runtime) |
| `config` (Map) | `config` (Map) — LLM fields preserved |
| — | `deploymentTarget: claudony` (new) |
| — | `replicas: 1` (default) |

The adaptation rule YAML templates need substantive rewriting to target `CaseHubApplicationSpec` fields.

#### AddNodeAction Factory Routing

`AddNodeAction.apply()` currently deserializes template output directly via `mapper.convertValue(resolvedSpec, specClass)`, bypassing `NodeSpecFactoryProvider`. This is a problem for `casehub_application` nodes: `CaseHubApplicationSpec` has `@JsonIgnoreProperties(ignoreUnknown = true)`, so `deploymentTarget` in the template would be silently dropped. The node would deserialize as a bare `CaseHubApplicationSpec` without a `DeploymentApplicationNodeSpec` wrapper, causing it to deploy to the default target instead of claudony.

**Fix:** `AddNodeAction` accepts a `Map<String, NodeSpecFactory>` (populated from `NodeSpecFactoryProvider` implementations) alongside the existing `nodeTypeRegistry`. When a factory exists for the template's node type, use it:

```java
NodeSpec nodeSpec;
NodeSpecFactory factory = nodeSpecFactories.get(spec.template().nodeType());
if (factory != null) {
    nodeSpec = factory.create(resolvedSpec);
} else {
    Class<?> specClass = nodeTypeRegistry.get(spec.template().nodeType());
    nodeSpec = (NodeSpec) mapper.convertValue(resolvedSpec, specClass);
}
```

This routes `casehub_application` templates through `DeploymentNodeSpecFactoryProvider.createCaseHubApplication()`, which extracts `deploymentTarget` from the raw map and wraps the result in `DeploymentApplicationNodeSpec`. The factory lookup is the same pipeline that YAML goal loading uses — adaptation templates get the same routing metadata handling as statically declared nodes.

**Three-level wiring change:** The factory map must flow through the full call chain, since `AdaptationRuleCompiler` is a plain POJO (not CDI) and cannot discover `NodeSpecFactoryProvider` implementations itself:

1. `AddNodeAction` constructor gains a `Map<String, NodeSpecFactory> nodeSpecFactories` parameter (alongside the existing `Map<String, Class<?>> nodeTypeRegistry`)
2. `AdaptationRule.fromSpecs()` gains a `Map<String, NodeSpecFactory> nodeSpecFactories` parameter and passes it through to `new AddNodeAction(a, effectiveNodeTypeRegistry, nodeSpecFactories, mapper)`:

```java
public static List<AdaptationRule> fromSpecs(
        List<AdaptationRuleSpec> specs,
        GoalCompiler<DeploymentGoals> compiler,
        ObjectMapper mapper,
        DesiredStateGraphFactory factory,
        Map<String, Class<? extends NodeSpec>> nodeTypeRegistry,
        Map<String, Class<?>> crossDomainNodeTypeRegistry,
        Map<String, NodeSpecFactory> nodeSpecFactories) { ... }
```

3. `AdaptationRuleCompiler.compile()` gains a `Map<String, NodeSpecFactory> nodeSpecFactories` parameter:

```java
public List<AdaptationRule> compile(
        Map<String, Object> rawYaml,
        Map<String, Class<?>> nodeTypeRegistry,
        DesiredStateGraphFactory factory,
        Map<String, NodeSpecFactory> nodeSpecFactories) { ... }
```

The caller supplies the factory map. In production code (CDI context), the caller collects `NodeSpecFactoryProvider.provide()` entries. In tests, the factory map is constructed manually:

```java
var factories = new DeploymentNodeSpecFactoryProvider().provide();
// returns Map.of("casehub_application", this::createCaseHubApplication)
```

Existing overloads of `fromSpecs()` (without the factory map parameter) pass `null` for backwards compatibility — `AddNodeAction` falls back to the direct `mapper.convertValue()` path when no factory is found, preserving existing behaviour for callers that don't need routing metadata.

### 2.5 Pool Declaration Pipeline

The ops deployment goal compiler reads pool declarations from its own YAML schema via `DeploymentGoals.pools()`. Platform's `PoolDeclaration` and ops's `PoolNodeSpec` serve different layers:

| Concern | Platform (`PoolDeclaration`) | Ops (`PoolNodeSpec`) |
|---------|------|------|
| Layer | App config — what the app wants | Infrastructure — what to provision |
| Fields | 11+ (including salience, clearing, maxPromptTokens) | 9 (infrastructure-focused: scaling, eviction) |
| Scope | Local session pools | Remote fleet instances |

The mapping between them is an integration concern. If needed, a manifest adapter translates `PoolDeclaration` entries into ops pool YAML. This bridge does NOT live in the goal compiler — it respects the boundary rule that ops depends on platform-api for cross-cutting concerns, not for domain-specific type coupling.

For #234, topology test YAMLs declare pool nodes directly. The manifest adapter bridge is future work.

## 3. Topology Test Design

### 3.1 Level 10 — Pool Deployment (NEW)

**Demonstrates:** The deployment domain manages a pool of interchangeable instances with auto-scaling and self-healing.

**YAML topology:**
```yaml
nodes:
  platform:
    type: casehub_application
    spec:
      applicationId: platform
      image: casehubio/casehub-runtime:latest
      deploymentTarget: claudony
      config:
        role: platform

  platform-pool:
    type: pool
    dependsOn: [platform]
    spec:
      applicationId: platform
      agentId: analyst
      backend: claudony
      minActive: 2
      maxActive: 5
```

Note: the YAML frontend (`TopologyCompilerService` → `YamlGraphRecorder`) extracts dependencies exclusively from the YAML `dependsOn` field — it has no pool-specific auto-dependency injection. The `compilePoolEntries()` auto-dependency (§2.2) only applies in the `DeploymentGoalCompiler` path (domain-specific YAML). Topology test YAMLs compiled via the YAML frontend require explicit `dependsOn` to order pool provisioning after the parent application. Without it, the pool node could attempt provisioning before the parent app exists, causing `PoolOperations.createPool()` to fail.

**Test class:** `Level10DimensionTest` with `@DimensionTest`
- `@ContainerSpec`: claudony fleet service container
- Dimensions: `DeployDimension`, `PoolDimension`

**PoolDimension verifies:**
1. Convergence — instances reach `minActive` within timeout
2. Scale up — update `maxActive`, inject load signal, verify new instances
3. Self-healing — kill an instance, verify replacement spins up
4. Scale down — reduce `minActive`, verify surplus instances drained

### 3.2 Level 12 — Ad-hoc LLM Deployer (REWRITE)

**Demonstrates:** Runtime topology mutation driven by RAS situation assessment — autonomous specialist LLM deployment.

**YAML topology:**
```yaml
nodes:
  base-llm:
    type: casehub_application
    spec:
      applicationId: base-analyst
      image: casehubio/casehub-runtime:latest
      deploymentTarget: claudony
      config:
        role: analyst
        llm.capability: general

data:
  specialist-catalog:
    # ... specialist definitions
  adaptation-rules:
    # ... RAS trigger rules producing casehub_application nodes
```

**Test class:** `Level12DimensionTest` with `@DimensionTest`
- `@ContainerSpec`: claudony fleet service container
- Dimensions: `DeployDimension`, `AdaptationDimension`

**AdaptationDimension verifies:**
1. Base deployment — base LLM running
2. Situation injection — inject RAS `ActiveSituation`
3. Rule evaluation — `LlmTriggerEvaluator` fires, `AdaptationRuleCompiler` produces new `casehub_application` node
4. Specialist deployment — specialist app deployed via reconciliation
5. Situation resolution — situation cleared, specialist deprovisioned

### 3.3 Level 14 — Fault Recovery (NEW)

**Demonstrates:** Automatic fault detection, recovery, and escalation for managed pools.

**YAML topology:** Same as Level 10 (pool deployment, including explicit `dependsOn: [platform]` on pool nodes) plus fault policy configuration.

**Test class:** `Level14DimensionTest` with `@DimensionTest`
- `@ContainerSpec`: claudony fleet service container
- Dimensions: `DeployDimension`, `PoolDimension`, `FaultDimension`

**FaultDimension verifies:**
1. Fault injection — provisioning failure via test double behind `PoolOperations`
2. Automatic retry — reconciliation retries provisioning
3. Recovery — failure clears, instance healthy
4. Escalation — after threshold (3 failures), `deployment-review` node appears
5. Continuity — other pool members remain healthy during fault recovery

### 3.4 Timing Strategy for Pool/Fault Dimensions

Pool scaling and fault escalation are multi-step processes, unlike one-shot deploy events:

1. **Polling-based convergence assertions** — dimensions poll actual state via `PoolOperations.getPool()` with configurable timeout and backoff
2. **Intermediate state checkpoints** — assertions verify each stage ("pool scaling 2→4: 2 provisioned, 2 pending") before asserting final state
3. **Deterministic fault injection** — `FailablePoolOperations` test double wraps real `ClaudonyPoolOperations`, controlling failure timing per-call. This replaces `FailableClaudonyProvisioner` at the `PoolOperations` layer.
4. **Timeout budget** — each dimension declares a max duration. The test framework fails clearly if convergence doesn't occur within budget.

## 4. Migration Path

### Phase 1: Infrastructure (deployment module)
1. Add `applicationId` to `PoolNodeSpec`, update `nodeId()` to `applicationId + ":" + agentId + "-pool"`
2. Promote `PoolOperations` to top-level SPI in `api/` with `backendId()` method and `Optional<PoolInfo>` return type
3. Update `PoolProvisionHandler`:
   - Change injection from `PoolOperations` to `@Any Instance<PoolOperations>`
   - Build `Map<String, PoolOperations>` keyed by `backendId()`
   - Thread `applicationId` through all `ops.*()` calls in `provision()` and `deprovision()`
4. Update `PoolDriftChecker`:
   - Change injection from `PoolProvisionHandler.PoolOperations` to `@Any Instance<PoolOperations>`
   - Build `Map<String, PoolOperations>` keyed by `backendId()` at construction
   - Resolve backend from `poolSpec.backend()` in `check()`
   - Pass `applicationId` from `PoolNodeSpec` through `ops.getPool()` call
5. Update `PoolCreateRequest` — add `applicationId` field
6. Update test stubs — `StubPoolOperations` (both), `NoOpPoolOperations`: implement `backendId()`, update signatures
7. Add `pool` to `DeploymentFaultPolicy.nodeTypes`
8. Add `compilePoolEntries()` to `DeploymentGoalCompiler` for pool auto-dependency on parent application
9. Update `AddNodeAction`, `AdaptationRule.fromSpecs()`, and `AdaptationRuleCompiler.compile()` to accept `Map<String, NodeSpecFactory>` for factory-routed deserialization (three-level wiring change)

### Phase 2: Claudony SPI Implementation
10. Create `ClaudonyPoolOperations` implementing `PoolOperations` with `backendId()` returning `"claudony"` and per-`applicationId` locking
11. Wire read-modify-write on parent app spec via `ClaudonyFleetClient`

### Phase 3: Topology Tests
12. Create Level 10 topology YAML and `Level10DimensionTest`
13. Create `PoolDimension`
14. Rewrite Level 12 topology YAML and test to use `casehub_application`
15. Create `AdaptationDimension`
16. Create Level 14 topology YAML and `Level14DimensionTest`
17. Create `FaultDimension` with `FailablePoolOperations`

### Phase 4: Claudony Cleanup

Remove all claudony domain classes (production and test). Complete inventory:

**SPI Quad + supporting runtime classes (`claudony/src/main/`):**
13. `ClaudonyGoalCompiler` — standalone domain goal compiler
14. `ClaudonyActualStateAdapter` — standalone domain actual state adapter
15. `ClaudonyFaultPolicy` — standalone domain fault policy
16. `ClaudonyNodeProvisioner` — pool/app provisioning logic (pool logic migrated to `ClaudonyPoolOperations`)
17. `ClaudonyEventSource` — standalone domain event source (dead after domain removal)
18. `ClaudonyGoalLoader` — YAML goal loader for claudony domain (dead after compiler removal)
19. `ClaudonyNodeSpecFactoryProvider` — registers `claudony_app`/`claudony_pool` with YAML frontend (must remove to prevent dangling factory registrations)

**API types (`api/src/main/`):**
20. `ClaudonyGoals` — goals record consumed by the removed compiler
21. `ClaudonyGoalEntry` — goal entry type for claudony-specific goals
22. `ClaudonyNodeSpec` — sealed interface parent of the removed node types
23. `ClaudonyAppNodeSpec` — deprecated app node spec (dead code — no provisioner handles it)
24. `ClaudonyPoolNodeSpec` — deprecated pool node spec (dead code)
25. `ClaudonyNodeTypes` — constants referencing the deprecated node types
26. `ClaudonyReviewSpec` — review node spec for the removed fault policy

**Test classes (`claudony/src/test/`, `topology-tests/src/test/`):**
27. All test classes for the above production classes
28. `Level12YamlRuleIntegrationTest` — old Level 12 test (rewritten)
29. `ClaudonyNodeProvisioner` in topology-tests (test double for integration tests)

All removals are outright deletions, not deprecations. This platform has no external consumers. After removing the SPI Quad, these types are dead code — no compiler produces them, no provisioner handles them. Keeping dead types that look like a live API creates a false promise of functionality.

### Phase 5: Documentation and ADR

30. Create ADR-0004 ("Claudony domain absorption into deployment domain") or update ADR-0003 status to "Superseded by this spec." Record what changed: the deployment domain now has pool infrastructure (`PoolNodeSpec`, `PoolProvisionHandler`, `PoolDriftChecker`, `PoolOperations`) that didn't exist when ADR-0003 was written. Pool management is target-agnostic infrastructure, not a claudony-specific concern.
31. Update `docs/guides/consumer-guide.md`: remove dual-pattern documentation (§ "Two Patterns"), remove conflict warning ("Do not declare the same app in both patterns"), document pool declaration via deployment domain's `PoolNodeSpec`
32. Update `ARC42STORIES.MD`: revise claudony module description from "declarative app/pool lifecycle via fleet API" to "thin SPI provider — `ClaudonyDeploymentTarget` + `ClaudonyPoolOperations` + fleet client." Update §4 type strategy selection to remove `ClaudonyNodeSpec` sealed hierarchy reference
33. Update `docs/adr/INDEX.md` to reflect ADR-0003 status change and add ADR-0004 if created

## 5. Out of Scope

- Platform `PoolDeclaration` → ops `PoolNodeSpec` manifest adapter bridge (future integration work)
- Per-node YAML-configurable fault thresholds (existing build-time configuration is sufficient)
- `CrossDomainCompositionEngine` changes (other domains still exercise it)

## References

- `api/.../deployment/PoolNodeSpec.java` — existing pool node spec
- `deployment/.../PoolProvisionHandler.java` — existing pool handler with nested `PoolOperations`
- `deployment/.../PoolDriftChecker.java` — existing pool drift checker
- `deployment/.../DeploymentFaultPolicy.java` — existing fault policy
- `deployment/.../DeploymentReviewSpec.java` — existing review node type
- `api/.../deployment/AdaptationRuleSpec.java` — adaptation rules already in deployment domain
- `service/.../AdaptationRuleCompiler.java` — adaptation compiler already in service module
- `claudony/.../ClaudonyNodeProvisioner.java` — pool provisioning logic to migrate
- `claudony/.../ClaudonyDeploymentTarget.java` — survives as `ApplicationDeploymentTarget` impl
- `claudony/.../ClaudonyFleetClient.java` — fleet API client (unchanged)
- `topology-tests/.../Level12YamlRuleIntegrationTest.java` — existing Level 12 test to rewrite
- platform `agent-config-core/.../PoolDeclaration.java` — platform pool declaration (for context)
- casehubio/casehub-ops#234 — tracking issue
- casehubio/casehub-ops#226 — parent epic (universal runtime rewrite)
