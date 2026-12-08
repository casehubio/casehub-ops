# Credential Change Topology Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Spec:** `docs/specs/issue-263-level-credential-change/2026-12-08-credential-change-topology-design.md`
**Focal issue:** #263 — Level credential change topology
**Issue group:** #263

**Goal:** Create a topology test demonstrating co-located lifecycle: when a provider
goal's output changes, the consumer goal cascades through rollback and re-provision.
First test to exercise GoalOutput/ConsumedOutput/ImpactKind.DESTRUCTIVE cascade mechanism.

**Architecture:** Two new goal YAML files (credential-provider, api-registration) declare
outputs and consumed outputs. A new CredentialChangeDimension parses them, verifies the
graph structure (edges, cascade flag), tests planner-level invalidation via satisfaction
predicates, and confirms rollback steps are distinct from achieve steps.

**Tech Stack:** desiredstate-goal-api (GoalYamlParser, GoalResolver, InMemoryGoalRegistry),
JUnit 5 DimensionTest framework, AssertJ.

## Global Constraints

- Goal files use playbook `"1.0"` format with `#@` annotation syntax
- `#@outputs(...)` declares named outputs on a goal
- `#@requires(..., consumes={name:IMPACT})` declares consumed outputs on a requirement
- Dimension classes implement `TestDimension` and declare `requires()` dependencies
- Level tests use `@DimensionTest` annotation with `DeployDimension` as a base

---

## Batch 1: Goal Files and Dimension

### Task 1: Goal YAML files and topology metadata

**Files:**
- Create: `topology-tests/src/test/resources/topologies/use-cases/UC-credential-change/credential-provider.yaml`
- Create: `topology-tests/src/test/resources/topologies/use-cases/UC-credential-change/api-registration.yaml`
- Create: `topology-tests/src/test/resources/topologies/use-cases/UC-credential-change/topology-metadata.yaml`

**Interfaces:**
- Produces: Two goal YAML files loadable via `GoalYamlParser` from classpath path
  `topologies/use-cases/UC-credential-change/credential-provider.yaml` and
  `topologies/use-cases/UC-credential-change/api-registration.yaml`

- [ ] **Step 1: Create credential-provider.yaml**

```yaml
playbook: "1.0"
schema: ops-deployment
---
#@goal(credential-provider)
#@description("API credential provisioned and available")
#@provides(service:credential)
#@outputs(api-credential)

satisfied-when:
  - credential-state:
      name: ${credential.name}
      expected: ACTIVE

achieve:
  - provision-credential:
      name: ${credential.name}
      type: ${credential.type}

rollback:
  - revoke-credential:
      name: ${credential.name}
```

This goal declares `#@outputs(api-credential)` — a named output that consumers can
structurally depend on. When this output changes, consumers with DESTRUCTIVE impact
are invalidated.

- [ ] **Step 2: Create api-registration.yaml**

```yaml
playbook: "1.0"
schema: ops-deployment
---
#@goal(api-registration)
#@description("Service registered with external API using provided credential")
#@requires(credential-provider, consumes={api-credential:DESTRUCTIVE})
#@provides(service:api-registration)

satisfied-when:
  - registration-state:
      api: ${api.name}
      expected: REGISTERED

achieve:
  - register-api:
      api: ${api.name}
      credential: ${credential.name}

rollback:
  - deregister-api:
      api: ${api.name}
      credential: ${credential.name}
```

The `consumes={api-credential:DESTRUCTIVE}` on the `#@requires` annotation creates a
`ConsumedOutput("api-credential", ImpactKind.DESTRUCTIVE)` on the `GoalEdge`, making
`causesCascade()` return `true`.

- [ ] **Step 3: Create topology-metadata.yaml**

```yaml
description: "Credential change — config drift triggers rollback and re-provision via structural dependency"
domain: deployment
prerequisites: "rollback blocks (#256), rollback failure propagation (desiredstate#286)"
```

- [ ] **Step 4: Verify goal files parse correctly**

Run a quick parse check to confirm the YAML is valid and annotations are extracted:

```bash
mvn --batch-mode -o test -pl topology-tests -Dtest=DoesNotExist -DfailIfNoTests=false
```

This just compiles — the actual test comes in Task 2.

- [ ] **Step 5: Commit**

```bash
git add topology-tests/src/test/resources/topologies/use-cases/UC-credential-change/
git commit -m "wip: goal YAML files for credential change topology Refs #263"
```

### Task 2: CredentialChangeDimension and Level22DimensionTest

**Files:**
- Create: `testing/src/main/java/io/casehub/ops/testing/dimension/CredentialChangeDimension.java`
- Create: `topology-tests/src/test/java/io/casehub/ops/topology/env/Level22DimensionTest.java`
- Modify: `topology-tests/src/test/resources/topologies/deployment/INDEX.md`

