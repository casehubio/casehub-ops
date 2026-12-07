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

    @Test
    void allComplianceGoalsHaveRollbackBlocks() {
        for (String goalName : List.of("monitoring-agent", "access-policy", "audit-logging",
                "data-classification", "consent-tracking", "ict-risk-assessment")) {
            GoalDefinition goal = registry.resolve(goalName).orElseThrow();
            assertThat(goal.rollback())
                    .as("Goal %s should have rollback steps", goalName)
                    .isNotEmpty();
        }
    }

    @Test
    void auditLoggingRollbackIsAsymmetric_pipelineOnlyNoDataDeletion() {
        GoalDefinition audit = registry.resolve("audit-logging").orElseThrow();
        List<String> stepNames = audit.rollback().stream().map(s -> s.name()).toList();
        assertThat(stepNames)
                .as("Audit rollback deactivates pipeline only — no data deletion or retention change")
                .containsExactly("deactivate-pipeline");
        assertThat(stepNames)
                .as("No data deletion in rollback — stored audit data is never removed")
                .noneMatch(name -> name.contains("delete") || name.contains("remove") || name.contains("purge"));
    }

    @Test
    void consentTrackingRollbackExportsBeforeDeactivating() {
        GoalDefinition consent = registry.resolve("consent-tracking").orElseThrow();
        List<String> stepNames = consent.rollback().stream().map(s -> s.name()).toList();
        assertThat(stepNames).containsExactly("export-consent-records", "deactivate-consent-tracker");
    }

    @Test
    void accessPolicyRollbackArchivesConfig() {
        GoalDefinition policy = registry.resolve("access-policy").orElseThrow();
        List<String> stepNames = policy.rollback().stream().map(s -> s.name()).toList();
        assertThat(stepNames).containsExactly("deactivate-policy", "archive-policy-config");
    }

    @Test
    void dataClassificationRollbackArchivesBeforeRemoving() {
        GoalDefinition dc = registry.resolve("data-classification").orElseThrow();
        List<String> stepNames = dc.rollback().stream().map(s -> s.name()).toList();
        assertThat(stepNames).containsExactly("archive-classification", "remove-classification-metadata");
    }
}
