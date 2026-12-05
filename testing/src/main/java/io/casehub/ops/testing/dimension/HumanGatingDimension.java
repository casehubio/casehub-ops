package io.casehub.ops.testing.dimension;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.desiredstate.api.HumanGating;
import io.casehub.desiredstate.goal.GoalDefinition;
import io.casehub.desiredstate.goal.GoalPlanner;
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
                assertThat(in).as("Goal file %s must be on classpath", file).isNotNull();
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
