package io.casehub.ops.service.goal;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.desiredstate.api.CompilationResult;
import io.casehub.desiredstate.api.DesiredStateGraph;
import io.casehub.desiredstate.api.DesiredStateGraphFactory;
import io.casehub.desiredstate.goal.GoalPlanner;
import io.casehub.desiredstate.goal.GoalRegistry;
import io.casehub.desiredstate.goal.InMemoryGoalRegistry;
import io.casehub.desiredstate.goal.ResolvedGoalGraph;
import io.casehub.desiredstate.goal.adapter.GoalGraphCompiler;
import io.casehub.desiredstate.goal.resolver.GoalResolver;
import io.casehub.desiredstate.goal.yaml.GoalYamlParser;
import io.casehub.desiredstate.runtime.DefaultDesiredStateGraphFactory;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class GoalCompilationWiringTest {

    private GoalRegistry registry;
    private GoalPlanner planner;
    private GoalGraphCompiler compiler;
    private DesiredStateGraphFactory graphFactory;

    @BeforeEach
    void setUp() throws IOException {
        var parser = new GoalYamlParser();
        registry = new InMemoryGoalRegistry();
        planner = new GoalResolver();
        compiler = new GoalCompilationProducer().goalGraphCompiler();
        graphFactory = new DefaultDesiredStateGraphFactory();

        for (String file : List.of("container-network.yaml", "volume.yaml",
                "database-container.yaml", "app-container.yaml")) {
            try (InputStream in = getClass().getClassLoader()
                    .getResourceAsStream("META-INF/desiredstate/goals/" + file)) {
                assertThat(in).as("Goal file %s must be on classpath", file).isNotNull();
                registry.register(parser.parse(in).goal());
            }
        }
    }

    @Test
    void goalGraphCompilerProducesDesiredStateGraph() {
        ResolvedGoalGraph resolved = planner.plan("app-container", registry, goal -> false);
        assertThat(resolved.goals()).isNotEmpty();

        CompilationResult result = compiler.compile(resolved, graphFactory);
        assertThat(result).isInstanceOf(CompilationResult.SingleGraph.class);

        DesiredStateGraph graph = ((CompilationResult.SingleGraph) result).graph();
        assertThat(graph.nodes()).isNotEmpty();
    }

    @Test
    void fullPipelineResolvesAndCompilesContainerGoals() {
        ResolvedGoalGraph resolved = planner.plan("app-container", registry, goal -> false);

        CompilationResult result = compiler.compile(resolved, graphFactory);
        DesiredStateGraph graph = ((CompilationResult.SingleGraph) result).graph();

        assertThat(graph.nodes()).hasSizeGreaterThanOrEqualTo(4);
    }

    @Test
    void registryPopulatedFromClasspathGoals() {
        assertThat(registry.resolve("container-network")).isPresent();
        assertThat(registry.resolve("volume")).isPresent();
        assertThat(registry.resolve("database-container")).isPresent();
        assertThat(registry.resolve("app-container")).isPresent();
    }
}
