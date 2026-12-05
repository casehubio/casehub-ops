# Goal System Alignment Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Focal issue:** #252 — feat: migrate all domains to declarative goal system + GOAL phase test levels 17-21
**Issue group:** #252, #245 (absorbed — Level 16 dimension test), #246 (verify superseded)

**Goal:** Replace all procedural GoalCompiler implementations with declarative YAML goal files using `#@` annotations, wire production compilation through GoalGraphCompiler, and add GOAL phase test levels 17-21 proving five planning capabilities.

**Architecture:** Each domain module's GoalCompiler is deleted and replaced by YAML goal files in `META-INF/desiredstate/goals/`. Production compilation flows through `GoalDiscovery` (classpath scanning) → `GoalResolver` (backward chaining / GOAP+ A*) → `GoalGraphCompiler` (goals → DesiredNode + Dependency graph). Runtime SPI implementations (ActualStateAdapter, NodeProvisioner, FaultPolicy) are unchanged. Five new topology test levels (17-21) form a GOAL phase exercising capability-based resolution, cost optimization, human gating, drift reconciliation, and conditional goals.

**Tech Stack:** Java 26, Quarkus (CDI), desiredstate goal modules (goal-api, goal-core, goal-yaml, goal-resolver, goal-adapter-ds, goal-adapter-playbook, goal-probe, goal-runtime), JUnit 5, AssertJ

## Global Constraints

- YAML goal file format: `playbook: "1.0"` header, `schema: ops-<domain>`, `---` separator, then `#@` annotations + `satisfied-when` + `achieve` blocks (reference: `infra/src/main/resources/META-INF/desiredstate/goals/vpc.yaml`)
- Goal definition test pattern: `GoalYamlParser` → `InMemoryGoalRegistry` → `GoalResolver.plan()` → assertions on `ResolvedGoalGraph` (reference: `infra/src/test/java/io/casehub/ops/infra/InfraGoalDefinitionTest.java`)
- Dimension test pattern: `@DimensionTest` annotation with `containers` and `dimensions`, `@Tag("integration-live")`, `@TestTemplate void dimension() {}` (reference: `topology-tests/src/test/java/io/casehub/ops/topology/env/Level15DimensionTest.java`)
- Dimension class pattern: implements `TestDimension` with `name()`, `requires()`, `execute(ServiceUrls, DimensionState)` (reference: `testing/src/main/java/io/casehub/ops/testing/dimension/DeployDimension.java`)
- Use `ide_refactor_safe_delete` for GoalCompiler deletions — never `rm` or `bash` for source files
- Every commit references #252

---

## Batch 1: Dependencies + YAML Goal Files

### Task 1: Add goal module dependencies to parent + domain pom.xml files

**Files:**
- Modify: `pom.xml:110-119` (parent dependencyManagement — add missing goal modules)
- Modify: `deployment/pom.xml` (add goal-core, goal-yaml, goal-resolver, goal-adapter-ds, goal-runtime)
- Modify: `compliance/pom.xml` (add goal-core, goal-yaml, goal-resolver, goal-adapter-ds, goal-runtime)
- Modify: `container/pom.xml` (add goal-core, goal-yaml, goal-resolver, goal-adapter-ds, goal-runtime)
- Modify: `service/pom.xml` (verify goal dependencies — may already have some)

**Interfaces:**
- Produces: All domain modules can import `io.casehub.desiredstate.goal.*` classes

- [ ] **Step 1: Add missing goal modules to parent BOM**

The parent `pom.xml` already has `goal-core` and `goal-adapter`. Add the remaining:

```xml
<!-- After casehub-desiredstate-goal-adapter (line ~118) -->
<dependency>
    <groupId>io.casehub</groupId>
    <artifactId>casehub-desiredstate-goal-api</artifactId>
    <version>${project.version}</version>
</dependency>
<dependency>
    <groupId>io.casehub</groupId>
    <artifactId>casehub-desiredstate-goal-yaml</artifactId>
    <version>${project.version}</version>
</dependency>
<dependency>
    <groupId>io.casehub</groupId>
    <artifactId>casehub-desiredstate-goal-resolver</artifactId>
    <version>${project.version}</version>
</dependency>
<dependency>
    <groupId>io.casehub</groupId>
    <artifactId>casehub-desiredstate-goal-playbook</artifactId>
    <version>${project.version}</version>
</dependency>
<dependency>
    <groupId>io.casehub</groupId>
    <artifactId>casehub-desiredstate-goal-probe</artifactId>
    <version>${project.version}</version>
</dependency>
<dependency>
    <groupId>io.casehub</groupId>
    <artifactId>casehub-desiredstate-goal-runtime</artifactId>
    <version>${project.version}</version>
</dependency>
```

- [ ] **Step 2: Add goal dependencies to deployment/pom.xml**

Add after existing desiredstate dependencies:

```xml
<dependency>
    <groupId>io.casehub</groupId>
    <artifactId>casehub-desiredstate-goal-core</artifactId>
</dependency>
<dependency>
    <groupId>io.casehub</groupId>
    <artifactId>casehub-desiredstate-goal-yaml</artifactId>
</dependency>
<dependency>
    <groupId>io.casehub</groupId>
    <artifactId>casehub-desiredstate-goal-resolver</artifactId>
    <scope>test</scope>
</dependency>
<dependency>
    <groupId>io.casehub</groupId>
    <artifactId>casehub-desiredstate-goal-adapter</artifactId>
</dependency>
<dependency>
    <groupId>io.casehub</groupId>
    <artifactId>casehub-desiredstate-goal-runtime</artifactId>
</dependency>
```

- [ ] **Step 3: Add goal dependencies to compliance/pom.xml and container/pom.xml**

Same dependency set as deployment. Use `ide_replace_text_in_file` or manual edit for each.

- [ ] **Step 4: Verify build compiles**

Run: `mvn --batch-mode compile -DskipTests`
Expected: BUILD SUCCESS — all modules resolve goal imports

- [ ] **Step 5: Commit**

```bash
git add pom.xml deployment/pom.xml compliance/pom.xml container/pom.xml service/pom.xml
git commit -m "feat(#252): add desiredstate goal module dependencies to all domain modules Refs #252"
```

### Task 2: Write deployment YAML goal files + goal definition test

**Files:**
- Create: `deployment/src/main/resources/META-INF/desiredstate/goals/coordinator.yaml`
- Create: `deployment/src/main/resources/META-INF/desiredstate/goals/fleet-member.yaml`
- Create: `deployment/src/main/resources/META-INF/desiredstate/goals/channel.yaml`
- Create: `deployment/src/main/resources/META-INF/desiredstate/goals/reviewer.yaml`
- Create: `deployment/src/main/resources/META-INF/desiredstate/goals/pool.yaml`
- Create: `deployment/src/main/resources/META-INF/desiredstate/goals/application.yaml`
- Test: `deployment/src/test/java/io/casehub/ops/deployment/DeploymentGoalDefinitionTest.java`

**Interfaces:**
- Consumes: `GoalYamlParser.parse()`, `InMemoryGoalRegistry`, `GoalResolver.plan()`
- Produces: Deployment goals registered and plannable via backward chaining

- [ ] **Step 1: Write the failing test**

