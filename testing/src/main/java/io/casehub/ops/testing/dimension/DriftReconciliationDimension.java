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

        for (String file : List.of("agent.yaml", "channel.yaml")) {
            try (InputStream in = getClass().getClassLoader()
                    .getResourceAsStream("META-INF/desiredstate/goals/" + file)) {
                assertThat(in).isNotNull();
                registry.register(parser.parse(in).goal());
            }
        }

        GoalPlanner planner = new GoalResolver();

        // Phase 1: All goals satisfied — nothing to remediate
        ResolvedGoalGraph allSatisfied = planner.plan("channel", registry,
                goal -> true);
        assertThat(allSatisfied.unsatisfied())
                .as("When all goals are satisfied, no remediation needed")
                .isEmpty();

        // Phase 2: Channel drifts — only channel goal is unsatisfied
        ResolvedGoalGraph channelDrifted = planner.plan("channel", registry,
                goal -> !"channel".equals(goal.name()));

        List<String> unsatisfied = channelDrifted.unsatisfied().stream()
                .map(ResolvedGoal::name)
                .toList();
        assertThat(unsatisfied)
                .as("Only the drifted goal should need remediation")
                .containsExactly("channel");

        assertThat(unsatisfied)
                .as("Agent should NOT be in the remediation plan — it is still satisfied")
                .doesNotContain("agent");
    }
}
