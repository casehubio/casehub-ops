package io.casehub.ops.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.desiredstate.goal.GoalDefinition;
import io.casehub.desiredstate.goal.GoalPlanner;
import io.casehub.desiredstate.goal.InMemoryGoalRegistry;
import io.casehub.desiredstate.goal.ResolvedGoalGraph;
import io.casehub.desiredstate.goal.playbook.GoalPreFlightAdapter;
import io.casehub.desiredstate.goal.playbook.PreFlightSequence;
import io.casehub.desiredstate.goal.playbook.PreFlightStep;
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
    private final GoalPreFlightAdapter adapter = new GoalPreFlightAdapter();
    private InMemoryGoalRegistry registry;

    @BeforeEach
    void loadDeploymentGoals() throws IOException {
        registry = new InMemoryGoalRegistry();
        for (String file : List.of("agent.yaml", "channel.yaml", "pool.yaml",
                "application.yaml", "trust-policy.yaml", "endpoint.yaml",
                "detection.yaml", "case-type.yaml")) {
            try (InputStream in = getClass().getClassLoader()
                    .getResourceAsStream("META-INF/desiredstate/goals/" + file)) {
                assertThat(in).as("Goal file %s must be on classpath", file).isNotNull();
                registry.register(parser.parse(in).goal());
            }
        }
    }

    @Test
    void allDeploymentGoalsCompileAndRegister() {
        assertThat(registry.resolve("agent")).isPresent();
        assertThat(registry.resolve("channel")).isPresent();
        assertThat(registry.resolve("pool")).isPresent();
        assertThat(registry.resolve("application")).isPresent();
        assertThat(registry.resolve("trust-policy")).isPresent();
        assertThat(registry.resolve("endpoint")).isPresent();
        assertThat(registry.resolve("detection")).isPresent();
        assertThat(registry.resolve("case-type")).isPresent();
    }

    @Test
    void agentGoalProvidesAgentRuntime() {
        GoalDefinition agent = registry.resolve("agent").orElseThrow();
        assertThat(agent.provides()).contains("service:agent-runtime");
    }

    @Test
    void channelGoalRequiresAgent() {
        GoalDefinition channel = registry.resolve("channel").orElseThrow();
        assertThat(channel.requires()).isNotEmpty();
    }

    @Test
    void backwardChainingResolvesChannelDependencies() {
        ResolvedGoalGraph graph = planner.plan("channel", registry, goal -> false);
        List<String> names = graph.goals().stream().map(g -> g.name()).toList();
        assertThat(names).contains("agent", "channel");
        assertThat(names.indexOf("agent")).isLessThan(names.indexOf("channel"));
    }

    @Test
    void poolGoalRequiresApplication() {
        ResolvedGoalGraph graph = planner.plan("pool", registry, goal -> false);
        List<String> names = graph.goals().stream().map(g -> g.name()).toList();
        assertThat(names).contains("application", "pool");
        assertThat(names.indexOf("application")).isLessThan(names.indexOf("pool"));
    }

    @Test
    void preFlightIncludesProvisionSteps() {
        ResolvedGoalGraph graph = planner.plan("agent", registry, goal -> false);
        PreFlightSequence sequence = adapter.adapt(graph);
        List<String> stepTypes = sequence.steps().stream()
                .map(PreFlightStep::stepType).toList();
        assertThat(stepTypes).contains("provision");
    }

    @Test
    void agentGoalUsesHealthCheckProbe() {
        GoalDefinition agent = registry.resolve("agent").orElseThrow();
        assertThat(agent.satisfiedWhen()).isNotEmpty();
        assertThat(agent.satisfiedWhen().get(0).stepType()).isEqualTo("health-check");
    }

    @Test
    void channelGoalUsesForEach() {
        GoalDefinition channel = registry.resolve("channel").orElseThrow();
        assertThat(channel.hasForEach()).isTrue();
        assertThat(channel.forEach()).isEqualTo("${topology.channels}");
    }

    @Test
    void allDeploymentGoalsHaveRollbackBlocks() {
        for (String goalName : List.of("agent", "channel", "pool", "application",
                "trust-policy", "endpoint", "detection", "case-type")) {
            GoalDefinition goal = registry.resolve(goalName).orElseThrow();
            assertThat(goal.rollback())
                    .as("Goal %s should have rollback steps", goalName)
                    .isNotEmpty();
        }
    }

    @Test
    void agentRollbackRevokesCredentialsBeforeDeregistering() {
        GoalDefinition agent = registry.resolve("agent").orElseThrow();
        List<String> stepNames = agent.rollback().stream().map(s -> s.name()).toList();
        assertThat(stepNames).containsExactly("revoke-credentials", "deregister");
    }

    @Test
    void channelRollbackDrainsBeforeClosing() {
        GoalDefinition channel = registry.resolve("channel").orElseThrow();
        List<String> stepNames = channel.rollback().stream().map(s -> s.name()).toList();
        assertThat(stepNames).containsExactly("drain-messages", "close-channel", "deregister");
    }

    @Test
    void poolRollbackDrainsBeforeDeregistering() {
        GoalDefinition pool = registry.resolve("pool").orElseThrow();
        List<String> stepNames = pool.rollback().stream().map(s -> s.name()).toList();
        assertThat(stepNames).containsExactly("drain-pool", "deregister");
    }

    @Test
    void caseTypeRollbackArchivesBeforeDeactivating() {
        GoalDefinition caseType = registry.resolve("case-type").orElseThrow();
        List<String> stepNames = caseType.rollback().stream().map(s -> s.name()).toList();
        assertThat(stepNames).containsExactly("archive-open-cases", "deactivate");
    }

    @Test
    void trustPolicyRollbackNotifiesAffectedAgents() {
        GoalDefinition trust = registry.resolve("trust-policy").orElseThrow();
        List<String> stepNames = trust.rollback().stream().map(s -> s.name()).toList();
        assertThat(stepNames).containsExactly("revoke-policy", "notify-affected-agents");
    }

    @Test
    void driftDetectionReturnsUnsatisfiedGoals() {
        ResolvedGoalGraph allSatisfied = planner.plan("channel", registry, goal -> true);
        assertThat(allSatisfied.unsatisfied()).isEmpty();

        ResolvedGoalGraph agentDrifted = planner.plan("channel", registry,
                goal -> !"agent".equals(goal.name()));
        List<String> unsatisfied = agentDrifted.unsatisfied().stream()
                .map(g -> g.name()).toList();
        assertThat(unsatisfied).contains("agent");
    }
}