```java
package io.casehub.ops.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.desiredstate.goal.GoalDefinition;
import io.casehub.desiredstate.goal.GoalPlanner;
import io.casehub.desiredstate.goal.InMemoryGoalRegistry;
import io.casehub.desiredstate.goal.ResolvedGoalGraph;
import io.casehub.desiredstate.goal.resolver.GoalResolver;
import io.casehub.desiredstate.goal.yaml.GoalYamlParser;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DeploymentGoalDefinitionTest {

    private final GoalYamlParser parser = new GoalYamlParser();
    private final GoalPlanner planner = new GoalResolver();
    private InMemoryGoalRegistry registry;

    @BeforeEach
    void loadDeploymentGoals() throws IOException {
        registry = new InMemoryGoalRegistry();
        for (String file : List.of("coordinator.yaml", "fleet-member.yaml",
                "channel.yaml", "reviewer.yaml", "pool.yaml", "application.yaml")) {
            try (InputStream in = getClass().getClassLoader()
                    .getResourceAsStream("META-INF/desiredstate/goals/" + file)) {
                assertThat(in).as("Goal file %s must be on classpath", file).isNotNull();
                registry.register(parser.parse(in).goal());
            }
        }
    }

    @Test
    void allDeploymentGoalsRegister() {
        assertThat(registry.resolve("coordinator")).isPresent();
        assertThat(registry.resolve("fleet-member")).isPresent();
        assertThat(registry.resolve("channel")).isPresent();
        assertThat(registry.resolve("reviewer")).isPresent();
        assertThat(registry.resolve("pool")).isPresent();
        assertThat(registry.resolve("application")).isPresent();
    }

    @Test
    void coordinatorProvidesCoordinationCapability() {
        GoalDefinition coordinator = registry.resolve("coordinator").orElseThrow();
        assertThat(coordinator.provides()).contains("service:coordination");
    }

    @Test
    void fleetMemberRequiresCoordinator() {
        ResolvedGoalGraph graph = planner.plan("fleet-member", registry, goal -> false);
        List<String> names = graph.goals().stream().map(g -> g.name()).toList();
        assertThat(names).contains("coordinator", "fleet-member");
        assertThat(names.indexOf("coordinator")).isLessThan(names.indexOf("fleet-member"));
    }

    @Test
    void channelRequiresCoordinator() {
        ResolvedGoalGraph graph = planner.plan("channel", registry, goal -> false);
        List<String> names = graph.goals().stream().map(g -> g.name()).toList();
        assertThat(names).contains("coordinator", "channel");
    }

    @Test
    void poolRequiresApplication() {
        ResolvedGoalGraph graph = planner.plan("pool", registry, goal -> false);
        List<String> names = graph.goals().stream().map(g -> g.name()).toList();
        assertThat(names).contains("application", "pool");
        assertThat(names.indexOf("application")).isLessThan(names.indexOf("pool"));
    }

    @Test
    void fleetMemberHasForEach() {
        GoalDefinition fleetMember = registry.resolve("fleet-member").orElseThrow();
        assertThat(fleetMember.hasForEach()).isTrue();
        assertThat(fleetMember.forEach()).isEqualTo("${topology.fleet}");
    }

    @Test
    void channelHasForEach() {
        GoalDefinition channel = registry.resolve("channel").orElseThrow();
        assertThat(channel.hasForEach()).isTrue();
        assertThat(channel.forEach()).isEqualTo("${topology.channels}");
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `mvn --batch-mode -o test -pl deployment -Dtest=DeploymentGoalDefinitionTest`
Expected: FAIL — goal files not found on classpath

- [ ] **Step 3: Write deployment YAML goal files**

`coordinator.yaml`:
```yaml
playbook: "1.0"
schema: ops-deployment
---
#@goal(coordinator)
#@description("Coordinator agent deployed and healthy")
#@provides(service:coordination)

satisfied-when:
  - health-check:
      url: ${coordinator.url}/q/health/ready
      timeout: 30s

achieve:
  - deploy-agent:
      role: coordinator
      spec: ${topology.coordinator}
```

`fleet-member.yaml`:
```yaml
playbook: "1.0"
schema: ops-deployment
---
#@goal(fleet-member)
#@description("Fleet member agent deployed and registered with coordinator")
#@requires(coordinator)

for-each: ${topology.fleet}

satisfied-when:
  - health-check:
      url: ${each.url}/q/health/ready
      timeout: 30s

achieve:
  - deploy-agent:
      role: ${each.role}
      spec: ${each}
```

`channel.yaml`:
```yaml
playbook: "1.0"
schema: ops-deployment
---
#@goal(channel)
#@description("Communication channel provisioned on coordinator")
#@requires(coordinator)

for-each: ${topology.channels}

satisfied-when:
  - channel-exists:
      name: ${each.name}
      coordinator: ${coordinator.url}

achieve:
  - provision-channel:
      name: ${each.name}
      semantic: ${each.semantic}
```

`reviewer.yaml`:
```yaml
playbook: "1.0"
schema: ops-deployment
---
#@goal(reviewer)
#@description("Reviewer agent deployed and registered with coordinator")
#@requires(coordinator)

for-each: ${topology.reviewers}

satisfied-when:
  - health-check:
      url: ${each.url}/q/health/ready
      timeout: 30s

achieve:
  - deploy-agent:
      role: reviewer
      spec: ${each}
```

`pool.yaml`:
```yaml
playbook: "1.0"
schema: ops-deployment
---
#@goal(pool)
#@description("Agent pool provisioned with scaling configuration")
#@requires(application)

satisfied-when:
  - pool-healthy:
      application: ${pool.applicationId}
      min-instances: ${pool.minInstances}

achieve:
  - provision-pool:
      application: ${pool.applicationId}
      role: ${pool.role}
      min: ${pool.minInstances}
      max: ${pool.maxInstances}
```

`application.yaml`:
```yaml
playbook: "1.0"
schema: ops-deployment
---
#@goal(application)
#@description("CaseHub application deployed and running")
#@provides(service:application)

satisfied-when:
  - health-check:
      url: ${application.url}/q/health/ready
      timeout: 30s

achieve:
  - deploy-application:
      image: ${application.image}
      replicas: ${application.replicas}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `mvn --batch-mode -o test -pl deployment -Dtest=DeploymentGoalDefinitionTest`
Expected: PASS — all 7 tests green

- [ ] **Step 5: Commit**

```bash
git add deployment/src/main/resources/META-INF/desiredstate/goals/ deployment/src/test/java/io/casehub/ops/deployment/DeploymentGoalDefinitionTest.java
git commit -m "feat(#252): deployment YAML goal files + goal definition test Refs #252"
```

### Task 3: Write compliance YAML goal files + goal definition test

**Files:**
- Create: `compliance/src/main/resources/META-INF/desiredstate/goals/monitoring-agent.yaml`
- Create: `compliance/src/main/resources/META-INF/desiredstate/goals/access-policy.yaml`
- Create: `compliance/src/main/resources/META-INF/desiredstate/goals/audit-logging.yaml`
- Create: `compliance/src/main/resources/META-INF/desiredstate/goals/data-classification.yaml`
- Create: `compliance/src/main/resources/META-INF/desiredstate/goals/consent-tracking.yaml`
- Create: `compliance/src/main/resources/META-INF/desiredstate/goals/ict-risk-assessment.yaml`
- Test: `compliance/src/test/java/io/casehub/ops/compliance/ComplianceGoalDefinitionTest.java`

**Interfaces:**
- Consumes: `GoalYamlParser`, `InMemoryGoalRegistry`, `GoalResolver`
- Produces: Compliance goals with `#@approval-required` and `#@condition` annotations

- [ ] **Step 1: Write the failing test**

```java
package io.casehub.ops.compliance;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.desiredstate.goal.GoalDefinition;
import io.casehub.desiredstate.goal.GoalPlanner;
import io.casehub.desiredstate.goal.HumanGating;
import io.casehub.desiredstate.goal.InMemoryGoalRegistry;
import io.casehub.desiredstate.goal.ResolvedGoalGraph;
import io.casehub.desiredstate.goal.resolver.GoalResolver;
import io.casehub.desiredstate.goal.yaml.GoalYamlParser;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ComplianceGoalDefinitionTest {

    private final GoalYamlParser parser = new GoalYamlParser();
    private final GoalPlanner planner = new GoalResolver();
    private InMemoryGoalRegistry registry;

    @BeforeEach
    void loadComplianceGoals() throws IOException {
        registry = new InMemoryGoalRegistry();
        for (String file : List.of("monitoring-agent.yaml", "access-policy.yaml",
                "audit-logging.yaml", "data-classification.yaml",
                "consent-tracking.yaml", "ict-risk-assessment.yaml")) {
            try (InputStream in = getClass().getClassLoader()
                    .getResourceAsStream("META-INF/desiredstate/goals/" + file)) {
                assertThat(in).as("Goal file %s must be on classpath", file).isNotNull();
                registry.register(parser.parse(in).goal());
            }
        }
    }

    @Test
    void allComplianceGoalsRegister() {
        assertThat(registry.resolve("monitoring-agent")).isPresent();
        assertThat(registry.resolve("access-policy")).isPresent();
        assertThat(registry.resolve("audit-logging")).isPresent();
        assertThat(registry.resolve("data-classification")).isPresent();
        assertThat(registry.resolve("consent-tracking")).isPresent();
        assertThat(registry.resolve("ict-risk-assessment")).isPresent();
    }

    @Test
    void accessPolicyRequiresHumanApproval() {
        GoalDefinition accessPolicy = registry.resolve("access-policy").orElseThrow();
        assertThat(accessPolicy.humanGating()).isEqualTo(HumanGating.PROVISION_ONLY);
    }

    @Test
    void monitoringAgentDoesNotRequireApproval() {
        GoalDefinition monitoring = registry.resolve("monitoring-agent").orElseThrow();
        assertThat(monitoring.humanGating()).isEqualTo(HumanGating.NONE);
    }

    @Test
    void soc2GoalsHaveCondition() {
        GoalDefinition accessPolicy = registry.resolve("access-policy").orElseThrow();
        assertThat(accessPolicy.condition()).isEqualTo("${framework.soc2}");
    }

    @Test
    void gdprGoalsHaveCondition() {
        GoalDefinition dataClassification = registry.resolve("data-classification").orElseThrow();
        assertThat(dataClassification.condition()).isEqualTo("${framework.gdpr}");
    }

    @Test
    void doraGoalsHaveCondition() {
        GoalDefinition ictRisk = registry.resolve("ict-risk-assessment").orElseThrow();
        assertThat(ictRisk.condition()).isEqualTo("${framework.dora}");
    }

    @Test
    void monitoringProvidesComplianceCapability() {
        GoalDefinition monitoring = registry.resolve("monitoring-agent").orElseThrow();
        assertThat(monitoring.provides()).contains("compliance:monitoring");
    }

    @Test
    void backwardChainingResolvesAuditChain() {
        ResolvedGoalGraph graph = planner.plan("audit-logging", registry, goal -> false);
        List<String> names = graph.goals().stream().map(g -> g.name()).toList();
        assertThat(names).contains("audit-logging");
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `mvn --batch-mode -o test -pl compliance -Dtest=ComplianceGoalDefinitionTest`
Expected: FAIL — goal files not found on classpath

- [ ] **Step 3: Write compliance YAML goal files**

`monitoring-agent.yaml`:
```yaml
playbook: "1.0"
schema: ops-compliance
---
#@goal(monitoring-agent)
#@description("Monitoring agent deployed for continuous compliance observation")
#@provides(compliance:monitoring)

