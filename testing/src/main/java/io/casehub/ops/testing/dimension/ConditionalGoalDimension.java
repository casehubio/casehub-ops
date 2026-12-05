package io.casehub.ops.testing.dimension;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.desiredstate.goal.GoalDefinition;
import io.casehub.desiredstate.goal.yaml.GoalParseResult;
import io.casehub.desiredstate.goal.yaml.GoalYamlParser;
import io.casehub.yaml.core.annotation.Annotation;
import java.io.InputStream;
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
        Map<String, String> goalConditions = new LinkedHashMap<>();

        for (String file : List.of("monitoring-agent.yaml", "access-policy.yaml",
                "audit-logging.yaml", "data-classification.yaml",
                "consent-tracking.yaml", "ict-risk-assessment.yaml")) {
            try (InputStream in = getClass().getClassLoader()
                    .getResourceAsStream("META-INF/desiredstate/goals/" + file)) {
                assertThat(in).as("Goal file %s must be on classpath", file).isNotNull();
                GoalParseResult result = parser.parse(in);
                GoalDefinition goal = result.goal();
                Optional<Annotation> condition = result.annotations().forDocument("condition");
                goalConditions.put(goal.name(), condition.map(a -> a.stringArg(0)).orElse(null));
            }
        }

        Set<String> soc2Goals = goalConditions.entrySet().stream()
                .filter(e -> "${framework.soc2}".equals(e.getValue()))
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
        assertThat(soc2Goals)
                .as("SOC2 framework should activate access-policy")
                .containsExactlyInAnyOrder("access-policy");

        Set<String> gdprGoals = goalConditions.entrySet().stream()
                .filter(e -> "${framework.gdpr}".equals(e.getValue()))
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
        assertThat(gdprGoals)
                .as("GDPR framework should activate data-classification and consent-tracking")
                .containsExactlyInAnyOrder("data-classification", "consent-tracking");

        Set<String> doraGoals = goalConditions.entrySet().stream()
                .filter(e -> "${framework.dora}".equals(e.getValue()))
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
        assertThat(doraGoals)
                .as("DORA framework should activate ict-risk-assessment")
                .containsExactly("ict-risk-assessment");

        Set<String> unconditionalGoals = goalConditions.entrySet().stream()
                .filter(e -> e.getValue() == null)
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
        assertThat(unconditionalGoals)
                .as("monitoring-agent and audit-logging should have no framework condition — always active")
                .containsExactlyInAnyOrder("monitoring-agent", "audit-logging");

        assertThat(soc2Goals).doesNotContainAnyElementsOf(gdprGoals);
        assertThat(soc2Goals).doesNotContainAnyElementsOf(doraGoals);
        assertThat(gdprGoals).doesNotContainAnyElementsOf(doraGoals);
    }
}