**Interfaces:**
- Consumes: Goal YAML files from Task 1 at classpath paths
  `topologies/use-cases/UC-credential-change/credential-provider.yaml` and
  `topologies/use-cases/UC-credential-change/api-registration.yaml`
- Produces: `CredentialChangeDimension` class implementing `TestDimension`,
  `Level22DimensionTest` using `@DimensionTest` annotation

- [ ] **Step 1: Write CredentialChangeDimension**

Create `testing/src/main/java/io/casehub/ops/testing/dimension/CredentialChangeDimension.java`:

```java
package io.casehub.ops.testing.dimension;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.desiredstate.goal.ConsumedOutput;
import io.casehub.desiredstate.goal.GoalDefinition;
import io.casehub.desiredstate.goal.GoalEdge;
import io.casehub.desiredstate.goal.GoalOutput;
import io.casehub.desiredstate.goal.ImpactKind;
import io.casehub.desiredstate.goal.InMemoryGoalRegistry;
import io.casehub.desiredstate.goal.ResolvedGoal;
import io.casehub.desiredstate.goal.ResolvedGoalGraph;
import io.casehub.desiredstate.goal.resolver.GoalResolver;
import io.casehub.desiredstate.goal.yaml.GoalYamlParser;
import java.io.InputStream;
import java.util.List;
import java.util.Set;

public class CredentialChangeDimension implements TestDimension {

    @Override
    public String name() { return "credential-change"; }

    @Override
    public Set<String> requires() { return Set.of("deploy"); }

    @Override
    public void execute(ServiceUrls urls, DimensionState state) throws Exception {
        var parser = new GoalYamlParser();
        var registry = new InMemoryGoalRegistry();

        for (String file : List.of("credential-provider.yaml", "api-registration.yaml")) {
            try (InputStream in = getClass().getClassLoader()
                    .getResourceAsStream("topologies/use-cases/UC-credential-change/" + file)) {
                assertThat(in).as("Goal file %s must be on classpath", file).isNotNull();
                registry.register(parser.parse(in).goal());
            }
        }

        var planner = new GoalResolver();

        // --- Correctness: structural dependency detection ---

        GoalDefinition providerGoal = registry.resolve("credential-provider").orElseThrow();
        assertThat(providerGoal.outputs())
                .as("credential-provider must declare api-credential output")
                .extracting(GoalOutput::name)
                .containsExactly("api-credential");

        ResolvedGoalGraph graph = planner.plan("api-registration", registry, goal -> false);

        List<GoalEdge> edges = graph.consumersOf("credential-provider");
        assertThat(edges)
                .as("credential-provider must have a consumer edge to api-registration")
                .hasSize(1);

        GoalEdge edge = edges.getFirst();
        assertThat(edge.child()).isEqualTo("api-registration");
        assertThat(edge.causesCascade())
                .as("Edge with DESTRUCTIVE consumed output must cause cascade")
                .isTrue();

        List<ConsumedOutput> consumed = edge.consumes();
        assertThat(consumed).hasSize(1);
        assertThat(consumed.getFirst().outputName()).isEqualTo("api-credential");
        assertThat(consumed.getFirst().impact()).isEqualTo(ImpactKind.DESTRUCTIVE);

        // --- Ordering: topological order ---

        List<String> resolvedNames = graph.goals().stream()
                .map(ResolvedGoal::name)
                .toList();
        int providerIdx = resolvedNames.indexOf("credential-provider");
        int registrationIdx = resolvedNames.indexOf("api-registration");
        assertThat(providerIdx)
                .as("credential-provider must resolve before api-registration")
                .isLessThan(registrationIdx);

        // --- Audit trail: distinct step names ---

        GoalDefinition registrationGoal = registry.resolve("api-registration").orElseThrow();
        List<String> achieveNames = registrationGoal.achieve().stream()
                .map(s -> s.name()).toList();
        List<String> rollbackNames = registrationGoal.rollback().stream()
                .map(s -> s.name()).toList();

        assertThat(achieveNames)
                .as("api-registration achieve step")
                .containsExactly("register-api");
        assertThat(rollbackNames)
                .as("api-registration rollback step — deregister, not register")
                .containsExactly("deregister-api");
        assertThat(rollbackNames)
                .as("Rollback step names must differ from achieve step names for audit trail clarity")
                .doesNotContainAnyElementsOf(achieveNames);

        // --- Cascade invalidation via planner ---

        // Phase 1: all goals satisfied — nothing to remediate
        ResolvedGoalGraph allSatisfied = planner.plan("api-registration", registry,
                goal -> true);
        assertThat(allSatisfied.unsatisfied())
                .as("When all goals are satisfied, no remediation needed")
                .isEmpty();

        // Phase 2: credential-provider drifts — both goals unsatisfied
        ResolvedGoalGraph providerDrifted = planner.plan("api-registration", registry,
                goal -> !"credential-provider".equals(goal.name()));

        List<String> unsatisfied = providerDrifted.unsatisfied().stream()
                .map(ResolvedGoal::name)
                .toList();
        assertThat(unsatisfied)
                .as("When credential-provider drifts, api-registration must also be invalidated")
                .contains("credential-provider", "api-registration");
    }
}
```