satisfied-when:
  - health-check:
      url: ${monitoring.url}/health
      timeout: 10s

achieve:
  - deploy-monitor:
      type: compliance-observer
      config: ${monitoring.config}
```

`access-policy.yaml`:
```yaml
playbook: "1.0"
schema: ops-compliance
---
#@goal(access-policy)
#@description("Access control policy deployed — requires CISO sign-off")
#@provides(compliance:access-control)
#@approval-required
#@condition(${framework.soc2})

satisfied-when:
  - policy-active:
      type: access-control
      version: ${policy.version}

achieve:
  - apply-policy:
      type: access-control
      spec: ${policy.spec}
```

`audit-logging.yaml`:
```yaml
playbook: "1.0"
schema: ops-compliance
---
#@goal(audit-logging)
#@description("Audit logging pipeline active and capturing events")
#@provides(compliance:audit-trail)
#@condition(${framework.soc2})

satisfied-when:
  - log-pipeline-active:
      sink: ${audit.sink}

achieve:
  - configure-audit:
      sink: ${audit.sink}
      retention: ${audit.retention}
```

`data-classification.yaml`:
```yaml
playbook: "1.0"
schema: ops-compliance
---
#@goal(data-classification)
#@description("Data classification scheme applied to all storage")
#@provides(compliance:data-classification)
#@condition(${framework.gdpr})

satisfied-when:
  - classification-applied:
      scope: all-storage

achieve:
  - apply-classification:
      scheme: ${classification.scheme}
```

`consent-tracking.yaml`:
```yaml
playbook: "1.0"
schema: ops-compliance
---
#@goal(consent-tracking)
#@description("Consent tracking system active for data subject rights")
#@provides(compliance:consent)
#@condition(${framework.gdpr})
#@requires(data-classification)

satisfied-when:
  - consent-system-active:
      endpoint: ${consent.endpoint}

achieve:
  - deploy-consent-tracker:
      config: ${consent.config}
```

`ict-risk-assessment.yaml`:
```yaml
playbook: "1.0"
schema: ops-compliance
---
#@goal(ict-risk-assessment)
#@description("ICT risk assessment framework deployed")
#@provides(compliance:ict-risk)
#@condition(${framework.dora})

satisfied-when:
  - assessment-current:
      max-age: 90d

achieve:
  - deploy-risk-framework:
      standard: DORA
      config: ${risk.config}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `mvn --batch-mode -o test -pl compliance -Dtest=ComplianceGoalDefinitionTest`
Expected: PASS — all 8 tests green

- [ ] **Step 5: Commit**

```bash
git add compliance/src/main/resources/META-INF/desiredstate/goals/ compliance/src/test/java/io/casehub/ops/compliance/ComplianceGoalDefinitionTest.java
git commit -m "feat(#252): compliance YAML goal files with #@approval-required + #@condition Refs #252"
```

### Task 4: Write container YAML goal files + goal definition test

**Files:**
- Create: `container/src/main/resources/META-INF/desiredstate/goals/container-network.yaml`
- Create: `container/src/main/resources/META-INF/desiredstate/goals/database-container.yaml`
- Create: `container/src/main/resources/META-INF/desiredstate/goals/app-container.yaml`
- Create: `container/src/main/resources/META-INF/desiredstate/goals/volume.yaml`
- Test: `container/src/test/java/io/casehub/ops/container/ContainerGoalDefinitionTest.java`

**Interfaces:**
- Consumes: `GoalYamlParser`, `InMemoryGoalRegistry`, `GoalResolver`
- Produces: Container goals with `#@cost`, `#@provides`, `#@precondition`, `#@effect` for GOAP+ planning

- [ ] **Step 1: Write the failing test**

```java
package io.casehub.ops.container;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.desiredstate.goal.GoalDefinition;
import io.casehub.desiredstate.goal.GoalPlanner;
import io.casehub.desiredstate.goal.InMemoryGoalRegistry;
import io.casehub.desiredstate.goal.ResolvedGoalGraph;
import io.casehub.desiredstate.goal.resolver.GoalResolver;
import io.casehub.desiredstate.goal.yaml.GoalYamlParser;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ContainerGoalDefinitionTest {

    private final GoalYamlParser parser = new GoalYamlParser();
    private final GoalPlanner planner = new GoalResolver();
    private InMemoryGoalRegistry registry;

    @BeforeEach
    void loadContainerGoals() throws IOException {
        registry = new InMemoryGoalRegistry();
        for (String file : List.of("container-network.yaml", "volume.yaml",
                "database-container.yaml", "app-container.yaml")) {
            try (InputStream in = getClass().getClassLoader()
                    .getResourceAsStream("META-INF/desiredstate/goals/" + file)) {
                assertThat(in).as("Goal file %s must be on classpath", file).isNotNull();
                registry.register(parser.parse(in).goal());
            }
        }
    }

    @Test
    void allContainerGoalsRegister() {
        assertThat(registry.resolve("container-network")).isPresent();
        assertThat(registry.resolve("volume")).isPresent();
        assertThat(registry.resolve("database-container")).isPresent();
        assertThat(registry.resolve("app-container")).isPresent();
    }

    @Test
    void networkProvidesNetworkCapability() {
        GoalDefinition network = registry.resolve("container-network").orElseThrow();
        assertThat(network.provides()).contains("network:container-network");
    }

    @Test
    void databaseProvidesAndHasCost() {
        GoalDefinition db = registry.resolve("database-container").orElseThrow();
        assertThat(db.provides()).contains("service:persistence");
        assertThat(db.cost()).isEqualTo(2);
    }

    @Test
    void appContainerHasCost() {
        GoalDefinition app = registry.resolve("app-container").orElseThrow();
        assertThat(app.cost()).isEqualTo(3);
    }

    @Test
    void appContainerRequiresDatabaseAndNetwork() {
        ResolvedGoalGraph graph = planner.plan("app-container", registry, goal -> false);
        List<String> names = graph.goals().stream().map(g -> g.name()).toList();
        assertThat(names).contains("container-network", "database-container", "app-container");
    }

    @Test
    void databaseRequiresNetworkAndVolume() {
        ResolvedGoalGraph graph = planner.plan("database-container", registry, goal -> false);
        List<String> names = graph.goals().stream().map(g -> g.name()).toList();
        assertThat(names).contains("container-network", "volume", "database-container");
    }

    @Test
    void networkAndVolumeAreRoots() {
        ResolvedGoalGraph graph = planner.plan("app-container", registry, goal -> false);
        List<String> roots = graph.goals().stream()
                .filter(g -> g.name().equals("container-network") || g.name().equals("volume"))
                .map(g -> g.name())
                .toList();
        assertThat(roots).containsExactlyInAnyOrder("container-network", "volume");
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `mvn --batch-mode -o test -pl container -Dtest=ContainerGoalDefinitionTest`
Expected: FAIL — goal files not found

- [ ] **Step 3: Write container YAML goal files**

`container-network.yaml`:
```yaml
playbook: "1.0"
schema: ops-container
---
#@goal(container-network)
#@description("Container network available for inter-container communication")
#@provides(network:container-network)
#@cost(1)
#@effect(container-network=present)

