package io.casehub.ops.testing.dimension;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.desiredstate.goal.GoalDefinition;
import io.casehub.desiredstate.goal.InMemoryGoalRegistry;
import io.casehub.desiredstate.goal.resolver.goap.GoapAction;
import io.casehub.desiredstate.goal.resolver.goap.GoapPlanner;
import io.casehub.desiredstate.goal.resolver.goap.GoapWorldState;
import io.casehub.desiredstate.goal.yaml.GoalYamlParser;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

        GoalDefinition podman = registry.resolve("deploy-via-podman").orElseThrow();
        GoalDefinition cloud = registry.resolve("deploy-via-cloud-docker").orElseThrow();
        GoalDefinition k8s = registry.resolve("deploy-via-k8s").orElseThrow();

        List<GoalDefinition> allGoals = List.of(podman, cloud, k8s);
        for (GoalDefinition goal : allGoals) {
            assertThat(goal.metadata()).containsKey("effect");
            assertThat(goal.metadata()).containsKey("precondition");
            assertThat(goal.metadata()).containsKey("cost");
        }

        @SuppressWarnings("unchecked")
        Map<String, Boolean> podmanEffect = (Map<String, Boolean>) podman.metadata().get("effect");
        @SuppressWarnings("unchecked")
        Map<String, Boolean> cloudEffect = (Map<String, Boolean>) cloud.metadata().get("effect");
        @SuppressWarnings("unchecked")
        Map<String, Boolean> k8sEffect = (Map<String, Boolean>) k8s.metadata().get("effect");
        assertThat(podmanEffect).as("All paths produce the same effect")
                .isEqualTo(cloudEffect).isEqualTo(k8sEffect);

        List<GoapAction> actions = allGoals.stream().map(this::toGoapAction).toList();
        var planner = new GoapPlanner();
        Set<String> desiredEffect = Set.of("app-running");

        GoapWorldState allAvailable = GoapWorldState.closedWorld(Map.of(
                "podman-socket", true, "cloud-credentials", true, "k8s-cluster", true));
        List<GoapAction> cheapestPlan = planner.plan(allAvailable, desiredEffect, actions);
        assertThat(cheapestPlan).hasSize(1);
        assertThat(cheapestPlan.getFirst().name())
                .as("With all paths available, selects cheapest (podman, cost 2)")
                .isEqualTo("deploy-via-podman");

        GoapWorldState noPodman = GoapWorldState.closedWorld(Map.of(
                "podman-socket", false, "cloud-credentials", true, "k8s-cluster", true));
        List<GoapAction> fallbackPlan = planner.plan(noPodman, desiredEffect, actions);
        assertThat(fallbackPlan).hasSize(1);
        assertThat(fallbackPlan.getFirst().name())
                .as("Without podman, selects next cheapest (cloud-docker, cost 5)")
                .isEqualTo("deploy-via-cloud-docker");

        GoapWorldState onlyK8s = GoapWorldState.closedWorld(Map.of(
                "podman-socket", false, "cloud-credentials", false, "k8s-cluster", true));
        List<GoapAction> lastResort = planner.plan(onlyK8s, desiredEffect, actions);
        assertThat(lastResort).hasSize(1);
        assertThat(lastResort.getFirst().name())
                .as("With only k8s available, selects k8s (cost 10)")
                .isEqualTo("deploy-via-k8s");
    }

    @SuppressWarnings("unchecked")
    private GoapAction toGoapAction(GoalDefinition goal) {
        Map<String, Object> meta = goal.metadata();
        Map<String, Boolean> effects = meta.containsKey("effect")
                ? (Map<String, Boolean>) meta.get("effect")
                : Map.of(goal.name(), true);
        Map<String, Boolean> preconditions = meta.containsKey("precondition")
                ? new HashMap<>((Map<String, Boolean>) meta.get("precondition"))
                : new HashMap<>();
        double cost = meta.containsKey("cost") ? ((Number) meta.get("cost")).doubleValue() : 1.0;
        return new GoapAction(goal.name(), preconditions, effects, cost);
    }
}
