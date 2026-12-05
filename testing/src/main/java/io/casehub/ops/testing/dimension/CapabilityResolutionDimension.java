package io.casehub.ops.testing.dimension;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.desiredstate.goal.GoalDefinition;
import io.casehub.desiredstate.goal.InMemoryGoalRegistry;
import io.casehub.desiredstate.goal.ResolvedGoalGraph;
import io.casehub.desiredstate.goal.resolver.GoalResolver;
import io.casehub.desiredstate.goal.yaml.GoalYamlParser;
import java.io.InputStream;
import java.util.List;
import java.util.Set;

public class CapabilityResolutionDimension implements TestDimension {

    @Override
    public String name() { return "capability-resolution"; }

    @Override
    public Set<String> requires() { return Set.of("deploy"); }

    @Override
    public void execute(ServiceUrls urls, DimensionState state) throws Exception {
        var parser = new GoalYamlParser();
        var registry = new InMemoryGoalRegistry();

        for (String file : List.of("container-network.yaml", "volume.yaml",
                "database-container.yaml", "app-container.yaml")) {
            try (InputStream in = getClass().getClassLoader()
                    .getResourceAsStream("META-INF/desiredstate/goals/" + file)) {
                assertThat(in).as("Goal file %s must be on classpath", file).isNotNull();
                registry.register(parser.parse(in).goal());
            }
        }

        var planner = new GoalResolver();

        ResolvedGoalGraph graph = planner.plan("app-container", registry, goal -> false);
        List<String> resolvedNames = graph.goals().stream()
                .map(g -> g.name())
                .toList();

        assertThat(resolvedNames)
                .as("Planner should resolve capability requirements to concrete providers")
                .isNotEmpty();

        assertThat(graph.goals().stream()
                .flatMap(g -> g.definition().provides().stream())
                .toList())
                .as("Resolved goals must collectively provide required capabilities")
                .contains("service:persistence", "network:container-network");

        List<String> roots = graph.goals().stream()
                .filter(g -> "container-network".equals(g.name()) || "volume".equals(g.name()))
                .map(g -> g.name())
                .toList();
        assertThat(roots)
                .as("Root infrastructure goals should appear in the resolved graph")
                .containsExactlyInAnyOrder("container-network", "volume");

        int netIdx = resolvedNames.indexOf("container-network");
        int dbIdx = resolvedNames.indexOf("database-container");
        int appIdx = resolvedNames.indexOf("app-container");
        assertThat(netIdx).as("Network before database").isLessThan(dbIdx);
        assertThat(dbIdx).as("Database before app").isLessThan(appIdx);
    }
}