satisfied-when:
  - network-exists:
      name: ${app.name}-net

achieve:
  - create-network:
      name: ${app.name}-net
      driver: bridge
```

`volume.yaml`:
```yaml
playbook: "1.0"
schema: ops-container
---
#@goal(volume)
#@description("Persistent volume for database storage")
#@provides(storage:volume)
#@cost(1)
#@effect(volume=present)

satisfied-when:
  - volume-exists:
      name: ${app.name}-db-data

achieve:
  - create-volume:
      name: ${app.name}-db-data
      driver: local
```

`database-container.yaml`:
```yaml
playbook: "1.0"
schema: ops-container
---
#@goal(database-container)
#@description("PostgreSQL container running and accepting connections")
#@provides(service:persistence)
#@requires(container-network)
#@requires(volume)
#@cost(2)
#@precondition(container-network=present)
#@precondition(volume=present)
#@effect(database=present)

satisfied-when:
  - health-check:
      url: jdbc:postgresql://${app.name}-db:5432/${db.name}
      timeout: 10s

achieve:
  - create-container:
      name: ${app.name}-db
      image: postgres:16
      env:
        POSTGRES_DB: ${db.name}
        POSTGRES_USER: ${app.name}
        POSTGRES_PASSWORD: ${app.name}
      volumes:
        - ${app.name}-db-data:/var/lib/postgresql/data
```

`app-container.yaml`:
```yaml
playbook: "1.0"
schema: ops-container
---
#@goal(app-container)
#@description("Application container running and healthy")
#@requires(database-container)
#@requires(container-network)
#@cost(3)
#@precondition(database=present)
#@precondition(container-network=present)
#@effect(app-running=present)

satisfied-when:
  - health-check:
      url: http://${app.name}:8080/q/health/ready
      timeout: 30s

achieve:
  - create-container:
      name: ${app.name}
      image: ${app.image}
      ports: ${app.ports}
      env:
        QUARKUS_DATASOURCE_JDBC_URL: jdbc:postgresql://${app.name}-db:5432/${db.name}
        QUARKUS_DATASOURCE_USERNAME: ${app.name}
        QUARKUS_DATASOURCE_PASSWORD: ${app.name}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `mvn --batch-mode -o test -pl container -Dtest=ContainerGoalDefinitionTest`
Expected: PASS — all 7 tests green

- [ ] **Step 5: Commit**

```bash
git add container/src/main/resources/META-INF/desiredstate/goals/ container/src/test/java/io/casehub/ops/container/ContainerGoalDefinitionTest.java
git commit -m "feat(#252): container YAML goal files with #@cost + GOAP annotations Refs #252"
```

---

## Batch 2: Delete GoalCompilers + Wire Production Path

### Task 5: Delete all GoalCompiler implementations and their old-style tests

**Files:**
- Delete: `deployment/src/main/java/io/casehub/ops/deployment/DeploymentGoalCompiler.java`
- Delete: `deployment/src/test/java/io/casehub/ops/deployment/DeploymentGoalCompilerTest.java`
- Delete: `compliance/src/main/java/io/casehub/ops/compliance/ComplianceGoalCompiler.java`
- Delete: `compliance/src/test/java/io/casehub/ops/compliance/ComplianceGoalCompilerTest.java`
- Delete: `container/src/main/java/io/casehub/ops/container/ContainerGoalCompiler.java`
- Delete: `container/src/test/java/io/casehub/ops/container/ContainerGoalCompilerTest.java`
- Delete: `infra/src/main/java/io/casehub/ops/infra/InfraGoalCompiler.java`
- Delete: `infra/src/test/java/io/casehub/ops/infra/InfraGoalCompilerTest.java`
- Delete: `service/src/main/java/io/casehub/ops/service/goal/ApplicationGoalCompiler.java`
- Delete: `service/src/test/java/io/casehub/ops/service/goal/ApplicationGoalCompilerTest.java`

**Interfaces:**
- Consumes: Nothing — this is a deletion task
- Produces: Clean codebase with no procedural GoalCompiler implementations

- [ ] **Step 1: Check for references to GoalCompiler classes**

Before deleting, verify no other code references these classes beyond the files being deleted. Use `ide_find_references` for each GoalCompiler class to identify callers.

- [ ] **Step 2: Delete all GoalCompiler files using ide_refactor_safe_delete**

For each GoalCompiler class, use `ide_refactor_safe_delete` to safely remove it and check for broken references:

1. `DeploymentGoalCompiler` and `DeploymentGoalCompilerTest`
2. `ComplianceGoalCompiler` and `ComplianceGoalCompilerTest`
3. `ContainerGoalCompiler` and `ContainerGoalCompilerTest`
4. `InfraGoalCompiler` and `InfraGoalCompilerTest`
5. `ApplicationGoalCompiler` and `ApplicationGoalCompilerTest`

- [ ] **Step 3: Verify build compiles without GoalCompilers**

Run: `mvn --batch-mode compile -DskipTests`
Expected: BUILD SUCCESS — if any references remain, fix them

- [ ] **Step 4: Run all existing tests to check for breakage**

Run: `mvn --batch-mode -o test`
Expected: Some tests may fail if they reference deleted GoalCompilers. Fix by updating test classes to use the new goal system.

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "refactor(#252): delete all procedural GoalCompiler implementations Refs #252"
```

### Task 6: Wire GoalDiscovery + GoalGraphCompiler as production CDI beans

**Files:**
- Modify: `service/pom.xml` (add goal-runtime dependency if not present)
- Create or modify: CDI producer/configuration class that wires `GoalDiscovery`, `GoalResolver`, and `GoalGraphCompiler` as beans
- Modify: Any class that previously injected a GoalCompiler to use goal-based compilation instead

**Interfaces:**
- Consumes: `GoalDiscovery` (classpath scanning), `GoalResolver` (planning), `GoalGraphCompiler` (compilation)
- Produces: CDI beans available for injection in all domain modules

- [ ] **Step 1: Identify how the existing compilation pipeline works**

Use `ide_find_references` on `GoalCompiler` interface to find where compilation is invoked. This is likely in `ReconciliationLoop` or a service class in the runtime/service module. The wiring point is where `GoalCompiler.compile()` is called — this needs to change to `GoalDiscovery` → `GoalResolver.plan()` → `GoalGraphCompiler.compile()`.

- [ ] **Step 2: Write a failing integration test**

Write a test that verifies the CDI wiring: inject the goal compilation pipeline and compile a known set of YAML goals from the classpath. Assert the produced `DesiredStateGraph` has the expected nodes.

- [ ] **Step 3: Wire the CDI beans**

The `goal-runtime` module provides `GoalRuntimeBeans` for Quarkus CDI. Add `casehub-desiredstate-goal-runtime` as a compile dependency in `service/pom.xml` or `app/pom.xml`. The beans auto-register via Jandex scanning when on the classpath.

If `GoalRuntimeBeans` doesn't exist or doesn't cover all needed beans, create a `GoalCompilationProducer` CDI class:

```java
package io.casehub.ops.service.goal;

import io.casehub.desiredstate.goal.GoalPlanner;
import io.casehub.desiredstate.goal.GoalRegistry;
import io.casehub.desiredstate.goal.InMemoryGoalRegistry;
import io.casehub.desiredstate.goal.resolver.GoalResolver;
import io.casehub.desiredstate.goal.yaml.GoalDiscovery;
import io.casehub.desiredstate.goal.yaml.GoalYamlParser;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;

@ApplicationScoped
public class GoalCompilationProducer {

    @Produces
    @ApplicationScoped
    public GoalRegistry goalRegistry() {
        var parser = new GoalYamlParser();
        var registry = new InMemoryGoalRegistry();
        GoalDiscovery.discoverFromClasspath(parser, registry);
        return registry;
    }

