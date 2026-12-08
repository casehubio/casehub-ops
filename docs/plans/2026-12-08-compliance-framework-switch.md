# Compliance Framework Switch Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use
> subagent-driven-development (recommended) or executing-plans to
> implement this plan task-by-task. Each task follows TDD
> (test-driven-development) and uses ide-tooling for structural
> editing. Steps use checkbox (`- [ ]`) syntax for tracking.

**Spec:** `docs/specs/issue-264-level-compliance-framework/2026-12-08-compliance-framework-switch-design.md`
**Focal issue:** #264 — Level compliance framework switch topology
**Issue group:** #264

**Goal:** Create a topology test demonstrating surgical invalidation during compliance
framework transitions — only affected goals change, unconditional infrastructure stays.

**Architecture:** A single `ComplianceFrameworkSwitchDimension` that reuses existing
production compliance goal files. Builds registries for different framework configurations,
compares goal sets across transitions, and verifies rollback properties of removed goals.
Follows `ConditionalGoalDimension`'s `buildRegistry`/`isActivated` pattern.

**Tech Stack:** desiredstate-goal-api (GoalYamlParser, GoalResolver, InMemoryGoalRegistry),
JUnit 5 DimensionTest framework, AssertJ.

## Global Constraints

- Uses existing production compliance goal files — no new YAML
- Reuses `buildRegistry`/`isActivated` pattern from ConditionalGoalDimension
- Three transitions tested: SOC2→SOC2+GDPR, SOC2+GDPR→GDPR, All→None

---

## Batch 1: Dimension and Level Test

### Task 1: ComplianceFrameworkSwitchDimension and Level23DimensionTest

**Files:**
- Create: `testing/src/main/java/io/casehub/ops/testing/dimension/ComplianceFrameworkSwitchDimension.java`
- Create: `topology-tests/src/test/java/io/casehub/ops/topology/env/Level23DimensionTest.java`
- Modify: `topology-tests/src/test/resources/topologies/deployment/INDEX.md`

**Interfaces:**
- Consumes: Production compliance goal files at classpath path `META-INF/desiredstate/goals/*.yaml`
- Produces: `ComplianceFrameworkSwitchDimension` implementing `TestDimension`,
  `Level23DimensionTest` using `@DimensionTest` annotation

- [ ] **Step 1: Write ComplianceFrameworkSwitchDimension**

Create `testing/src/main/java/io/casehub/ops/testing/dimension/ComplianceFrameworkSwitchDimension.java`:

```java
package io.casehub.ops.testing.dimension;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.desiredstate.goal.GoalDefinition;
import io.casehub.desiredstate.goal.InMemoryGoalRegistry;
import io.casehub.desiredstate.goal.ResolvedGoal;
import io.casehub.desiredstate.goal.ResolvedGoalGraph;
import io.casehub.desiredstate.goal.resolver.GoalResolver;
import io.casehub.desiredstate.goal.yaml.GoalParseResult;
import io.casehub.desiredstate.goal.yaml.GoalYamlParser;
import io.casehub.yaml.core.annotation.Annotation;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

public class ComplianceFrameworkSwitchDimension implements TestDimension {

    private static final List<String> GOAL_FILES = List.of(
            "monitoring-agent.yaml", "access-policy.yaml", "audit-logging.yaml",
            "data-classification.yaml", "consent-tracking.yaml", "ict-risk-assessment.yaml");

    private static final Map<String, Boolean> SOC2_ONLY = Map.of(
            "framework.soc2", true, "framework.gdpr", false, "framework.dora", false);
    private static final Map<String, Boolean> SOC2_GDPR = Map.of(
            "framework.soc2", true, "framework.gdpr", true, "framework.dora", false);
    private static final Map<String, Boolean> GDPR_ONLY = Map.of(
            "framework.soc2", false, "framework.gdpr", true, "framework.dora", false);
    private static final Map<String, Boolean> ALL = Map.of(
            "framework.soc2", true, "framework.gdpr", true, "framework.dora", true);
    private static final Map<String, Boolean> NONE = Map.of(
            "framework.soc2", false, "framework.gdpr", false, "framework.dora", false);

    @Override
    public String name() { return "compliance-framework-switch"; }

    @Override
    public Set<String> requires() { return Set.of("deploy"); }

    @Override
    public void execute(ServiceUrls urls, DimensionState state) throws Exception {
        var parser = new GoalYamlParser();
        List<ParsedGoal> parsedGoals = new ArrayList<>();

        for (String file : GOAL_FILES) {
            try (InputStream in = getClass().getClassLoader()
                    .getResourceAsStream("META-INF/desiredstate/goals/" + file)) {
                assertThat(in).as("Goal file %s must be on classpath", file).isNotNull();
                GoalParseResult result = parser.parse(in);
                Optional<Annotation> condition = result.annotations().forDocument("condition");
                parsedGoals.add(new ParsedGoal(result.goal(),
                        condition.map(a -> a.stringArg(0)).orElse(null)));
            }
        }

        // --- Transition 1: SOC2-only → SOC2+GDPR ---

        Set<String> soc2Goals = goalNames(buildRegistry(parsedGoals, SOC2_ONLY));
        Set<String> soc2GdprGoals = goalNames(buildRegistry(parsedGoals, SOC2_GDPR));

        Set<String> added1 = difference(soc2GdprGoals, soc2Goals);
        Set<String> removed1 = difference(soc2Goals, soc2GdprGoals);

        assertThat(added1)
                .as("SOC2→SOC2+GDPR: GDPR goals activate")
                .containsExactlyInAnyOrder("data-classification", "consent-tracking");
        assertThat(removed1)
                .as("SOC2→SOC2+GDPR: no goals removed")
                .isEmpty();
        assertThat(soc2GdprGoals)
                .as("SOC2→SOC2+GDPR: monitoring-agent stays")
                .contains("monitoring-agent");

        // --- Transition 2: SOC2+GDPR → GDPR-only ---

        Set<String> gdprGoals = goalNames(buildRegistry(parsedGoals, GDPR_ONLY));

        Set<String> added2 = difference(gdprGoals, soc2GdprGoals);
        Set<String> removed2 = difference(soc2GdprGoals, gdprGoals);

        assertThat(removed2)
                .as("SOC2+GDPR→GDPR: SOC2 goals deactivate")
                .containsExactlyInAnyOrder("access-policy", "audit-logging");
        assertThat(added2)
                .as("SOC2+GDPR→GDPR: no new goals")
                .isEmpty();
        assertThat(gdprGoals)
                .as("SOC2+GDPR→GDPR: monitoring-agent stays")
                .contains("monitoring-agent");

        // --- Transition 3: All → none ---

        Set<String> allGoals = goalNames(buildRegistry(parsedGoals, ALL));
        Set<String> noneGoals = goalNames(buildRegistry(parsedGoals, NONE));

        Set<String> removed3 = difference(allGoals, noneGoals);

        assertThat(noneGoals)
                .as("All→None: only monitoring-agent remains")
                .containsExactly("monitoring-agent");
        assertThat(removed3)
                .as("All→None: all conditional goals removed")
                .containsExactlyInAnyOrder("access-policy", "audit-logging",
                        "data-classification", "consent-tracking", "ict-risk-assessment");

        // --- Surgical precision: monitoring-agent never removed ---

        assertThat(removed1).doesNotContain("monitoring-agent");
        assertThat(removed2).doesNotContain("monitoring-agent");
        assertThat(removed3).doesNotContain("monitoring-agent");

        // --- Rollback asymmetry: audit-logging ---

        GoalDefinition auditGoal = parsedGoals.stream()
                .filter(pg -> "audit-logging".equals(pg.goal.name()))
                .findFirst().orElseThrow().goal;
        assertThat(auditGoal.rollback())
                .as("audit-logging rollback is asymmetric — deactivate only, no data deletion")
                .hasSize(1);
        assertThat(auditGoal.rollback().getFirst().name())
                .isEqualTo("deactivate-pipeline");

        // --- Rollback asymmetry: consent-tracking ---

        GoalDefinition consentGoal = parsedGoals.stream()
                .filter(pg -> "consent-tracking".equals(pg.goal.name()))
                .findFirst().orElseThrow().goal;
        assertThat(consentGoal.rollback())
                .as("consent-tracking rollback exports data before deactivation (GDPR Art. 17)")
                .hasSize(2);
        List<String> consentRollbackNames = consentGoal.rollback().stream()
                .map(s -> s.name()).toList();
        assertThat(consentRollbackNames)
                .containsExactly("export-consent-records", "deactivate-consent-tracker");

        // --- Audit trail: rollback steps differ from achieve steps ---

        for (ParsedGoal pg : parsedGoals) {
            if (pg.conditionExpr != null) {
                List<String> achieveNames = pg.goal.achieve().stream()
                        .map(s -> s.name()).toList();
                List<String> rollbackNames = pg.goal.rollback().stream()
                        .map(s -> s.name()).toList();
                assertThat(rollbackNames)
                        .as("%s rollback steps must differ from achieve steps", pg.goal.name())
                        .doesNotContainAnyElementsOf(achieveNames);
            }
        }

        // --- Ordering: consent-tracking after data-classification ---

        var planner = new GoalResolver();
        InMemoryGoalRegistry gdprRegistry = buildRegistry(parsedGoals, GDPR_ONLY);
        ResolvedGoalGraph gdprGraph = planner.plan("consent-tracking", gdprRegistry, g -> false);
        List<String> resolvedNames = gdprGraph.goals().stream()
                .map(ResolvedGoal::name).toList();
        int dataIdx = resolvedNames.indexOf("data-classification");
        int consentIdx = resolvedNames.indexOf("consent-tracking");
        assertThat(dataIdx)
                .as("data-classification must resolve before consent-tracking")
                .isLessThan(consentIdx);
    }

    private InMemoryGoalRegistry buildRegistry(List<ParsedGoal> goals, Map<String, Boolean> config) {
        var registry = new InMemoryGoalRegistry();
        for (ParsedGoal pg : goals) {
            if (isActivated(pg.conditionExpr, config)) {
                registry.register(pg.goal);
            }
        }
        return registry;
    }

    private boolean isActivated(String conditionExpr, Map<String, Boolean> config) {
        if (conditionExpr == null) { return true; }
        if (conditionExpr.startsWith("${") && conditionExpr.endsWith("}")) {
            String key = conditionExpr.substring(2, conditionExpr.length() - 1);
            return config.getOrDefault(key, false);
        }
        return false;
    }

    private Set<String> goalNames(InMemoryGoalRegistry registry) {
        Set<String> names = new LinkedHashSet<>();
        for (String name : List.of("monitoring-agent", "access-policy", "audit-logging",
                "data-classification", "consent-tracking", "ict-risk-assessment")) {
            if (registry.resolve(name).isPresent()) {
                names.add(name);
            }
        }
        return names;
    }

    private Set<String> difference(Set<String> a, Set<String> b) {
        return a.stream().filter(x -> !b.contains(x)).collect(Collectors.toSet());
    }

    private record ParsedGoal(GoalDefinition goal, String conditionExpr) {}
}
```

