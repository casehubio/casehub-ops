package io.casehub.ops.deployment.adaptation;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.casehub.desiredstate.api.ActualState;
import io.casehub.desiredstate.api.CompilationResult;
import io.casehub.desiredstate.api.DesiredStateGraph;
import io.casehub.desiredstate.api.DesiredStateGraphFactory;
import io.casehub.desiredstate.api.NodeId;
import io.casehub.desiredstate.runtime.DefaultDesiredStateGraphFactory;
import io.casehub.desiredstate.api.Dependency;
import io.casehub.desiredstate.api.DesiredNode;
import io.casehub.desiredstate.api.HumanGating;
import io.casehub.ops.api.deployment.DeploymentGoals;
import io.casehub.ops.api.deployment.DeploymentNodeSpec;
import io.casehub.ops.api.deployment.GoalEntry;
import io.casehub.ops.deployment.DeploymentGoalLoader;
import io.casehub.ras.api.ActiveSituation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AdaptiveSituationRecompilerIntegrationTest {

    private final DesiredStateGraphFactory graphFactory = new DefaultDesiredStateGraphFactory();
    private final ActualState emptyActual = new ActualState(Map.of());

    private DeploymentAdaptiveSituationRecompiler recompiler;
    private DeploymentGoals goals;
    private DesiredStateGraph baseGraph;

    @BeforeEach
    void setUp() {
        recompiler = new DeploymentAdaptiveSituationRecompiler();
        recompiler.mapper = new ObjectMapper();

        var loader = new DeploymentGoalLoader();
        goals = loader.load("test-fsitrading-deployment.yaml");
        baseGraph = compileDeploymentGoals(goals, graphFactory);

        recompiler.register("t1", baseGraph, goals.adaptations(),
                Map.of("fsitrading.volatility-spike", Duration.ofMinutes(30),
                        "fsitrading.market-anomaly", Duration.ofMinutes(15),
                        "fsitrading.active-breach", Duration.ofHours(2)),
                graphFactory);
    }

    @Test
    void recompileReturnsEmptyForUnregisteredTenant() {
        var situation = activeSituation("fsitrading.volatility-spike", 0.85);
        var base = compileBase();
        var result = recompiler.recompile("unknown", base, emptyActual, situation, graphFactory);
        assertThat(result).isEmpty();
    }

    @Test
    void volatilitySpikeScalesRiskAgent() {
        var situation = activeSituation("fsitrading.volatility-spike", 0.85);
        var base = compileBase();

        var result = recompiler.recompile("t1", base, emptyActual, situation, graphFactory);

        assertThat(result).isPresent();
        var adapted = ((CompilationResult.SingleGraph) result.get()).graph();
        assertThat(adapted.nodes()).containsKey(NodeId.of("risk-agent"));
        assertThat(adapted.nodes()).containsKey(NodeId.of("risk-agent~2"));
    }

    @Test
    void multipleSituationsComposeCorrectly() {
        var base = compileBase();

        var volatility = activeSituation("fsitrading.volatility-spike", 0.85);
        var result1 = recompiler.recompile("t1", base, emptyActual, volatility, graphFactory);
        assertThat(result1).isPresent();
        var afterScale = ((CompilationResult.SingleGraph) result1.get()).graph();
        assertThat(afterScale.nodes()).containsKey(NodeId.of("risk-agent~2"));

        var anomaly = activeSituation("fsitrading.market-anomaly", 0.7);
        var result2 = recompiler.recompile("t1", afterScale, emptyActual, anomaly, graphFactory);
        assertThat(result2).isPresent();
        var afterBoth = ((CompilationResult.SingleGraph) result2.get()).graph();
        assertThat(afterBoth.nodes()).containsKey(NodeId.of("risk-agent~2"));
        assertThat(afterBoth.nodes()).containsKey(NodeId.of("trade-execution"));
    }

    @Test
    void unrelatedSituationReturnsEmpty() {
        var base = compileBase();
        var unrelated = activeSituation("unrelated.situation", 0.9);

        var result = recompiler.recompile("t1", base, emptyActual, unrelated, graphFactory);
        assertThat(result).isEmpty();
    }

    @Test
    void belowMinConfidenceDoesNotTrigger() {
        var base = compileBase();
        var lowConfidence = activeSituation("fsitrading.volatility-spike", 0.3);

        var result = recompiler.recompile("t1", base, emptyActual, lowConfidence, graphFactory);
        assertThat(result).isEmpty();
    }

    private DesiredStateGraph compileBase() {
        return baseGraph;
    }

    private static DesiredStateGraph compileDeploymentGoals(DeploymentGoals goals, DesiredStateGraphFactory factory) {
        var nodes = new java.util.ArrayList<DesiredNode>();
        var deps = new java.util.ArrayList<Dependency>();
        addEntries(goals.agents(), nodes, deps);
        addEntries(goals.channels(), nodes, deps);
        addEntries(goals.caseTypes(), nodes, deps);
        addEntries(goals.trust(), nodes, deps);
        addEntries(goals.endpoints(), nodes, deps);
        addEntries(goals.detections(), nodes, deps);
        addEntries(goals.applications(), nodes, deps);
        for (var entry : goals.pools()) {
            nodes.add(new DesiredNode(NodeId.of(entry.spec().nodeId()), entry.spec(), HumanGating.NONE));
            deps.add(new Dependency(NodeId.of(entry.spec().nodeId()), NodeId.of(entry.spec().applicationId())));
            if (entry.dependsOn() != null) {
                for (String dep : entry.dependsOn()) {
                    deps.add(new Dependency(NodeId.of(entry.spec().nodeId()), NodeId.of(dep)));
                }
            }
        }
        return factory.of(nodes, deps);
    }

    private static <S extends DeploymentNodeSpec> void addEntries(
            java.util.List<GoalEntry<S>> entries,
            java.util.ArrayList<DesiredNode> nodes,
            java.util.ArrayList<Dependency> deps) {
        for (var entry : entries) {
            nodes.add(new DesiredNode(NodeId.of(entry.spec().nodeId()), entry.spec(), HumanGating.NONE));
            if (entry.dependsOn() != null) {
                for (String dep : entry.dependsOn()) {
                    deps.add(new Dependency(NodeId.of(entry.spec().nodeId()), NodeId.of(dep)));
                }
            }
        }
    }

    private static ActiveSituation activeSituation(String situationId, double confidence) {
        return new ActiveSituation(situationId, "key1", "t1",
                confidence, Map.of(), Instant.now(), Instant.now(), 1);
    }
}