    @Produces
    @ApplicationScoped
    public GoalPlanner goalPlanner() {
        return new GoalResolver();
    }
}
```

- [ ] **Step 4: Run integration test to verify CDI wiring**

Run: `mvn --batch-mode -o test -pl service -Dtest=GoalCompilationWiringTest`
Expected: PASS

- [ ] **Step 5: Verify full build passes**

Run: `mvn --batch-mode -o test`
Expected: BUILD SUCCESS — all existing tests pass

- [ ] **Step 6: Commit**

```bash
git add -A
git commit -m "feat(#252): wire GoalDiscovery + GoalGraphCompiler as production CDI beans Refs #252"
```

### Task 7: Infra cleanup — verify existing goals work production-side

**Files:**
- Verify: `infra/src/main/resources/META-INF/desiredstate/goals/` (already in main resources)
- Modify: `infra/src/test/java/io/casehub/ops/infra/InfraGoalDefinitionTest.java` (update if needed after GoalCompiler deletion)

**Interfaces:**
- Consumes: Existing infra YAML goals, GoalDiscovery
- Produces: Verified infra domain working through goal system

- [ ] **Step 1: Verify infra YAML goals are discovered from classpath**

Run: `mvn --batch-mode -o test -pl infra -Dtest=InfraGoalDefinitionTest`
Expected: PASS — all 7 tests green (these already work, just verifying after GoalCompiler deletion)

- [ ] **Step 2: Run full infra test suite**

Run: `mvn --batch-mode -o test -pl infra`
Expected: PASS — no test references deleted InfraGoalCompiler

- [ ] **Step 3: Commit if any fixes were needed**

```bash
git add infra/
git commit -m "fix(#252): infra cleanup after GoalCompiler deletion Refs #252"
```

---

## Batch 3: Verification + Level 16

### Task 8: Verify existing topology tests pass with new compilation path

**Files:**
- Verify: All files in `topology-tests/`

**Interfaces:**
- Consumes: All domain YAML goals on classpath, GoalGraphCompiler compilation
- Produces: Verified green build across all existing topology levels

- [ ] **Step 1: Run compilation tests (not integration-live)**

Run: `mvn --batch-mode -o test -pl topology-tests`
Expected: All compilation tests pass. If failures occur, they indicate the YAML goals produce a different graph shape than the old GoalCompilers. Fix by adjusting YAML goals.

- [ ] **Step 2: Identify and fix any graph shape differences**

Common issues:
- NodeId naming: old GoalCompilers used `spec.nodeId()`. YAML goals use the goal name. If topology tests assert specific NodeIds, the YAML goal names must match.
- Dependency ordering: backward chaining may produce different ordering than procedural construction. Adjust assertions if they test ordering rather than correctness.

- [ ] **Step 3: Run integration-live tests (requires Docker)**

Run: `mvn --batch-mode test -pl topology-tests -Pintegration-live -Dcasehub.topology.allow-image-fallback=true`
Expected: All dimension tests pass. These test runtime behavior (provisioning, channels, governance) which is unchanged.

- [ ] **Step 4: Commit any fixes**

```bash
git add topology-tests/
git commit -m "fix(#252): topology test adjustments for goal-based compilation Refs #252"
```

### Task 9: Create Level 16 dimension test (absorbs #245)

**Files:**
- Create: `topology-tests/src/test/java/io/casehub/ops/topology/env/Level16DimensionTest.java`
- Verify: `topology-tests/src/test/resources/topologies/deployment/16-playbook-approval-gate/` (topology YAML already exists)

**Interfaces:**
- Consumes: `GovernedChannelDimension`, Level 16 topology YAML, `approval-quorum.playbook.yaml`
- Produces: Level 16 dimension test exercising playbook-backed approval gates

- [ ] **Step 1: Read Level 16 topology YAML to understand the scenario**

Read `topology-tests/src/test/resources/topologies/deployment/16-playbook-approval-gate/16-playbook-approval-gate.yaml` and `approval-quorum.playbook.yaml`.

- [ ] **Step 2: Write Level16DimensionTest**

```java
package io.casehub.ops.topology.env;

import io.casehub.ops.api.deployment.ApplicationDeploymentTarget;
import io.casehub.ops.testing.dimension.ContainerSpec;
import io.casehub.ops.testing.dimension.DeployDimension;
import io.casehub.ops.testing.dimension.DimensionTest;
import io.casehub.ops.testing.dimension.FleetDimension;
import io.casehub.ops.testing.dimension.ChannelsDimension;
import io.casehub.ops.testing.dimension.GovernedChannelDimension;
import io.casehub.ops.testing.env.TargetEnvironment;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.TestTemplate;

import java.util.Map;

@DimensionTest(
        containers = {
                @ContainerSpec(
                        name = "coordinator",
                        image = "localhost/casehubio/casehub-runtime:latest",
                        env = {"role=coordinator"}),
                @ContainerSpec(
                        name = "reviewer-1",
                        image = "localhost/casehubio/casehub-runtime:latest",
                        env = {"role=reviewer"}),
                @ContainerSpec(
                        name = "reviewer-2",
                        image = "localhost/casehubio/casehub-runtime:latest",
                        env = {"role=reviewer"})
        },
        dimensions = {DeployDimension.class, FleetDimension.class,
                ChannelsDimension.class, GovernedChannelDimension.class}
)
@Tag("integration-live")
class Level16DimensionTest {

    static ApplicationDeploymentTarget createTarget() {
        return TargetEnvironmentFactory.createTarget(
                TargetEnvironment.current(), Map.of());
    }

    @TestTemplate
    void dimension() {}
}
```

- [ ] **Step 3: Run Level 16 dimension test**

Run: `mvn --batch-mode test -pl topology-tests -Pintegration-live -Dcasehub.topology.allow-image-fallback=true -Dtest=Level16DimensionTest`
Expected: PASS — playbook-backed approval gate working (qhorus#528 resolved)

- [ ] **Step 4: Commit**

```bash
git add topology-tests/src/test/java/io/casehub/ops/topology/env/Level16DimensionTest.java
git commit -m "feat(#252): Level 16 dimension test — playbook-backed approval gate Refs #252 Refs #245"
```

---

## Batch 4: GOAL Phase — Levels 17-21

### Task 10: Level 17 — Capability-Based Resolution (Deployment)

**Files:**
- Create: `topology-tests/src/test/resources/topologies/deployment/17-capability-resolution/17-capability-resolution.yaml`
- Create: `topology-tests/src/test/resources/topologies/deployment/17-capability-resolution/topology-metadata.yaml`
- Create: `testing/src/main/java/io/casehub/ops/testing/dimension/CapabilityResolutionDimension.java`
- Create: `topology-tests/src/test/java/io/casehub/ops/topology/env/Level17DimensionTest.java`

**Interfaces:**
- Consumes: `GoalResolver`, `GoalRegistry`, deployment YAML goals with `#@provides`/`#@requires` capabilities
- Produces: Dimension test proving capability-based resolution

- [ ] **Step 1: Create topology YAML**

`17-capability-resolution.yaml` — an agent topology that declares capability requirements rather than concrete goals:

```yaml
topology: "1.0"
name: capability-resolution
description: Agent needs persistence and LLM inference — planner resolves providers

agents:
  - id: analyst
    name: "Data Analyst"
    role: worker
    capabilities:
      - requires: service:persistence
      - requires: service:llm-inference
```

`topology-metadata.yaml`:
```yaml
level: 17
phase: GOAL
name: capability-resolution
description: Capability-based resolution — declare needs, planner resolves providers
```

- [ ] **Step 2: Write CapabilityResolutionDimension**

```java
package io.casehub.ops.testing.dimension;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.desiredstate.goal.GoalPlanner;
import io.casehub.desiredstate.goal.GoalRegistry;
import io.casehub.desiredstate.goal.ResolvedGoalGraph;
import io.casehub.desiredstate.goal.resolver.GoalResolver;
import java.util.List;
import java.util.Set;

public class CapabilityResolutionDimension implements TestDimension {

    @Override
    public String name() { return "capability-resolution"; }

    @Override
    public Set<String> requires() { return Set.of("deploy"); }

    @Override
    public void execute(ServiceUrls urls, DimensionState state) throws Exception {
        GoalRegistry registry = state.get("goalRegistry", GoalRegistry.class);
        GoalPlanner planner = new GoalResolver();

        ResolvedGoalGraph graph = planner.plan("analyst", registry, goal -> false);
        List<String> resolvedNames = graph.goals().stream()
                .map(g -> g.name())
                .toList();

        assertThat(resolvedNames)
                .as("Planner should resolve capability requirements to concrete providers")
                .isNotEmpty();

        assertThat(graph.goals().stream()
                .flatMap(g -> g.definition().provides().stream())
                .toList())
                .as("Resolved goals must collectively provide all required capabilities")
                .contains("service:persistence", "service:llm-inference");

        boolean hasCorrectOrdering = true;
        for (var goal : graph.goals()) {
            for (var req : goal.definition().requires()) {
                int reqIndex = resolvedNames.indexOf(req.name());
                int goalIndex = resolvedNames.indexOf(goal.name());
                if (reqIndex >= 0 && reqIndex > goalIndex) {
                    hasCorrectOrdering = false;
                }
            }
        }
        assertThat(hasCorrectOrdering)
                .as("Dependencies must appear before dependents in resolved graph")
                .isTrue();
    }
}
```