- [ ] **Step 2: Run tests to verify CredentialChangeDimension compiles**

```bash
mvn --batch-mode -o compile -pl testing
```

Expected: BUILD SUCCESS

- [ ] **Step 3: Write Level22DimensionTest**

Create `topology-tests/src/test/java/io/casehub/ops/topology/env/Level22DimensionTest.java`:

```java
package io.casehub.ops.topology.env;

import io.casehub.ops.api.deployment.ApplicationDeploymentTarget;
import io.casehub.ops.testing.dimension.ContainerSpec;
import io.casehub.ops.testing.dimension.CredentialChangeDimension;
import io.casehub.ops.testing.dimension.DeployDimension;
import io.casehub.ops.testing.dimension.DimensionTest;
import io.casehub.ops.testing.env.TargetEnvironment;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.TestTemplate;

import java.util.Map;

@DimensionTest(
        containers = {
                @ContainerSpec(
                        name = "coordinator",
                        image = "localhost/casehubio/casehub-runtime:latest",
                        env = {"role=coordinator"})
        },
        dimensions = {DeployDimension.class, CredentialChangeDimension.class}
)
@Tag("integration-live")
class Level22DimensionTest {

    static ApplicationDeploymentTarget createTarget() {
        return TargetEnvironmentFactory.createTarget(
                TargetEnvironment.current(), Map.of());
    }

    @TestTemplate
    void dimension() {}
}
```

- [ ] **Step 4: Update INDEX.md**

Add Level 22 entry to `topology-tests/src/test/resources/topologies/deployment/INDEX.md`:

```markdown
| 22 | — | OPERATE — Credential Change Cascade | — | Structural dependency cascade — output change triggers rollback and re-provision |
```

Append after the Level 16 row.

- [ ] **Step 5: Compile full project**

```bash
mvn --batch-mode -o compile -pl testing,topology-tests
```

Expected: BUILD SUCCESS

- [ ] **Step 6: Run offline tests**

```bash
mvn --batch-mode -o test -pl topology-tests -Dtest=Level22DimensionTest
```

Note: This test is `@Tag("integration-live")` so it will only run with the
`-Pintegration-live` profile. Without it, the test is excluded and the build
succeeds trivially. The compile check in Step 5 is the primary verification.
To run the actual dimension logic with live containers:

```bash
mvn --batch-mode test -pl topology-tests -Pintegration-live -Dtest=Level22DimensionTest -Dcasehub.topology.allow-image-fallback=true
```

- [ ] **Step 7: Commit**

```bash
git add testing/src/main/java/io/casehub/ops/testing/dimension/CredentialChangeDimension.java
git add topology-tests/src/test/java/io/casehub/ops/topology/env/Level22DimensionTest.java
git add topology-tests/src/test/resources/topologies/deployment/INDEX.md
git commit -m "feat: credential change topology — structural dependency cascade test Refs #263"
```

## Batch 2: Verify

### Task 3: Cross-module build verification

**Files:** None (verification only)

- [ ] **Step 1: Full offline build**

```bash
mvn --batch-mode -o install -DskipTests
```

Expected: BUILD SUCCESS for all modules.

- [ ] **Step 2: Run all topology tests (offline)**

```bash
mvn --batch-mode -o test -pl topology-tests
```

Expected: BUILD SUCCESS, all non-integration-live tests pass.

- [ ] **Step 3: Run app module tests**

```bash
mvn --batch-mode -o test -pl app
```

Expected: BUILD SUCCESS, app tests unaffected by new dimension.

## References

- `docs/specs/issue-263-level-credential-change/2026-12-08-credential-change-topology-design.md` — design spec
- `GoalEdge.causesCascade()`, `ConsumedOutput`, `ImpactKind` — desiredstate-goal-api cascade mechanism
- `GoalYamlParser.resolveOutputs()`, `GoalYamlParser.resolveRequires()` — YAML annotation parsing
- `testing/src/main/java/.../dimension/DriftReconciliationDimension.java` — planner assertion pattern
- `testing/src/main/java/.../dimension/CapabilityResolutionDimension.java` — graph topology assertion pattern
- `testing/src/main/java/.../dimension/MonitoringEscalationDimension.java` — rollback step verification pattern
- `topology-tests/src/test/java/.../env/Level21DimensionTest.java` — most recent Level test for structure reference
- GitHub #263 — focal issue
- GitHub casehubio/casehub-desiredstate#286 — blocker (closed)
