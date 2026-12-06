package io.casehub.ops.compliance;

import static org.assertj.core.api.Assertions.assertThat;

import io.casehub.desiredstate.goal.GoalDefinition;
import io.casehub.desiredstate.goal.GoalPlanner;
import io.casehub.desiredstate.goal.InMemoryGoalRegistry;
import io.casehub.desiredstate.goal.ResolvedGoalGraph;
import io.casehub.desiredstate.goal.resolver.GoalResolver;
import io.casehub.desiredstate.goal.yaml.GoalYamlParser;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ComplianceGoalDefinitionTest {

    private final GoalYamlParser parser = new GoalYamlParser();
    private final GoalPlanner planner = new GoalResolver();
    private InMemoryGoalRegistry registry;

    @BeforeEach
    void loadComplianceGoals() throws IOException {
        registry = new InMemoryGoalRegistry();
        for (String file : List.of("monitoring-agent.yaml", "access-policy.yaml",
                "audit-logging.yaml", "data-classification.yaml",
                "consent-tracking.yaml", "ict-risk-assessment.yaml")) {
            try (InputStream in = getClass().getClassLoader()
                    .getResourceAsStream("META-INF/desiredstate/goals/" + file)) {
                assertThat(in).as("Goal file %s must be on classpath", file).isNotNull();
                registry.register(parser.parse(in).goal());
            }
        }
    }

    @Test
    void allComplianceGoalsCompileAndRegister() {
        assertThat(registry.resolve("monitoring-agent")).isPresent();
        assertThat(registry.resolve("access-policy")).isPresent();
        assertThat(registry.resolve("audit-logging")).isPresent();
        assertThat(registry.resolve("data-classification")).isPresent();
        assertThat(registry.resolve("consent-tracking")).isPresent();
        assertThat(registry.resolve("ict-risk-assessment")).isPresent();
    }

    @Test
    void consentTrackingRequiresDataClassification() {
        ResolvedGoalGraph graph = planner.plan("consent-tracking", registry, goal -> false);
        List<String> names = graph.goals().stream().map(g -> g.name()).toList();
        assertThat(names).contains("data-classification", "consent-tracking");
        assertThat(names.indexOf("data-classification"))
                .isLessThan(names.indexOf("consent-tracking"));
    }

    @Test
    void dataClassificationProvidesCapability() {
        GoalDefinition dc = registry.resolve("data-classification").orElseThrow();
        assertThat(dc.provides()).contains("compliance:data-classification");
    }

    @Test
    void ictRiskAssessmentProvidesCapability() {
        GoalDefinition ict = registry.resolve("ict-risk-assessment").orElseThrow();
        assertThat(ict.provides()).contains("compliance:ict-risk");
    }

    @Test
    void accessPolicyRequiresHumanApproval() {
        GoalDefinition accessPolicy = registry.resolve("access-policy").orElseThrow();
        assertThat(accessPolicy.humanGating())
                .isEqualTo(io.casehub.desiredstate.api.HumanGating.PROVISION_ONLY);
    }

    @Test
    void monitoringAgentProvidesComplianceMonitoring() {
        GoalDefinition monitoring = registry.resolve("monitoring-agent").orElseThrow();
        assertThat(monitoring.provides()).contains("compliance:monitoring");
    }

    @Test
    void auditLoggingProvidesComplianceAuditTrail() {
        GoalDefinition audit = registry.resolve("audit-logging").orElseThrow();
        assertThat(audit.provides()).contains("compliance:audit-trail");
    }

    @Test
    void backwardChainingResolvesAuditDependencies() {
        ResolvedGoalGraph graph = planner.plan("audit-logging", registry, goal -> false);
        List<String> names = graph.goals().stream().map(g -> g.name()).toList();
        assertThat(names).contains("monitoring-agent", "audit-logging");
        assertThat(names.indexOf("monitoring-agent"))
                .isLessThan(names.indexOf("audit-logging"));
    }

    @Test
    void accessPolicyProvidesAccessControl() {
        GoalDefinition accessPolicy = registry.resolve("access-policy").orElseThrow();
        assertThat(accessPolicy.provides()).contains("compliance:access-control");
    }
}