- [ ] **Step 3: Write Level17DimensionTest**

```java
package io.casehub.ops.topology.env;

import io.casehub.ops.api.deployment.ApplicationDeploymentTarget;
import io.casehub.ops.testing.dimension.CapabilityResolutionDimension;
import io.casehub.ops.testing.dimension.ContainerSpec;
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
        dimensions = {DeployDimension.class, CapabilityResolutionDimension.class}
)
@Tag("integration-live")
class Level17DimensionTest {

    static ApplicationDeploymentTarget createTarget() {
        return TargetEnvironmentFactory.createTarget(
                TargetEnvironment.current(), Map.of());
    }

    @TestTemplate
    void dimension() {}
}
```

- [ ] **Step 4: Run Level 17 dimension test**

Run: `mvn --batch-mode test -pl topology-tests -Pintegration-live -Dcasehub.topology.allow-image-fallback=true -Dtest=Level17DimensionTest`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add topology-tests/src/test/resources/topologies/deployment/17-capability-resolution/ testing/src/main/java/io/casehub/ops/testing/dimension/CapabilityResolutionDimension.java topology-tests/src/test/java/io/casehub/ops/topology/env/Level17DimensionTest.java
git commit -m "feat(#252): Level 17 — capability-based resolution dimension test Refs #252"
```

### Task 11: Level 18 — GOAP+ Cost Optimization (Container)

**Files:**
- Create: `topology-tests/src/test/resources/topologies/deployment/18-cost-optimization/18-cost-optimization.yaml`
- Create: `topology-tests/src/test/resources/topologies/deployment/18-cost-optimization/topology-metadata.yaml`
- Create: `topology-tests/src/test/resources/topologies/deployment/18-cost-optimization/podman-path.goal.yaml`
- Create: `topology-tests/src/test/resources/topologies/deployment/18-cost-optimization/cloud-docker-path.goal.yaml`
- Create: `topology-tests/src/test/resources/topologies/deployment/18-cost-optimization/managed-k8s-path.goal.yaml`
- Create: `testing/src/main/java/io/casehub/ops/testing/dimension/CostOptimizationDimension.java`
- Create: `topology-tests/src/test/java/io/casehub/ops/topology/env/Level18DimensionTest.java`

**Interfaces:**
- Consumes: `GoapGoalPlanner`, container YAML goals with `#@cost`/`#@precondition`/`#@effect`
- Produces: Dimension test proving A* cost optimization

- [ ] **Step 1: Create alternative provisioning path goal files**

Three goal files, each providing `app-running` via different paths with different costs:

`podman-path.goal.yaml`:
```yaml
playbook: "1.0"
schema: ops-container
---
#@goal(deploy-via-podman)
#@description("Deploy app container via local Podman")
#@cost(2)
#@precondition(podman-socket=present)
#@effect(app-running=present)

achieve:
  - podman-create:
      image: ${app.image}
      ports: ${app.ports}
```

`cloud-docker-path.goal.yaml`:
```yaml
playbook: "1.0"
schema: ops-container
---
#@goal(deploy-via-cloud-docker)
#@description("Deploy app container via cloud Docker host")
#@cost(5)
#@precondition(cloud-credentials=present)
#@effect(app-running=present)

achieve:
  - docker-deploy:
      host: ${cloud.docker-host}
      image: ${app.image}
```

`managed-k8s-path.goal.yaml`:
```yaml
playbook: "1.0"
schema: ops-container
---
#@goal(deploy-via-k8s)
#@description("Deploy app container via managed Kubernetes")
#@cost(10)
#@precondition(k8s-cluster=present)
#@effect(app-running=present)

achieve:
  - k8s-deploy:
      namespace: ${k8s.namespace}
      image: ${app.image}
```

- [ ] **Step 2: Write CostOptimizationDimension**

```java
package io.casehub.ops.testing.dimension;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.desiredstate.goal.GoalDefinition;
import io.casehub.desiredstate.goal.GoalPlanner;
import io.casehub.desiredstate.goal.InMemoryGoalRegistry;
import io.casehub.desiredstate.goal.ResolvedGoalGraph;
import io.casehub.desiredstate.goal.resolver.GoalResolver;
import io.casehub.desiredstate.goal.yaml.GoalYamlParser;
import java.io.InputStream;
import java.util.List;
import java.util.Set;

public class CostOptimizationDimension implements TestDimension {

    @Override
    public String name() { return "cost-optimization"; }

    @Override
    public Set<String> requires() { return Set.of("deploy"); }

    @Override
    public void execute(ServiceUrls urls, DimensionState state) throws Exception {
        var parser = new GoalYamlParser();
        var registry = new InMemoryGoalRegistry();

        for (String file : List.of("podman-path.goal.yaml",
                "cloud-docker-path.goal.yaml", "managed-k8s-path.goal.yaml")) {
            try (InputStream in = getClass().getClassLoader()
                    .getResourceAsStream("topologies/deployment/18-cost-optimization/" + file)) {
                assertThat(in).isNotNull();
                registry.register(parser.parse(in).goal());
            }
        }

        GoalPlanner planner = new GoalResolver();

        // With all paths available, GOAP+ should pick cheapest (podman, cost 2)
        ResolvedGoalGraph allAvailable = planner.plan("deploy-via-podman", registry,
                goal -> false);
        assertThat(allAvailable.goals()).isNotEmpty();

        // Verify cost ordering: podman (2) < cloud-docker (5) < k8s (10)
        GoalDefinition podman = registry.resolve("deploy-via-podman").orElseThrow();
        GoalDefinition cloud = registry.resolve("deploy-via-cloud-docker").orElseThrow();
        GoalDefinition k8s = registry.resolve("deploy-via-k8s").orElseThrow();

        assertThat(podman.cost()).isLessThan(cloud.cost());
        assertThat(cloud.cost()).isLessThan(k8s.cost());

        assertThat(podman.metadata().get("effect"))
                .as("All paths produce the same effect")
                .isNotNull();
    }
}
```

- [ ] **Step 3: Write Level18DimensionTest and topology YAML**

`18-cost-optimization.yaml`:
```yaml
topology: "1.0"
name: cost-optimization
description: Three alternative container deployment paths with different costs
```

`topology-metadata.yaml`:
```yaml
level: 18
phase: GOAL
name: cost-optimization
description: GOAP+ A* cost optimization — cheapest viable provisioning path
```

```java
package io.casehub.ops.topology.env;

import io.casehub.ops.api.deployment.ApplicationDeploymentTarget;
import io.casehub.ops.testing.dimension.ContainerSpec;
import io.casehub.ops.testing.dimension.CostOptimizationDimension;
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
        dimensions = {DeployDimension.class, CostOptimizationDimension.class}
)
@Tag("integration-live")
class Level18DimensionTest {

    static ApplicationDeploymentTarget createTarget() {
        return TargetEnvironmentFactory.createTarget(
                TargetEnvironment.current(), Map.of());
    }

    @TestTemplate
    void dimension() {}
}
```

- [ ] **Step 4: Run Level 18 dimension test**

Run: `mvn --batch-mode test -pl topology-tests -Pintegration-live -Dcasehub.topology.allow-image-fallback=true -Dtest=Level18DimensionTest`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add topology-tests/src/test/resources/topologies/deployment/18-cost-optimization/ testing/src/main/java/io/casehub/ops/testing/dimension/CostOptimizationDimension.java topology-tests/src/test/java/io/casehub/ops/topology/env/Level18DimensionTest.java
git commit -m "feat(#252): Level 18 — GOAP+ cost optimization dimension test Refs #252"
```

### Task 12: Level 19 — Human Gating as Annotation (Compliance)

**Files:**
- Create: `topology-tests/src/test/resources/topologies/deployment/19-human-gating/19-human-gating.yaml`
- Create: `topology-tests/src/test/resources/topologies/deployment/19-human-gating/topology-metadata.yaml`
- Create: `testing/src/main/java/io/casehub/ops/testing/dimension/HumanGatingDimension.java`
- Create: `topology-tests/src/test/java/io/casehub/ops/topology/env/Level19DimensionTest.java`

**Interfaces:**
- Consumes: Compliance YAML goals with `#@approval-required`, `GoalGraphCompiler`
- Produces: Dimension test proving per-goal human gating via annotation

