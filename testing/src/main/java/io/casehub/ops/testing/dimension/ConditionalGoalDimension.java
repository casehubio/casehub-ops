package io.casehub.ops.testing.dimension;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.desiredstate.goal.GoalDefinition;
import io.casehub.desiredstate.goal.GoalPlanner;
import io.casehub.desiredstate.goal.InMemoryGoalRegistry;
import io.casehub.desiredstate.goal.ResolvedGoal;
import io.casehub.desiredstate.goal.ResolvedGoalGraph;
import io.casehub.desiredstate.goal.resolver.GoalResolver;
import io.casehub.desiredstate.goal.yaml.GoalParseResult;
import io.casehub.desiredstate.goal.yaml.GoalYamlParser;
import io.casehub.yaml.core.annotation.Annotation;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

public class ConditionalGoalDimension implements TestDimension {

    @Override
    public String name() { return "conditional-goals"; }

    @Override
    public Set<String> requires() { return Set.of("deploy"); }

    @Override
    public void execute(ServiceUrls urls, DimensionState state) throws Exception {
        var parser = new GoalYamlParser();
        List<ParsedGoal> parsedGoals = new ArrayList<>();

        for (String file : List.of("monitoring-agent.yaml", "access-policy.yaml",
                "audit-logging.yaml", "data-classification.yaml",
                "consent-tracking.yaml", "ict-risk-assessment.yaml")) {
            try (InputStream in = getClass().getClassLoader()
                    .getResourceAsStream("META-INF/desiredstate/goals/" + file)) {
                assertThat(in).as("Goal file %s must be on classpath", file).isNotNull();
                GoalParseResult result = parser.parse(in);
                Optional<Annotation> condition = result.annotations().forDocument("condition");
                parsedGoals.add(new ParsedGoal(result.goal(),
                        condition.map(a -> a.stringArg(0)).orElse(null)));
            }
        }

        Map<String, String> conditionMap = new LinkedHashMap<>();
        parsedGoals.forEach(pg -> conditionMap.put(pg.goal.name(), pg.conditionExpr));

        Set<String> soc2Goals = filterByCondition(conditionMap, "${framework.soc2}");
        assertThat(soc2Goals)
                .as("SOC2-conditional goals")
                .containsExactlyInAnyOrder("access-policy", "audit-logging");

        Set<String> gdprGoals = filterByCondition(conditionMap, "${framework.gdpr}");
        assertThat(gdprGoals)
                .as("GDPR-conditional goals")
                .containsExactlyInAnyOrder("data-classification", "consent-tracking");

        Set<String> doraGoals = filterByCondition(conditionMap, "${framework.dora}");
        assertThat(doraGoals)
                .as("DORA-conditional goals")
                .containsExactly("ict-risk-assessment");

        Set<String> unconditionalGoals = filterByCondition(conditionMap, null);
        assertThat(unconditionalGoals)
                .as("Unconditional goals — always active")
                .containsExactlyInAnyOrder("monitoring-agent");

        GoalPlanner planner = new GoalResolver();

        InMemoryGoalRegistry soc2Registry = buildRegistry(parsedGoals,
                Map.of("framework.soc2", true, "framework.gdpr", false, "framework.dora", false));
        ResolvedGoalGraph soc2Graph = planner.plan("access-policy", soc2Registry, g -> false);
        assertThat(goalNames(soc2Graph))
                .as("SOC2 plan for access-policy resolves monitoring-agent dependency")
                .containsExactlyInAnyOrder("monitoring-agent", "access-policy");
        assertThat(soc2Registry.resolve("data-classification"))
                .as("GDPR goal excluded under SOC2-only config")
                .isEmpty();
        assertThat(soc2Registry.resolve("ict-risk-assessment"))
                .as("DORA goal excluded under SOC2-only config")
                .isEmpty();

        InMemoryGoalRegistry gdprRegistry = buildRegistry(parsedGoals,
                Map.of("framework.soc2", false, "framework.gdpr", true, "framework.dora", false));
        ResolvedGoalGraph gdprGraph = planner.plan("consent-tracking", gdprRegistry, g -> false);
        assertThat(goalNames(gdprGraph))
                .as("GDPR plan for consent-tracking resolves data-classification dependency")
                .containsExactlyInAnyOrder("data-classification", "consent-tracking");
        assertThat(gdprRegistry.resolve("access-policy"))
                .as("SOC2 goal excluded under GDPR-only config")
                .isEmpty();

        InMemoryGoalRegistry doraRegistry = buildRegistry(parsedGoals,
                Map.of("framework.soc2", false, "framework.gdpr", false, "framework.dora", true));
        ResolvedGoalGraph doraGraph = planner.plan("ict-risk-assessment", doraRegistry, g -> false);
        assertThat(goalNames(doraGraph))
                .as("DORA plan resolves ict-risk-assessment with no extra dependencies")
                .containsExactlyInAnyOrder("ict-risk-assessment");

        InMemoryGoalRegistry allRegistry = buildRegistry(parsedGoals,
                Map.of("framework.soc2", true, "framework.gdpr", true, "framework.dora", true));
        assertThat(allRegistry.resolve("access-policy")).isPresent();
        assertThat(allRegistry.resolve("data-classification")).isPresent();
        assertThat(allRegistry.resolve("ict-risk-assessment")).isPresent();
    }

    private InMemoryGoalRegistry buildRegistry(List<ParsedGoal> goals, Map<String, Boolean> config) {
        var registry = new InMemoryGoalRegistry();
        for (ParsedGoal pg : goals) {
            if (isActivated(pg.conditionExpr, config)) {
                registry.register(pg.goal);
            }
        }
        return registry;
    }

    private boolean isActivated(String conditionExpr, Map<String, Boolean> config) {
        if (conditionExpr == null) { return true; }
        if (conditionExpr.startsWith("${") && conditionExpr.endsWith("}")) {
            String key = conditionExpr.substring(2, conditionExpr.length() - 1);
            return config.getOrDefault(key, false);
        }
        return false;
    }

    private Set<String> filterByCondition(Map<String, String> conditions, String expr) {
        return conditions.entrySet().stream()
                .filter(e -> expr == null ? e.getValue() == null : expr.equals(e.getValue()))
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
    }

    private Set<String> goalNames(ResolvedGoalGraph graph) {
        return graph.goals().stream().map(ResolvedGoal::name).collect(Collectors.toSet());
    }

    private record ParsedGoal(GoalDefinition goal, String conditionExpr) {}
}
