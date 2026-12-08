package io.casehub.ops.testing.dimension;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.desiredstate.goal.ConsumedOutput;
import io.casehub.desiredstate.goal.GoalDefinition;
import io.casehub.desiredstate.goal.GoalEdge;
import io.casehub.desiredstate.goal.GoalOutput;
import io.casehub.desiredstate.goal.ImpactKind;
import io.casehub.desiredstate.goal.InMemoryGoalRegistry;
import io.casehub.desiredstate.goal.ResolvedGoal;
import io.casehub.desiredstate.goal.ResolvedGoalGraph;
import io.casehub.desiredstate.goal.resolver.GoalResolver;
import io.casehub.desiredstate.goal.yaml.GoalYamlParser;
import java.io.InputStream;
import java.util.List;
import java.util.Set;

public class CredentialChangeDimension implements TestDimension {

    @Override
    public String name() { return "credential-change"; }

    @Override
    public Set<String> requires() { return Set.of("deploy"); }

    @Override
    public void execute(ServiceUrls urls, DimensionState state) throws Exception {
        var parser = new GoalYamlParser();
        var registry = new InMemoryGoalRegistry();

        for (String file : List.of("credential-provider.yaml", "api-registration.yaml")) {
            try (InputStream in = getClass().getClassLoader()
                    .getResourceAsStream("topologies/use-cases/UC-credential-change/" + file)) {
                assertThat(in).as("Goal file %s must be on classpath", file).isNotNull();
                registry.register(parser.parse(in).goal());
            }
        }

        var planner = new GoalResolver();

        // --- Correctness: structural dependency detection ---

        GoalDefinition providerGoal = registry.resolve("credential-provider").orElseThrow();
        assertThat(providerGoal.outputs())
                .as("credential-provider must declare api-credential output")
                .extracting(GoalOutput::name)
                .containsExactly("api-credential");

        ResolvedGoalGraph graph = planner.plan("api-registration", registry, goal -> false);

        List<GoalEdge> edges = graph.consumersOf("credential-provider");
        assertThat(edges)
                .as("credential-provider must have a consumer edge to api-registration")
                .hasSize(1);

        GoalEdge edge = edges.getFirst();
        assertThat(edge.child()).isEqualTo("api-registration");
        assertThat(edge.causesCascade())
                .as("Edge with DESTRUCTIVE consumed output must cause cascade")
                .isTrue();

        List<ConsumedOutput> consumed = edge.consumes();
        assertThat(consumed).hasSize(1);
        assertThat(consumed.getFirst().outputName()).isEqualTo("api-credential");
        assertThat(consumed.getFirst().impact()).isEqualTo(ImpactKind.DESTRUCTIVE);

        // --- Ordering: topological order ---

        List<String> resolvedNames = graph.goals().stream()
                .map(ResolvedGoal::name)
                .toList();
        int providerIdx = resolvedNames.indexOf("credential-provider");
        int registrationIdx = resolvedNames.indexOf("api-registration");
        assertThat(providerIdx)
                .as("credential-provider must resolve before api-registration")
                .isLessThan(registrationIdx);

        // --- Audit trail: distinct step names ---

        GoalDefinition registrationGoal = registry.resolve("api-registration").orElseThrow();
        List<String> achieveNames = registrationGoal.achieve().stream()
                .map(s -> s.name()).toList();
        List<String> rollbackNames = registrationGoal.rollback().stream()
                .map(s -> s.name()).toList();

        assertThat(achieveNames)
                .as("api-registration achieve step")
                .containsExactly("register-api");
        assertThat(rollbackNames)
                .as("api-registration rollback step — deregister, not register")
                .containsExactly("deregister-api");
        assertThat(rollbackNames)
                .as("Rollback step names must differ from achieve step names for audit trail clarity")
                .doesNotContainAnyElementsOf(achieveNames);

        // --- Cascade invalidation via planner ---

        ResolvedGoalGraph allSatisfied = planner.plan("api-registration", registry,
                goal -> true);
        assertThat(allSatisfied.unsatisfied())
                .as("When all goals are satisfied, no remediation needed")
                .isEmpty();

        ResolvedGoalGraph providerDrifted = planner.plan("api-registration", registry,
                goal -> !"credential-provider".equals(goal.name()));

        List<String> unsatisfied = providerDrifted.unsatisfied().stream()
                .map(ResolvedGoal::name)
                .toList();
        assertThat(unsatisfied)
                .as("When credential-provider drifts, api-registration must also be invalidated")
                .contains("credential-provider", "api-registration");
    }
}