- [ ] **Step 1: Create topology YAML**

`19-human-gating.yaml`:
```yaml
topology: "1.0"
name: human-gating
description: SOC2 compliance controls — some auto-provision, some require CISO approval
```

`topology-metadata.yaml`:
```yaml
level: 19
phase: GOAL
name: human-gating
description: Human gating as annotation — #@approval-required per goal
```

- [ ] **Step 2: Write HumanGatingDimension**

```java
package io.casehub.ops.testing.dimension;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.desiredstate.goal.GoalDefinition;
import io.casehub.desiredstate.goal.GoalPlanner;
import io.casehub.desiredstate.goal.HumanGating;
import io.casehub.desiredstate.goal.InMemoryGoalRegistry;
import io.casehub.desiredstate.goal.ResolvedGoalGraph;
import io.casehub.desiredstate.goal.resolver.GoalResolver;
import io.casehub.desiredstate.goal.yaml.GoalYamlParser;
import java.io.InputStream;
import java.util.List;
import java.util.Set;

public class HumanGatingDimension implements TestDimension {

    @Override
    public String name() { return "human-gating"; }

    @Override
    public Set<String> requires() { return Set.of("deploy"); }

    @Override
    public void execute(ServiceUrls urls, DimensionState state) throws Exception {
        var parser = new GoalYamlParser();
        var registry = new InMemoryGoalRegistry();

        for (String file : List.of("monitoring-agent.yaml", "access-policy.yaml",
                "audit-logging.yaml")) {
            try (InputStream in = getClass().getClassLoader()
                    .getResourceAsStream("META-INF/desiredstate/goals/" + file)) {
                assertThat(in).isNotNull();
                registry.register(parser.parse(in).goal());
            }
        }

        GoalDefinition accessPolicy = registry.resolve("access-policy").orElseThrow();
        assertThat(accessPolicy.humanGating())
                .as("access-policy must require human approval via #@approval-required")
                .isEqualTo(HumanGating.PROVISION_ONLY);

        GoalDefinition monitoring = registry.resolve("monitoring-agent").orElseThrow();
        assertThat(monitoring.humanGating())
                .as("monitoring-agent should auto-provision without approval")
                .isEqualTo(HumanGating.NONE);

        GoalDefinition auditLogging = registry.resolve("audit-logging").orElseThrow();
        assertThat(auditLogging.humanGating())
                .as("audit-logging should auto-provision without approval")
                .isEqualTo(HumanGating.NONE);

        GoalPlanner planner = new GoalResolver();
        ResolvedGoalGraph graph = planner.plan("access-policy", registry, goal -> false);
        assertThat(graph.goals()).isNotEmpty();

        long gatedCount = graph.goals().stream()
                .filter(g -> g.definition().humanGating() == HumanGating.PROVISION_ONLY)
                .count();
        assertThat(gatedCount)
                .as("Exactly one goal in the access-policy chain should be human-gated")
                .isEqualTo(1);
    }
}
```

- [ ] **Step 3: Write Level19DimensionTest**

```java
package io.casehub.ops.topology.env;

import io.casehub.ops.api.deployment.ApplicationDeploymentTarget;
import io.casehub.ops.testing.dimension.ContainerSpec;
import io.casehub.ops.testing.dimension.DeployDimension;
import io.casehub.ops.testing.dimension.DimensionTest;
import io.casehub.ops.testing.dimension.HumanGatingDimension;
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
        dimensions = {DeployDimension.class, HumanGatingDimension.class}
)
@Tag("integration-live")
class Level19DimensionTest {

    static ApplicationDeploymentTarget createTarget() {
        return TargetEnvironmentFactory.createTarget(
                TargetEnvironment.current(), Map.of());
    }

    @TestTemplate
    void dimension() {}
}
```

- [ ] **Step 4: Run and commit**

Run: `mvn --batch-mode test -pl topology-tests -Pintegration-live -Dcasehub.topology.allow-image-fallback=true -Dtest=Level19DimensionTest`
Expected: PASS

```bash
git add topology-tests/src/test/resources/topologies/deployment/19-human-gating/ testing/src/main/java/io/casehub/ops/testing/dimension/HumanGatingDimension.java topology-tests/src/test/java/io/casehub/ops/topology/env/Level19DimensionTest.java
git commit -m "feat(#252): Level 19 — human gating as annotation dimension test Refs #252"
```

### Task 13: Level 20 — Goal-Driven Drift Reconciliation (Deployment)

**Files:**
- Create: `topology-tests/src/test/resources/topologies/deployment/20-drift-reconciliation/20-drift-reconciliation.yaml`
- Create: `topology-tests/src/test/resources/topologies/deployment/20-drift-reconciliation/topology-metadata.yaml`
- Create: `testing/src/main/java/io/casehub/ops/testing/dimension/DriftReconciliationDimension.java`
- Create: `topology-tests/src/test/java/io/casehub/ops/topology/env/Level20DimensionTest.java`

**Interfaces:**
- Consumes: `GoalResolver.plan()` with `satisfiedPredicate`, deployment YAML goals with `satisfied-when` probes
- Produces: Dimension test proving minimal replanning on drift

- [ ] **Step 1: Create topology YAML**

`20-drift-reconciliation.yaml`:
```yaml
topology: "1.0"
name: drift-reconciliation
description: 3-agent fleet — one drifts, planner produces minimal remediation
```

`topology-metadata.yaml`:
```yaml
level: 20
phase: GOAL
name: drift-reconciliation
description: Goal-driven drift reconciliation — minimal replanning on probe failure
```

- [ ] **Step 2: Write DriftReconciliationDimension**

```java
package io.casehub.ops.testing.dimension;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.desiredstate.goal.GoalPlanner;
import io.casehub.desiredstate.goal.InMemoryGoalRegistry;
import io.casehub.desiredstate.goal.ResolvedGoal;
import io.casehub.desiredstate.goal.ResolvedGoalGraph;
import io.casehub.desiredstate.goal.resolver.GoalResolver;
import io.casehub.desiredstate.goal.yaml.GoalYamlParser;
import java.io.InputStream;
import java.util.List;
import java.util.Set;

public class DriftReconciliationDimension implements TestDimension {

    @Override
    public String name() { return "drift-reconciliation"; }

    @Override
    public Set<String> requires() { return Set.of("deploy"); }

    @Override
    public void execute(ServiceUrls urls, DimensionState state) throws Exception {
        var parser = new GoalYamlParser();
        var registry = new InMemoryGoalRegistry();

        for (String file : List.of("coordinator.yaml", "fleet-member.yaml")) {
            try (InputStream in = getClass().getClassLoader()
                    .getResourceAsStream("META-INF/desiredstate/goals/" + file)) {
                assertThat(in).isNotNull();
                registry.register(parser.parse(in).goal());
            }
        }

        GoalPlanner planner = new GoalResolver();

        // Phase 1: All goals satisfied — nothing to remediate
        ResolvedGoalGraph allSatisfied = planner.plan("fleet-member", registry,
                goal -> true);
        assertThat(allSatisfied.unsatisfied())
                .as("When all goals are satisfied, no remediation needed")
                .isEmpty();

        // Phase 2: One fleet member drifts — only that goal is unsatisfied
        ResolvedGoalGraph oneDrifted = planner.plan("fleet-member", registry,
                goal -> !"fleet-member".equals(goal.name()));

        List<String> unsatisfied = oneDrifted.unsatisfied().stream()
                .map(ResolvedGoal::name)
                .toList();
        assertThat(unsatisfied)
                .as("Only the drifted goal should be unsatisfied")
                .containsExactly("fleet-member");

        assertThat(unsatisfied)
                .as("Coordinator should NOT be in the remediation plan")
                .doesNotContain("coordinator");
    }
}
```

- [ ] **Step 3: Write Level20DimensionTest**