- [ ] **Step 2: Compile testing module**

```bash
mvn --batch-mode -o compile -f testing/pom.xml
```

Expected: BUILD SUCCESS

- [ ] **Step 3: Write Level23DimensionTest**

Create `topology-tests/src/test/java/io/casehub/ops/topology/env/Level23DimensionTest.java`:

```java
package io.casehub.ops.topology.env;

import io.casehub.ops.api.deployment.ApplicationDeploymentTarget;
import io.casehub.ops.testing.dimension.ComplianceFrameworkSwitchDimension;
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
        dimensions = {DeployDimension.class, ComplianceFrameworkSwitchDimension.class}
)
@Tag("integration-live")
class Level23DimensionTest {

    static ApplicationDeploymentTarget createTarget() {
        return TargetEnvironmentFactory.createTarget(
                TargetEnvironment.current(), Map.of());
    }

    @TestTemplate
    void dimension() {}
}
```

- [ ] **Step 4: Update INDEX.md**

Add Level 23 entry after Level 22.

- [ ] **Step 5: Install testing, test-compile topology-tests**

```bash
mvn --batch-mode -o install -f testing/pom.xml -DskipTests
mvn --batch-mode -o test-compile -f topology-tests/pom.xml
```

Expected: BUILD SUCCESS for both

- [ ] **Step 6: Run offline topology tests**

```bash
mvn --batch-mode -o test -f topology-tests/pom.xml
```

Expected: Same pre-existing 1 error (DeploymentCompilationTest), no regressions.

- [ ] **Step 7: Commit**

```bash
git add testing/src/main/java/io/casehub/ops/testing/dimension/ComplianceFrameworkSwitchDimension.java
git add topology-tests/src/test/java/io/casehub/ops/topology/env/Level23DimensionTest.java
git add topology-tests/src/test/resources/topologies/deployment/INDEX.md
git commit -m "feat: compliance framework switch — surgical invalidation test Refs #264"
```

## References

- `docs/specs/issue-264-level-compliance-framework/2026-12-08-compliance-framework-switch-design.md` — design spec
- `compliance/src/main/resources/META-INF/desiredstate/goals/*.yaml` — production goal files
- `testing/src/main/java/.../dimension/ConditionalGoalDimension.java` — `buildRegistry`/`isActivated` pattern
- `testing/src/main/java/.../dimension/ComplianceEscalationDimension.java` — rollback asymmetry pattern
- GitHub #264 — focal issue
