package io.casehub.ops.deployment;

import io.casehub.desiredstate.api.DeprovisionContext;
import io.casehub.desiredstate.api.DeprovisionResult;
import io.casehub.desiredstate.api.DesiredNode;
import io.casehub.desiredstate.api.DesiredStateGraph;
import io.casehub.desiredstate.api.HumanGating;
import io.casehub.desiredstate.api.NodeId;
import io.casehub.desiredstate.api.ProvisionContext;
import io.casehub.desiredstate.api.StepAction;
import io.casehub.desiredstate.runtime.DefaultDesiredStateGraphFactory;
import io.casehub.eidos.api.AgentCapability;
import io.casehub.eidos.api.AgentDisposition;
import io.casehub.ops.api.SpecHashStore;
import io.casehub.ops.api.approval.ApprovalDecision;
import io.casehub.ops.api.approval.ApprovalEvaluator;
import io.casehub.ops.api.approval.InMemoryPlanStore;
import io.casehub.ops.api.deployment.AgentNodeSpec;
import io.casehub.ops.api.deployment.CaseHubApplicationSpec;
import io.casehub.ops.api.deployment.CaseTypeNodeSpec;
import io.casehub.ops.api.deployment.ChannelNodeSpec;
import io.casehub.ops.api.deployment.DeploymentApplicationNodeSpec;
import io.casehub.ops.api.deployment.DetectionNodeSpec;
import io.casehub.ops.api.deployment.EndpointNodeSpec;
import io.casehub.ops.api.deployment.PoolNodeSpec;
import io.casehub.ops.api.deployment.PrebuiltImagePipeline;
import io.casehub.ops.api.deployment.TrustPolicyNodeSpec;
import io.casehub.ops.deployment.handler.CaseHubAppProvisionHandler;
import io.casehub.ops.deployment.handler.CaseTypeProvisionHandler;
import io.casehub.ops.deployment.handler.ChannelProvisionHandler;
import io.casehub.ops.deployment.handler.DetectionProvisionHandler;
import io.casehub.ops.deployment.handler.EndpointProvisionHandler;
import io.casehub.ops.deployment.handler.PoolProvisionHandler;
import io.casehub.ops.deployment.handler.TrustPolicyProvisionHandler;
import io.casehub.ops.testing.StubDeploymentTarget;
import io.casehub.platform.api.endpoints.EndpointPropertyKeys;
import io.casehub.platform.api.endpoints.EndpointProtocol;
import io.casehub.platform.api.endpoints.EndpointType;
import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.api.message.MessageType;
import io.casehub.ras.api.ChainMode;
import io.casehub.ras.api.TriggerAction;
import io.casehub.ras.api.TriggerMode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class DeploymentRollbackIdempotencyTest {

    private DeploymentNodeProvisioner provisioner;
    private final DefaultDesiredStateGraphFactory graphFactory = new DefaultDesiredStateGraphFactory();
    private DesiredStateGraph emptyGraph;

    static class AlwaysAutoApproveEvaluator implements ApprovalEvaluator {
        @Override
        public ApprovalDecision evaluate(DesiredNode node, StepAction action, String tenancyId) {
            return new ApprovalDecision.AutoApproved();
        }
    }

    @BeforeEach
    void setUp() {
        var agentRegistry = new DeploymentNodeProvisionerTest.StubAgentRegistry();
        var channelOps = new DeploymentNodeProvisionerTest.StubChannelOperations();
        var endpointRegistry = new DeploymentNodeProvisionerTest.StubEndpointRegistry();
        var specHashStore = new SpecHashStore();
        var planStore = new InMemoryPlanStore();
        var providerConfigStore = new DeploymentProviderConfigStore();
        var trustProvider = new DeploymentTrustRoutingPolicyProvider();
        emptyGraph = graphFactory.empty();

        provisioner = new DeploymentNodeProvisioner(
                agentRegistry,
                providerConfigStore,
                new ChannelProvisionHandler(channelOps),
                new CaseTypeProvisionHandler(),
                new TrustPolicyProvisionHandler(trustProvider),
                new EndpointProvisionHandler(endpointRegistry),
                new DetectionProvisionHandler(new io.casehub.ras.api.SituationRegistrar() {
                    @Override public void register(io.casehub.ras.api.SituationRegistration r) {}
                    @Override public void deregister(String id) {}
                    @Override public boolean exists(String id) { return false; }
                }),
                new PoolProvisionHandler(List.of(new DeploymentNodeProvisionerTest.NoOpPoolOperations())),
                new CaseHubAppProvisionHandler(new PrebuiltImagePipeline(), new StubDeploymentTarget(), new InstanceIdStore(), null),
                specHashStore,
                new AlwaysAutoApproveEvaluator(),
                planStore);
    }

    private DeprovisionContext ctx() {
        return new DeprovisionContext("tenant", emptyGraph);
    }

    private void provisionFirst(DesiredNode node) {
        provisioner.provision(node, new ProvisionContext("tenant", emptyGraph));
    }

    private void assertDeprovisionTwice(DesiredNode node) {
        var first = provisioner.deprovision(node, ctx());
        assertThat(first).isInstanceOf(DeprovisionResult.Success.class);
        var second = provisioner.deprovision(node, ctx());
        assertThat(second).isInstanceOf(DeprovisionResult.Success.class);
    }

    private void assertDeprovisionOnAbsent(DesiredNode node) {
        var result = provisioner.deprovision(node, ctx());
        assertThat(result).isInstanceOf(DeprovisionResult.Success.class);
    }

    // --- agent ---

    @Test
    void agentRollbackIsIdempotent() {
        var cap = new AgentCapability("cap-a", null, null, null, null, null, null, null, List.of(), List.of(), List.of(), Map.of(), null, List.of());
        var disp = AgentDisposition.builder().delegation(false).build();
        var spec = new AgentNodeSpec("agent-1", "Worker", "worker", "anthropic", "claude", "4.6",
                "1.0", "fp1", "domain", "slot", "disp", null, Map.of(), List.of(cap), disp, "US", "policy", null, List.of());
        var node = new DesiredNode(NodeId.of("a1"), spec, HumanGating.NONE);
        provisionFirst(node);
        assertDeprovisionTwice(node);
    }

    @Test
    void agentRollbackOnAbsentSucceeds() {
        var spec = new AgentNodeSpec("agent-1", "Worker", "worker", "anthropic", "claude", "4.6",
                "1.0", null, null, null, null, null, null, List.of(), null, null, null, null, List.of());
        var node = new DesiredNode(NodeId.of("a1"), spec, HumanGating.NONE);
        assertDeprovisionOnAbsent(node);
    }

    // --- channel ---

    @Test
    void channelRollbackIsIdempotent() {
        var spec = new ChannelNodeSpec("dev/work", "desc", ChannelSemantic.APPEND,
                Set.of(MessageType.COMMAND), Set.of(), null, null, null, null, null, null, null, null, null,
                null, null, null, null, null);
        var node = new DesiredNode(NodeId.of("ch1"), spec, HumanGating.NONE);
        provisionFirst(node);
        assertDeprovisionTwice(node);
    }

    @Test
    void channelRollbackOnAbsentSucceeds() {
        var spec = new ChannelNodeSpec("dev/work", "desc", ChannelSemantic.APPEND,
                Set.of(MessageType.COMMAND), Set.of(), null, null, null, null, null, null, null, null, null,
                null, null, null, null, null);
        var node = new DesiredNode(NodeId.of("ch1"), spec, HumanGating.NONE);
        assertDeprovisionOnAbsent(node);
    }

    // --- case-type ---

    @Test
    void caseTypeRollbackIsIdempotent() {
        var spec = new CaseTypeNodeSpec("default", "incident", "1.0", "Incident", "An incident", null, null);
        var node = new DesiredNode(NodeId.of("ct1"), spec, HumanGating.NONE);
        provisionFirst(node);
        assertDeprovisionTwice(node);
    }

    @Test
    void caseTypeRollbackOnAbsentSucceeds() {
        var spec = new CaseTypeNodeSpec("default", "incident", "1.0", "Incident", "An incident", null, null);
        var node = new DesiredNode(NodeId.of("ct1"), spec, HumanGating.NONE);
        assertDeprovisionOnAbsent(node);
    }

    // --- trust-policy ---

    @Test
    void trustPolicyRollbackIsIdempotent() {
        var spec = new TrustPolicyNodeSpec("claims-routing", 0.5, 10, 0.1, 0.3, Map.of(), false);
        var node = new DesiredNode(NodeId.of("tp1"), spec, HumanGating.NONE);
        provisionFirst(node);
        assertDeprovisionTwice(node);
    }

    @Test
    void trustPolicyRollbackOnAbsentSucceeds() {
        var spec = new TrustPolicyNodeSpec("claims-routing", 0.5, 10, 0.1, 0.3, Map.of(), false);
        var node = new DesiredNode(NodeId.of("tp1"), spec, HumanGating.NONE);
        assertDeprovisionOnAbsent(node);
    }

    // --- endpoint ---

    @Test
    void endpointRollbackIsIdempotent() {
        var spec = new EndpointNodeSpec("api/v1/claims", EndpointType.SERVICE, EndpointProtocol.HTTP,
                Map.of(EndpointPropertyKeys.URL, "http://localhost:8080"), null, Set.of());
        var node = new DesiredNode(NodeId.of("ep1"), spec, HumanGating.NONE);
        provisionFirst(node);
        assertDeprovisionTwice(node);
    }

    @Test
    void endpointRollbackOnAbsentSucceeds() {
        var spec = new EndpointNodeSpec("api/v1/claims", EndpointType.SERVICE, EndpointProtocol.HTTP,
                Map.of(EndpointPropertyKeys.URL, "http://localhost:8080"), null, Set.of());
        var node = new DesiredNode(NodeId.of("ep1"), spec, HumanGating.NONE);
        assertDeprovisionOnAbsent(node);
    }

    // --- pool ---

    @Test
    void poolRollbackIsIdempotent() {
        var spec = new PoolNodeSpec("app-1", "agent-1", "noop", 1, 5, null, null, null, null);
        var node = new DesiredNode(NodeId.of("pool1"), spec, HumanGating.NONE);
        provisionFirst(node);
        assertDeprovisionTwice(node);
    }

    @Test
    void poolRollbackOnAbsentSucceeds() {
        var spec = new PoolNodeSpec("app-1", "agent-1", "noop", 1, 5, null, null, null, null);
        var node = new DesiredNode(NodeId.of("pool1"), spec, HumanGating.NONE);
        assertDeprovisionOnAbsent(node);
    }

    // --- detection ---

    @Test
    void detectionRollbackIsIdempotent() {
        var spec = new DetectionNodeSpec("anomaly-1", Set.of("transaction.created"),
                Duration.ofMinutes(5), null, new ChainMode.And(Set.of("g1")),
                new TriggerAction.NotifyOnly(), new TriggerMode.FireOnce());
        var node = new DesiredNode(NodeId.of("det1"), spec, HumanGating.NONE);
        provisionFirst(node);
        assertDeprovisionTwice(node);
    }

    @Test
    void detectionRollbackOnAbsentSucceeds() {
        var spec = new DetectionNodeSpec("anomaly-1", Set.of("transaction.created"),
                Duration.ofMinutes(5), null, new ChainMode.And(Set.of("g1")),
                new TriggerAction.NotifyOnly(), new TriggerMode.FireOnce());
        var node = new DesiredNode(NodeId.of("det1"), spec, HumanGating.NONE);
        assertDeprovisionOnAbsent(node);
    }

    // --- application ---

    @Test
    void applicationRollbackIsIdempotent() {
        var appSpec = new CaseHubApplicationSpec("my-app", null, "img:1", null, Map.of(), List.of(), 1);
        var spec = new DeploymentApplicationNodeSpec(appSpec, null, null);
        var node = new DesiredNode(NodeId.of("app1"), spec, HumanGating.NONE);
        provisionFirst(node);
        assertDeprovisionTwice(node);
    }

    @Test
    void applicationRollbackOnAbsentSucceeds() {
        var appSpec = new CaseHubApplicationSpec("my-app", null, "img:1", null, Map.of(), List.of(), 1);
        var spec = new DeploymentApplicationNodeSpec(appSpec, null, null);
        var node = new DesiredNode(NodeId.of("app1"), spec, HumanGating.NONE);
        assertDeprovisionOnAbsent(node);
    }
}
