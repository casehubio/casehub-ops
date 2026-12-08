package io.casehub.ops.compliance;

import io.casehub.desiredstate.api.DeprovisionContext;
import io.casehub.desiredstate.api.DeprovisionResult;
import io.casehub.desiredstate.api.DesiredNode;
import io.casehub.desiredstate.api.HumanGating;
import io.casehub.desiredstate.api.NodeId;
import io.casehub.desiredstate.api.ProvisionContext;
import io.casehub.desiredstate.runtime.DefaultDesiredStateGraphFactory;
import io.casehub.ops.api.SpecHashStore;
import io.casehub.ops.api.approval.InMemoryPlanStore;
import io.casehub.ops.api.compliance.ComplianceControlSpec;
import io.casehub.ops.api.compliance.EvidenceResult;
import io.casehub.ops.api.compliance.FrameworkMapping;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ComplianceRollbackIdempotencyTest {

    private ComplianceNodeProvisioner provisioner;
    private ComplianceFrameworkRegistry registry;
    private final DefaultDesiredStateGraphFactory graphFactory = new DefaultDesiredStateGraphFactory();

    @BeforeEach
    void setUp() {
        var collector = new ComplianceEvidenceServiceTest.StubEvidenceCollector(
                "FILE_EXISTENCE", new EvidenceResult.Pass("ok"));
        var ledgerRepo = new ComplianceEvidenceServiceTest.StubLedgerRepository();
        var evidenceService = new ComplianceEvidenceService(
                List.of(collector), ledgerRepo::save, ledgerRepo::findLatest);
        registry = new ComplianceFrameworkRegistry();
        var specHashStore = new SpecHashStore();
        provisioner = new ComplianceNodeProvisioner(evidenceService, registry, specHashStore,
                new ComplianceApprovalEvaluator(), new InMemoryPlanStore());
    }

    private DesiredNode complianceNode(String id, String controlType, String strategy,
                                       List<FrameworkMapping> frameworks) {
        var spec = new ComplianceControlSpec(id, controlType, strategy, id, "D",
                frameworks, 30, false, Map.of());
        return new DesiredNode(NodeId.of(id), spec, HumanGating.NONE);
    }

    private void provisionFirst(DesiredNode node) {
        provisioner.provision(node, new ProvisionContext("tenant", graphFactory.empty()));
    }

    private void assertDeprovisionTwice(DesiredNode node) {
        var ctx = new DeprovisionContext("tenant", graphFactory.empty());
        var first = provisioner.deprovision(node, ctx);
        assertThat(first).isInstanceOf(DeprovisionResult.Success.class);
        var second = provisioner.deprovision(node, ctx);
        assertThat(second).isInstanceOf(DeprovisionResult.Success.class);
    }

    private void assertDeprovisionOnAbsent(DesiredNode node) {
        var ctx = new DeprovisionContext("tenant", graphFactory.empty());
        var result = provisioner.deprovision(node, ctx);
        assertThat(result).isInstanceOf(DeprovisionResult.Success.class);
    }

    // --- access-policy ---

    @Test
    void accessPolicyRollbackIsIdempotent() {
        var node = complianceNode("access-control", "ACCESS_CONTROL", "FILE_EXISTENCE",
                List.of(new FrameworkMapping("SOC2", "CC6.1")));
        provisionFirst(node);
        assertDeprovisionTwice(node);
        assertThat(registry.findControl("access-control")).isEmpty();
    }

    @Test
    void accessPolicyRollbackOnAbsentSucceeds() {
        var node = complianceNode("access-control", "ACCESS_CONTROL", "FILE_EXISTENCE",
                List.of(new FrameworkMapping("SOC2", "CC6.1")));
        assertDeprovisionOnAbsent(node);
    }

    // --- audit-logging (asymmetric — no data deletion) ---

    @Test
    void auditLoggingRollbackIsIdempotent() {
        var node = complianceNode("compliance-audit", "AUDIT_LOGGING", "FILE_EXISTENCE",
                List.of(new FrameworkMapping("SOC2", "CC7.2")));
        provisionFirst(node);
        assertDeprovisionTwice(node);
    }

    @Test
    void auditLoggingRollbackOnAbsentSucceeds() {
        var node = complianceNode("compliance-audit", "AUDIT_LOGGING", "FILE_EXISTENCE",
                List.of(new FrameworkMapping("SOC2", "CC7.2")));
        assertDeprovisionOnAbsent(node);
    }

    // --- consent-tracking ---

    @Test
    void consentTrackingRollbackIsIdempotent() {
        var node = complianceNode("consent-tracker", "CONSENT_TRACKING", "FILE_EXISTENCE",
                List.of(new FrameworkMapping("GDPR", "Art.7")));
        provisionFirst(node);
        assertDeprovisionTwice(node);
    }

    @Test
    void consentTrackingRollbackOnAbsentSucceeds() {
        var node = complianceNode("consent-tracker", "CONSENT_TRACKING", "FILE_EXISTENCE",
                List.of(new FrameworkMapping("GDPR", "Art.7")));
        assertDeprovisionOnAbsent(node);
    }

    // --- data-classification ---

    @Test
    void dataClassificationRollbackIsIdempotent() {
        var node = complianceNode("data-class", "DATA_CLASSIFICATION", "FILE_EXISTENCE",
                List.of(new FrameworkMapping("GDPR", "Art.5")));
        provisionFirst(node);
        assertDeprovisionTwice(node);
    }

    @Test
    void dataClassificationRollbackOnAbsentSucceeds() {
        var node = complianceNode("data-class", "DATA_CLASSIFICATION", "FILE_EXISTENCE",
                List.of(new FrameworkMapping("GDPR", "Art.5")));
        assertDeprovisionOnAbsent(node);
    }

    // --- ict-risk-assessment ---

    @Test
    void ictRiskAssessmentRollbackIsIdempotent() {
        var node = complianceNode("ict-risk", "ICT_RISK_ASSESSMENT", "FILE_EXISTENCE",
                List.of(new FrameworkMapping("DORA", "Art.6")));
        provisionFirst(node);
        assertDeprovisionTwice(node);
    }

    @Test
    void ictRiskAssessmentRollbackOnAbsentSucceeds() {
        var node = complianceNode("ict-risk", "ICT_RISK_ASSESSMENT", "FILE_EXISTENCE",
                List.of(new FrameworkMapping("DORA", "Art.6")));
        assertDeprovisionOnAbsent(node);
    }

    // --- monitoring-agent ---

    @Test
    void monitoringAgentRollbackIsIdempotent() {
        var node = complianceNode("compliance-monitor", "MONITORING", "FILE_EXISTENCE", List.of());
        provisionFirst(node);
        assertDeprovisionTwice(node);
    }

    @Test
    void monitoringAgentRollbackOnAbsentSucceeds() {
        var node = complianceNode("compliance-monitor", "MONITORING", "FILE_EXISTENCE", List.of());
        assertDeprovisionOnAbsent(node);
    }
}
