package io.casehub.ops.testing.dimension;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import io.casehub.ops.api.deployment.AdaptationActionSpec;
import io.casehub.ops.api.deployment.AdaptationRuleSpec;
import io.casehub.ops.api.deployment.PatternTrigger;
import java.io.InputStream;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class ComplianceEscalationDimension implements TestDimension {

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    @Override
    public String name() { return "compliance-escalation"; }

    @Override
    public Set<String> requires() { return Set.of("deploy"); }

    @Override
    @SuppressWarnings("unchecked")
    public void execute(ServiceUrls urls, DimensionState state) throws Exception {
        Map<String, Object> raw;
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(
                "topologies/use-cases/UC10-compliance-escalation/compliance-escalation-adaptations.yaml")) {
            assertThat(in).as("Adaptations YAML must be on classpath").isNotNull();
            raw = YAML.readValue(in, Map.class);
        }

        List<Map<String, Object>> adaptations = (List<Map<String, Object>>) raw.get("adaptations");
        assertThat(adaptations).hasSize(1);

        List<AdaptationRuleSpec> specs = YAML.convertValue(
                adaptations, YAML.getTypeFactory().constructCollectionType(List.class, AdaptationRuleSpec.class));

        AdaptationRuleSpec rule = specs.getFirst();
        assertThat(rule.name()).isEqualTo("tighten-audit-on-exfiltration-risk");

        assertThat(rule.trigger()).isInstanceOf(PatternTrigger.class);
        PatternTrigger trigger = (PatternTrigger) rule.trigger();
        assertThat(trigger.situation()).isEqualTo("data-exfiltration-risk");
        assertThat(trigger.minConfidence()).isEqualTo(0.7);
        assertThat(trigger.deactivateBelow()).isEqualTo(0.5);
        assertThat(trigger.cooldown()).isEqualTo(Duration.ofMinutes(10));

        assertThat(rule.actions()).hasSize(3);

        assertThat(rule.actions().get(0)).isInstanceOf(AdaptationActionSpec.UpdateActionSpec.class);
        AdaptationActionSpec.UpdateActionSpec auditUpdate =
                (AdaptationActionSpec.UpdateActionSpec) rule.actions().get(0);
        assertThat(auditUpdate.target()).isEqualTo("audit-logger");
        assertThat(auditUpdate.fields()).containsEntry("retentionDays", 365);
        assertThat(auditUpdate.fields()).containsEntry("logLevel", "verbose");

        assertThat(rule.actions().get(1)).isInstanceOf(AdaptationActionSpec.UpdateActionSpec.class);
        AdaptationActionSpec.UpdateActionSpec accessUpdate =
                (AdaptationActionSpec.UpdateActionSpec) rule.actions().get(1);
        assertThat(accessUpdate.target()).isEqualTo("access-monitor");
        assertThat(accessUpdate.fields()).containsEntry("threshold", 0.3);

        assertThat(rule.actions().get(2)).isInstanceOf(AdaptationActionSpec.AddNodeActionSpec.class);
        AdaptationActionSpec.AddNodeActionSpec piiScanner =
                (AdaptationActionSpec.AddNodeActionSpec) rule.actions().get(2);
        assertThat(piiScanner.template().nodeId()).isEqualTo("pii-scanner-${situation.id}");
        assertThat(piiScanner.template().nodeType()).isEqualTo("casehub_application");
        assertThat(piiScanner.dependsOn()).containsExactly("audit-logger");
    }
}
