package io.casehub.ops.testing.dimension;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import io.casehub.ops.api.deployment.AdaptationActionSpec;
import io.casehub.ops.api.deployment.AdaptationRuleSpec;
import io.casehub.ops.api.deployment.PatternTrigger;
import io.casehub.desiredstate.goal.GoalDefinition;
import io.casehub.desiredstate.goal.InMemoryGoalRegistry;
import io.casehub.desiredstate.goal.yaml.GoalYamlParser;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class MonitoringEscalationDimension implements TestDimension {

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    @Override
    public String name() { return "monitoring-escalation"; }

    @Override
    public Set<String> requires() { return Set.of("deploy"); }

    @Override
    @SuppressWarnings("unchecked")
    public void execute(ServiceUrls urls, DimensionState state) throws Exception {
        Map<String, Object> raw;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(
                "topologies/use-cases/UC09-adaptive-monitoring/monitoring-escalation-adaptations.yaml")) {
            assertThat(in).as("Adaptations YAML must be on classpath").isNotNull();
            raw = YAML.readValue(in, Map.class);
        }

        List<Map<String, Object>> adaptations = (List<Map<String, Object>>) raw.get("adaptations");
        assertThat(adaptations).hasSize(1);

        List<AdaptationRuleSpec> specs = YAML.convertValue(
                adaptations, YAML.getTypeFactory().constructCollectionType(List.class, AdaptationRuleSpec.class));

        AdaptationRuleSpec rule = specs.getFirst();
        assertThat(rule.name()).isEqualTo("escalate-monitoring-on-anomaly");

        assertThat(rule.trigger()).isInstanceOf(PatternTrigger.class);
        PatternTrigger trigger = (PatternTrigger) rule.trigger();
        assertThat(trigger.situation()).isEqualTo("service-anomaly");
        assertThat(trigger.minConfidence()).isEqualTo(0.6);
        assertThat(trigger.deactivateBelow()).isEqualTo(0.3);

        assertThat(rule.actions()).hasSize(2);
        assertThat(rule.actions()).allSatisfy(action -> {
            assertThat(action).isInstanceOf(AdaptationActionSpec.AddNodeActionSpec.class);
            AdaptationActionSpec.AddNodeActionSpec addNode = (AdaptationActionSpec.AddNodeActionSpec) action;
            assertThat(addNode.template().nodeType()).isEqualTo("casehub_application");
            assertThat(addNode.dependsOn()).containsExactly("api-service");
        });

        AdaptationActionSpec.AddNodeActionSpec mirror =
                (AdaptationActionSpec.AddNodeActionSpec) rule.actions().get(0);
        assertThat(mirror.template().nodeId()).isEqualTo("traffic-mirror-${situation.id}");

        AdaptationActionSpec.AddNodeActionSpec proxy =
                (AdaptationActionSpec.AddNodeActionSpec) rule.actions().get(1);
        assertThat(proxy.template().nodeId()).isEqualTo("debug-proxy-${situation.id}");

        // Rollback verification: both added nodes use the application goal,
        // which has 2 rollback steps (deregister-service, undeploy)
        GoalYamlParser parser = new GoalYamlParser();
        InMemoryGoalRegistry goalRegistry = new InMemoryGoalRegistry();
        try (InputStream goalIn = getClass().getClassLoader().getResourceAsStream(
                "META-INF/desiredstate/goals/application.yaml")) {
            assertThat(goalIn).as("application goal must be on classpath").isNotNull();
            goalRegistry.register(parser.parse(goalIn).goal());
        }

        GoalDefinition appGoal = goalRegistry.resolve("application").orElseThrow();
        assertThat(appGoal.rollback())
                .as("application goal rollback steps (used by traffic-mirror and debug-proxy)")
                .hasSize(2);
        List<String> rollbackNames = appGoal.rollback().stream()
                .map(s -> s.name()).toList();
        assertThat(rollbackNames).containsExactly("deregister-service", "undeploy");
    }
}
