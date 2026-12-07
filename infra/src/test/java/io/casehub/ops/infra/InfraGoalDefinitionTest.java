/*
 * Copyright 2026-Present The Case Hub Authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.casehub.ops.infra;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.desiredstate.goal.GoalDefinition;
import io.casehub.desiredstate.goal.GoalPlanner;
import io.casehub.desiredstate.goal.InMemoryGoalRegistry;
import io.casehub.desiredstate.goal.ResolvedGoal;
import io.casehub.desiredstate.goal.ResolvedGoalGraph;
import io.casehub.desiredstate.goal.playbook.GoalPreFlightAdapter;
import io.casehub.desiredstate.goal.playbook.PreFlightSequence;
import io.casehub.desiredstate.goal.playbook.PreFlightStep;
import io.casehub.desiredstate.goal.resolver.GoalResolver;
import io.casehub.desiredstate.goal.yaml.GoalYamlParser;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class InfraGoalDefinitionTest {

    private final GoalYamlParser parser = new GoalYamlParser();
    private final GoalPlanner planner = new GoalResolver();
    private final GoalPreFlightAdapter adapter = new GoalPreFlightAdapter();
    private InMemoryGoalRegistry registry;

    @BeforeEach
    void loadInfraGoals() throws IOException {
        registry = new InMemoryGoalRegistry();
        for (String file : List.of("vpc.yaml", "web-server.yaml", "database.yaml")) {
            try (InputStream in = getClass().getClassLoader()
                    .getResourceAsStream("META-INF/desiredstate/goals/" + file)) {
                assertThat(in).as("Goal file %s must be on classpath", file).isNotNull();
                registry.register(parser.parse(in).goal());
            }
        }
    }

    @Test
    void infrastructureGoalsCompileAndRegister() {
        assertThat(registry.resolve("vpc")).isPresent();
        assertThat(registry.resolve("web-server")).isPresent();
        assertThat(registry.resolve("database")).isPresent();
    }

    @Test
    void vpcGoalUsesConditionProbes() {
        GoalDefinition vpc = registry.resolve("vpc").orElseThrow();
        assertThat(vpc.satisfiedWhen()).isNotEmpty();
        assertThat(vpc.satisfiedWhen().get(0).stepType()).isEqualTo("terraform-state");
    }

    @Test
    void backwardChainingResolvesWebServerChain() {
        ResolvedGoalGraph graph = planner.plan("web-server", registry, goal -> false);

        List<String> names = graph.goals().stream()
                .map(g -> g.name())
                .toList();
        assertThat(names).contains("vpc", "web-server");
        assertThat(names.indexOf("vpc")).isLessThan(names.indexOf("web-server"));
    }

    @Test
    void backwardChainingResolvesDatabaseChain() {
        ResolvedGoalGraph graph = planner.plan("database", registry, goal -> false);

        List<String> names = graph.goals().stream()
                .map(g -> g.name())
                .toList();
        assertThat(names).contains("vpc", "database");
        assertThat(names.indexOf("vpc")).isLessThan(names.indexOf("database"));
    }

    @Test
    void preFlightIncludesTerraformActions() {
        ResolvedGoalGraph graph = planner.plan("database", registry, goal -> false);
        PreFlightSequence sequence = adapter.adapt(graph);

        List<String> stepTypes = sequence.steps().stream()
                .map(PreFlightStep::stepType)
                .toList();
        assertThat(stepTypes).contains("terraform-apply");
    }

    @Test
    void driftDetectionReturnsUnsatisfiedGoals() {
        ResolvedGoalGraph allSatisfied = planner.plan("database", registry, goal -> true);
        assertThat(allSatisfied.unsatisfied()).isEmpty();

        ResolvedGoalGraph vpcDrifted = planner.plan("database", registry,
                goal -> !"vpc".equals(goal.name()));

        List<String> unsatisfied = vpcDrifted.unsatisfied().stream()
                .map(ResolvedGoal::name)
                .toList();
        assertThat(unsatisfied).contains("vpc");

        PreFlightSequence sequence = adapter.adapt(vpcDrifted);
        List<String> goalNames = sequence.steps().stream()
                .map(PreFlightStep::goalName)
                .distinct()
                .toList();
        assertThat(goalNames).contains("vpc");
    }

    @Test
    void forEachFieldParsedFromWebServerGoal() {
        GoalDefinition webServer = registry.resolve("web-server").orElseThrow();
        assertThat(webServer.hasForEach()).isTrue();
        assertThat(webServer.forEach()).isEqualTo("${config.web-servers}");
    }

    @Test
    void forEachExpansionProducesMultipleGoals() {
        GoalDefinition template = registry.resolve("web-server").orElseThrow();
        assertThat(template.hasForEach()).isTrue();

        List<GoalDefinition> expanded = expandForEach(template,
                List.of("web-1", "web-2", "web-3"));

        assertThat(expanded).hasSize(3);
        assertThat(expanded.get(0).name()).isEqualTo("web-server-web-1");
        assertThat(expanded.get(1).name()).isEqualTo("web-server-web-2");
        assertThat(expanded.get(2).name()).isEqualTo("web-server-web-3");

        InMemoryGoalRegistry expandedRegistry = new InMemoryGoalRegistry();
        expandedRegistry.register(registry.resolve("vpc").orElseThrow());
        expanded.forEach(expandedRegistry::register);

        for (GoalDefinition goal : expanded) {
            ResolvedGoalGraph graph = planner.plan(goal.name(), expandedRegistry, g -> false);
            List<String> names = graph.goals().stream().map(g -> g.name()).toList();
            assertThat(names).contains("vpc", goal.name());
        }
    }

    @Test
    void allInfraGoalsHaveRollbackBlocks() {
        for (String goalName : List.of("vpc", "web-server", "database")) {
            GoalDefinition goal = registry.resolve(goalName).orElseThrow();
            assertThat(goal.rollback())
                    .as("Goal %s should have rollback steps", goalName)
                    .isNotEmpty();
        }
    }

    @Test
    void databaseRollbackSnapshotsBeforeDestroying() {
        GoalDefinition db = registry.resolve("database").orElseThrow();
        List<String> stepNames = db.rollback().stream()
                .map(s -> s.name()).toList();
        assertThat(stepNames).containsExactly("rds-create-snapshot", "terraform-destroy");
    }

    @Test
    void vpcRollbackVerifiesNoAttachmentsBeforeDestroying() {
        GoalDefinition vpc = registry.resolve("vpc").orElseThrow();
        List<String> stepNames = vpc.rollback().stream()
                .map(s -> s.name()).toList();
        assertThat(stepNames).containsExactly("terraform-verify-no-attachments", "terraform-destroy");
    }

    @Test
    void webServerRollbackDrainsBeforeDestroying() {
        GoalDefinition ws = registry.resolve("web-server").orElseThrow();
        List<String> stepNames = ws.rollback().stream()
                .map(s -> s.name()).toList();
        assertThat(stepNames.getFirst()).isEqualTo("drain-connections");
    }

    private List<GoalDefinition> expandForEach(GoalDefinition template, List<String> items) {
        List<GoalDefinition> result = new ArrayList<>();
        for (String item : items) {
            result.add(GoalDefinition.builder(template.name() + "-" + item)
                    .description(template.description())
                    .provides(template.provides())
                    .requires(template.requires())
                    .satisfiedWhen(template.satisfiedWhen())
                    .achieve(template.achieve())
                    .metadata(template.metadata())
                    .priority(template.priority())
                    .build());
        }
        return result;
    }
}
