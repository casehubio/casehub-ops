package io.casehub.ops.testing.dimension;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.desiredstate.goal.ConsumedOutput;
import io.casehub.desiredstate.goal.GoalDefinition;
import io.casehub.desiredstate.goal.GoalEdge;
import io.casehub.desiredstate.goal.ImpactKind;
import io.casehub.desiredstate.goal.InMemoryGoalRegistry;
import io.casehub.desiredstate.goal.ResolvedGoal;
import io.casehub.desiredstate.goal.ResolvedGoalGraph;
import io.casehub.desiredstate.goal.resolver.GoalResolver;
import io.casehub.desiredstate.goal.yaml.GoalYamlParser;
import java.io.InputStream;
import java.util.List;
import java.util.Set;

public class GracefulMigrationDimension implements TestDimension {

    @Override
    public String name() { return "graceful-migration"; }

    @Override
    public Set<String> requires() { return Set.of("deploy"); }

    @Override
    public void execute(ServiceUrls urls, DimensionState state) throws Exception {
        var parser = new GoalYamlParser();
        var registry = new InMemoryGoalRegistry();

        for (String file : List.of("self-hosted-database.yaml", "api-service.yaml")) {
            try (InputStream in = getClass().getClassLoader()
                    .getResourceAsStream("topologies/use-cases/UC-graceful-migration/" + file)) {
                assertThat(in).as("Goal file %s must be on classpath", file).isNotNull();
                registry.register(parser.parse(in).goal());
            }
        }

        GoalDefinition dbGoal = registry.resolve("self-hosted-database").orElseThrow();
        GoalDefinition serviceGoal = registry.resolve("api-service").orElseThrow();

        // --- Asymmetry: rollback has more steps than achieve ---

        assertThat(dbGoal.achieve())
                .as("Database achieve is a single terraform-apply")
                .hasSize(1);
        assertThat(dbGoal.rollback())
                .as("Database rollback has 3 steps: drain, export, destroy")
                .hasSize(3);

        // --- Ordering: strict rollback sequence ---

        List<String> rollbackNames = dbGoal.rollback().stream()
                .map(s -> s.name()).toList();
        assertThat(rollbackNames)
                .as("Rollback steps must be: drain → export → destroy")
                .containsExactly("drain-connections", "export-data", "terraform-destroy");

        // --- Data preservation: export step has no achieve counterpart ---

        List<String> achieveNames = dbGoal.achieve().stream()
                .map(s -> s.name()).toList();
        assertThat(achieveNames)
                .as("Achieve has only terraform-apply")
                .containsExactly("terraform-apply");
        assertThat(rollbackNames)
                .as("export-data exists in rollback but not in achieve")
                .contains("export-data");
        assertThat(achieveNames)
                .doesNotContain("export-data");

        // --- Structural cascade: database change invalidates consumers ---

        var planner = new GoalResolver();
        ResolvedGoalGraph graph = planner.plan("api-service", registry, goal -> false);

        List<GoalEdge> edges = graph.consumersOf("self-hosted-database");
        assertThat(edges)
                .as("self-hosted-database must have a consumer edge to api-service")
                .hasSize(1);

        GoalEdge edge = edges.getFirst();
        assertThat(edge.child()).isEqualTo("api-service");
        assertThat(edge.causesCascade())
                .as("Edge with DESTRUCTIVE consumed output must cause cascade")
                .isTrue();

        List<ConsumedOutput> consumed = edge.consumes();
        assertThat(consumed).hasSize(1);
        assertThat(consumed.getFirst().outputName()).isEqualTo("db-connection");
        assertThat(consumed.getFirst().impact()).isEqualTo(ImpactKind.DESTRUCTIVE);

        // --- Topological order ---

        List<String> resolvedNames = graph.goals().stream()
                .map(ResolvedGoal::name).toList();
        int dbIdx = resolvedNames.indexOf("self-hosted-database");
        int svcIdx = resolvedNames.indexOf("api-service");
        assertThat(dbIdx)
                .as("self-hosted-database must resolve before api-service")
                .isLessThan(svcIdx);

        // --- Cascade invalidation via planner ---

        ResolvedGoalGraph allSatisfied = planner.plan("api-service", registry,
                goal -> true);
        assertThat(allSatisfied.unsatisfied())
                .as("When all goals satisfied, no remediation needed")
                .isEmpty();

        ResolvedGoalGraph dbDrifted = planner.plan("api-service", registry,
                goal -> !"self-hosted-database".equals(goal.name()));

        List<String> unsatisfied = dbDrifted.unsatisfied().stream()
                .map(ResolvedGoal::name).toList();
        assertThat(unsatisfied)
                .as("When database drifts, api-service must also be invalidated")
                .contains("self-hosted-database", "api-service");

        // --- Service rollback is simple (symmetric) ---

        assertThat(serviceGoal.rollback())
                .as("api-service rollback is a single stop-service")
                .hasSize(1);
        assertThat(serviceGoal.rollback().getFirst().name())
                .isEqualTo("stop-service");
    }
}
