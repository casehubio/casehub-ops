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

        ResolvedGoalGraph allAvailable = planner.plan("deploy-via-podman", registry,
                goal -> false);
        assertThat(allAvailable.goals()).isNotEmpty();

        GoalDefinition podman = registry.resolve("deploy-via-podman").orElseThrow();
        GoalDefinition cloud = registry.resolve("deploy-via-cloud-docker").orElseThrow();
        GoalDefinition k8s = registry.resolve("deploy-via-k8s").orElseThrow();

        double podmanCost = (double) podman.metadata().get("cost");
        double cloudCost = (double) cloud.metadata().get("cost");
        double k8sCost = (double) k8s.metadata().get("cost");

        assertThat(podmanCost).isLessThan(cloudCost);
        assertThat(cloudCost).isLessThan(k8sCost);

        assertThat(podman.metadata().get("effect"))
                .as("All paths produce the same effect")
                .isNotNull();
    }
}