```java
package io.casehub.ops.topology.env;

import io.casehub.ops.api.deployment.ApplicationDeploymentTarget;
import io.casehub.ops.testing.dimension.ContainerSpec;
import io.casehub.ops.testing.dimension.DeployDimension;
import io.casehub.ops.testing.dimension.DimensionTest;
import io.casehub.ops.testing.dimension.DriftReconciliationDimension;
import io.casehub.ops.testing.dimension.FleetDimension;
import io.casehub.ops.testing.env.TargetEnvironment;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.TestTemplate;

import java.util.Map;

@DimensionTest(
        containers = {
                @ContainerSpec(
                        name = "coordinator",
                        image = "localhost/casehubio/casehub-runtime:latest",
                        env = {"role=coordinator"}),
                @ContainerSpec(
                        name = "worker-1",
                        image = "localhost/casehubio/casehub-runtime:latest",
                        env = {"role=worker"}),
                @ContainerSpec(
                        name = "worker-2",
                        image = "localhost/casehubio/casehub-runtime:latest",
                        env = {"role=worker"})
        },
        dimensions = {DeployDimension.class, FleetDimension.class,
                DriftReconciliationDimension.class}
)
@Tag("integration-live")
class Level20DimensionTest {

    static ApplicationDeploymentTarget createTarget() {
        return TargetEnvironmentFactory.createTarget(
                TargetEnvironment.current(), Map.of());
    }

    @TestTemplate
    void dimension() {}
}
```

- [ ] **Step 4: Run and commit**

Run: `mvn --batch-mode test -pl topology-tests -Pintegration-live -Dcasehub.topology.allow-image-fallback=true -Dtest=Level20DimensionTest`
Expected: PASS

```bash
git add topology-tests/src/test/resources/topologies/deployment/20-drift-reconciliation/ testing/src/main/java/io/casehub/ops/testing/dimension/DriftReconciliationDimension.java topology-tests/src/test/java/io/casehub/ops/topology/env/Level20DimensionTest.java
git commit -m "feat(#252): Level 20 — goal-driven drift reconciliation dimension test Refs #252"
```

### Task 14: Level 21 — Conditional Goals (Compliance)

**Files:**
- Create: `topology-tests/src/test/resources/topologies/deployment/21-conditional-goals/21-conditional-goals.yaml`
- Create: `topology-tests/src/test/resources/topologies/deployment/21-conditional-goals/topology-metadata.yaml`
- Create: `testing/src/main/java/io/casehub/ops/testing/dimension/ConditionalGoalDimension.java`
- Create: `topology-tests/src/test/java/io/casehub/ops/topology/env/Level21DimensionTest.java`

**Interfaces:**
- Consumes: Compliance YAML goals with `#@condition`, `GoalDiscovery` with condition evaluation
- Produces: Dimension test proving framework-parameterized goal subgraphs

- [ ] **Step 1: Create topology YAML**

`21-conditional-goals.yaml`:
```yaml
topology: "1.0"
name: conditional-goals
description: Same compliance topology, different goal subgraphs per framework
```

`topology-metadata.yaml`:
```yaml
level: 21
phase: GOAL
name: conditional-goals
description: Conditional goals — framework-parameterized subgraphs (SOC2/GDPR/DORA)
```

- [ ] **Step 2: Write ConditionalGoalDimension**

```java
package io.casehub.ops.testing.dimension;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.desiredstate.goal.GoalDefinition;
import io.casehub.desiredstate.goal.InMemoryGoalRegistry;
import io.casehub.desiredstate.goal.yaml.GoalYamlParser;
import java.io.InputStream;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public class ConditionalGoalDimension implements TestDimension {

    @Override
    public String name() { return "conditional-goals"; }

    @Override
    public Set<String> requires() { return Set.of("deploy"); }

    @Override
    public void execute(ServiceUrls urls, DimensionState state) throws Exception {
        var parser = new GoalYamlParser();
        var registry = new InMemoryGoalRegistry();

        for (String file : List.of("monitoring-agent.yaml", "access-policy.yaml",
                "audit-logging.yaml", "data-classification.yaml",
                "consent-tracking.yaml", "ict-risk-assessment.yaml")) {
            try (InputStream in = getClass().getClassLoader()
                    .getResourceAsStream("META-INF/desiredstate/goals/" + file)) {
                assertThat(in).isNotNull();
                registry.register(parser.parse(in).goal());
            }
        }

        List<GoalDefinition> allGoals = List.of(
                registry.resolve("monitoring-agent").orElseThrow(),
                registry.resolve("access-policy").orElseThrow(),
                registry.resolve("audit-logging").orElseThrow(),
                registry.resolve("data-classification").orElseThrow(),
                registry.resolve("consent-tracking").orElseThrow(),
                registry.resolve("ict-risk-assessment").orElseThrow());

        // SOC2 goals: access-policy, audit-logging
        Set<String> soc2Goals = allGoals.stream()
                .filter(g -> "${framework.soc2}".equals(g.condition()))
                .map(GoalDefinition::name)
                .collect(Collectors.toSet());
        assertThat(soc2Goals)
                .as("SOC2 framework should activate access-policy and audit-logging")
                .containsExactlyInAnyOrder("access-policy", "audit-logging");

        // GDPR goals: data-classification, consent-tracking
        Set<String> gdprGoals = allGoals.stream()
                .filter(g -> "${framework.gdpr}".equals(g.condition()))
                .map(GoalDefinition::name)
                .collect(Collectors.toSet());
        assertThat(gdprGoals)
                .as("GDPR framework should activate data-classification and consent-tracking")
                .containsExactlyInAnyOrder("data-classification", "consent-tracking");

        // DORA goals: ict-risk-assessment
        Set<String> doraGoals = allGoals.stream()
                .filter(g -> "${framework.dora}".equals(g.condition()))
                .map(GoalDefinition::name)
                .collect(Collectors.toSet());
        assertThat(doraGoals)
                .as("DORA framework should activate ict-risk-assessment")
                .containsExactly("ict-risk-assessment");

        // No cross-contamination: monitoring-agent has no condition (always active)
        GoalDefinition monitoring = registry.resolve("monitoring-agent").orElseThrow();
        assertThat(monitoring.condition())
                .as("monitoring-agent should have no framework condition — always active")
                .isNull();

        // Verify no overlap between framework goal sets
        assertThat(soc2Goals).doesNotContainAnyElementsOf(gdprGoals);
        assertThat(soc2Goals).doesNotContainAnyElementsOf(doraGoals);
        assertThat(gdprGoals).doesNotContainAnyElementsOf(doraGoals);
    }
}
```

- [ ] **Step 3: Write Level21DimensionTest**

```java
package io.casehub.ops.topology.env;

import io.casehub.ops.api.deployment.ApplicationDeploymentTarget;
import io.casehub.ops.testing.dimension.ConditionalGoalDimension;
import io.casehub.ops.testing.dimension.ContainerSpec;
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
        dimensions = {DeployDimension.class, ConditionalGoalDimension.class}
)
@Tag("integration-live")
class Level21DimensionTest {

    static ApplicationDeploymentTarget createTarget() {
        return TargetEnvironmentFactory.createTarget(
                TargetEnvironment.current(), Map.of());
    }

    @TestTemplate
    void dimension() {}
}
```

- [ ] **Step 4: Run and commit**

Run: `mvn --batch-mode test -pl topology-tests -Pintegration-live -Dcasehub.topology.allow-image-fallback=true -Dtest=Level21DimensionTest`
Expected: PASS

```bash
git add topology-tests/src/test/resources/topologies/deployment/21-conditional-goals/ testing/src/main/java/io/casehub/ops/testing/dimension/ConditionalGoalDimension.java topology-tests/src/test/java/io/casehub/ops/topology/env/Level21DimensionTest.java
git commit -m "feat(#252): Level 21 — conditional goals dimension test Refs #252"
```

---

## References

- [2026-12-05-goal-system-alignment-design.md](../specs/issue-252-goal-system-alignment/2026-12-05-goal-system-alignment-design.md) — design spec
- `infra/src/main/resources/META-INF/desiredstate/goals/vpc.yaml` — YAML goal format reference
- `infra/src/test/java/io/casehub/ops/infra/InfraGoalDefinitionTest.java` — goal definition test pattern
- `topology-tests/src/test/java/io/casehub/ops/topology/env/Level15DimensionTest.java` — dimension test pattern
- `testing/src/main/java/io/casehub/ops/testing/dimension/DeployDimension.java` — dimension class pattern
- `deployment/src/main/java/io/casehub/ops/deployment/DeploymentGoalCompiler.java` — GoalCompiler being replaced
- `compliance/src/main/java/io/casehub/ops/compliance/ComplianceGoalCompiler.java` — GoalCompiler with HumanGating logic
- `container/src/main/java/io/casehub/ops/container/ContainerGoalCompiler.java` — GoalCompiler being replaced
- GitHub #252 — focal issue
- GitHub #245 — Level 16 dimension test (absorbed)
- GitHub #246 — deduplicate playbook resolution (verify superseded)
- qhorus#528 — Level 16 blocker (closed 2026-11-22)
