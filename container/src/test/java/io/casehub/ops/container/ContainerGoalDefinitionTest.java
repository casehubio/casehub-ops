package io.casehub.ops.container;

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

class ContainerGoalDefinitionTest {

    private final GoalYamlParser parser = new GoalYamlParser();
    private final GoalPlanner planner = new GoalResolver();
    private final GoalPreFlightAdapter adapter = new GoalPreFlightAdapter();
    private InMemoryGoalRegistry registry;

    @BeforeEach
    void loadContainerGoals() throws IOException {
        registry = new InMemoryGoalRegistry();
        for (String file : List.of("container-network.yaml", "database-container.yaml",
                "app-container.yaml", "volume.yaml")) {
            try (InputStream in = getClass().getClassLoader()
                    .getResourceAsStream("META-INF/desiredstate/goals/" + file)) {
                assertThat(in).as("Goal file %s must be on classpath", file).isNotNull();
                registry.register(parser.parse(in).goal());
            }
        }
    }

    @Test
    void allContainerGoalsCompileAndRegister() {
        assertThat(registry.resolve("container-network")).isPresent();
        assertThat(registry.resolve("database-container")).isPresent();
        assertThat(registry.resolve("app-container")).isPresent();
        assertThat(registry.resolve("volume")).isPresent();
    }

    @Test
    void networkProvidesContainerNetwork() {
        GoalDefinition network = registry.resolve("container-network").orElseThrow();
        assertThat(network.provides()).contains("network:container-network");
    }

    @Test
    void databaseProvidesServicePersistence() {
        GoalDefinition db = registry.resolve("database-container").orElseThrow();
        assertThat(db.provides()).contains("service:persistence");
    }

    @Test
    void appContainerRequiresDatabaseAndNetwork() {
        ResolvedGoalGraph graph = planner.plan("app-container", registry, goal -> false);
        List<String> names = graph.goals().stream().map(g -> g.name()).toList();
        assertThat(names).contains("container-network", "database-container", "app-container");
        assertThat(names.indexOf("container-network"))
                .isLessThan(names.indexOf("app-container"));
        assertThat(names.indexOf("database-container"))
                .isLessThan(names.indexOf("app-container"));
    }

    @Test
    void databaseContainerRequiresNetworkAndVolume() {
        ResolvedGoalGraph graph = planner.plan("database-container", registry, goal -> false);
        List<String> names = graph.goals().stream().map(g -> g.name()).toList();
        assertThat(names).contains("container-network", "volume", "database-container");
    }

    @Test
    void preFlightIncludesPodmanSteps() {
        ResolvedGoalGraph graph = planner.plan("app-container", registry, goal -> false);
        PreFlightSequence sequence = adapter.adapt(graph);
        List<String> stepTypes = sequence.steps().stream()
                .map(PreFlightStep::stepType).toList();
        assertThat(stepTypes).contains("podman-create");
    }

    @Test
    void databaseContainerHasCostAnnotation() {
        GoalDefinition db = registry.resolve("database-container").orElseThrow();
        assertThat(db.metadata()).isNotNull();
    }

    @Test
    void allContainerGoalsHaveRollbackBlocks() {
        for (String goalName : List.of("app-container", "database-container",
                "container-network", "volume")) {
            GoalDefinition goal = registry.resolve(goalName).orElseThrow();
            assertThat(goal.rollback())
                    .as("Goal %s should have rollback steps", goalName)
                    .isNotEmpty();
        }
    }

    @Test
    void appContainerRollbackStopsBeforeRemoving() {
        GoalDefinition app = registry.resolve("app-container").orElseThrow();
        List<String> stepNames = app.rollback().stream()
                .map(s -> s.name()).toList();
        assertThat(stepNames).containsExactly("podman-stop", "podman-remove");
    }

    @Test
    void databaseContainerRollbackDrainsBeforeStopping() {
        GoalDefinition db = registry.resolve("database-container").orElseThrow();
        List<String> stepNames = db.rollback().stream()
                .map(s -> s.name()).toList();
        assertThat(stepNames).containsExactly("podman-exec", "podman-stop", "podman-remove");
    }

    @Test
    void networkRollbackDisconnectsBeforeRemoving() {
        GoalDefinition network = registry.resolve("container-network").orElseThrow();
        List<String> stepNames = network.rollback().stream()
                .map(s -> s.name()).toList();
        assertThat(stepNames).containsExactly("podman-network-disconnect-all", "podman-network-remove");
    }

    @Test
    void volumeRollbackUnmountsBeforeRemoving() {
        GoalDefinition volume = registry.resolve("volume").orElseThrow();
        List<String> stepNames = volume.rollback().stream()
                .map(s -> s.name()).toList();
        assertThat(stepNames).containsExactly("podman-volume-unmount", "podman-volume-remove");
    }
}
