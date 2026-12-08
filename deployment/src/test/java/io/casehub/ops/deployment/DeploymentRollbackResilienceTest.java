package io.casehub.ops.deployment;

import io.casehub.desiredstate.api.DeprovisionContext;
import io.casehub.desiredstate.api.DeprovisionResult;
import io.casehub.desiredstate.api.DesiredNode;
import io.casehub.desiredstate.api.DesiredStateGraph;
import io.casehub.desiredstate.api.HumanGating;
import io.casehub.desiredstate.api.NodeId;
import io.casehub.desiredstate.api.ProvisionContext;
import io.casehub.desiredstate.api.ProvisionResult;
import io.casehub.desiredstate.runtime.DefaultDesiredStateGraphFactory;
import io.casehub.ops.api.SpecHashStore;
import io.casehub.ops.api.approval.InMemoryPlanStore;
import io.casehub.eidos.api.AgentCapability;
import io.casehub.eidos.api.AgentDisposition;
import io.casehub.ops.api.deployment.AgentNodeSpec;
import io.casehub.ops.api.deployment.ChannelNodeSpec;
import io.casehub.ops.api.deployment.EndpointNodeSpec;
import io.casehub.ops.api.deployment.PrebuiltImagePipeline;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class DeploymentRollbackResilienceTest {

    private DeploymentNodeProvisioner provisioner;
    private SpecHashStore specHashStore;
    private final DefaultDesiredStateGraphFactory graphFactory = new DefaultDesiredStateGraphFactory();
    private DesiredStateGraph emptyGraph;

    @BeforeEach
    void setUp() {
        var agentRegistry = new DeploymentNodeProvisionerTest.StubAgentRegistry();
        var channelOps = new DeploymentNodeProvisionerTest.StubChannelOperations();
        var endpointRegistry = new DeploymentNodeProvisionerTest.StubEndpointRegistry();
        specHashStore = new SpecHashStore();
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
                new DeploymentRollbackIdempotencyTest.AlwaysAutoApproveEvaluator(),
                planStore);
    }

    private ProvisionContext provisionCtx() {
        return new ProvisionContext("tenant", emptyGraph);
    }

    private DeprovisionContext deprovisionCtx() {
        return new DeprovisionContext("tenant", emptyGraph);
    }

    private DesiredNode agentNode(String id) {
        var spec = new AgentNodeSpec(id, "Worker", "worker", "anthropic", "claude", "4.6",
                "1.0", null, null, null, null, null, null, List.of(), null, null, null, null, List.of());
        return new DesiredNode(NodeId.of(id), spec, HumanGating.NONE);
    }

    private DesiredNode channelNode(String id) {
        var spec = new ChannelNodeSpec(id, "desc", ChannelSemantic.APPEND,
                Set.of(MessageType.COMMAND), Set.of(), null, null, null, null, null, null, null, null, null,
                null, null, null, null, null);
        return new DesiredNode(NodeId.of(id), spec, HumanGating.NONE);
    }

    private DesiredNode endpointNode(String id) {
        var spec = new EndpointNodeSpec(id, EndpointType.SERVICE, EndpointProtocol.HTTP,
                Map.of(EndpointPropertyKeys.URL, "http://localhost:8080"), null, Set.of());
        return new DesiredNode(NodeId.of(id), spec, HumanGating.NONE);
    }

    // --- Partial failure ---

    @Test
    void deprovisionOnAbsentResource_returnsSuccess() {
        var node = agentNode("agent-absent");
        var result = provisioner.deprovision(node, deprovisionCtx());
        assertThat(result).isInstanceOf(DeprovisionResult.Success.class);
    }

    @Test
    void deprovisionAfterProvision_thenDeprovisionAgain_bothSucceed() {
        var node = agentNode("agent-retry");
        provisioner.provision(node, provisionCtx());

        var first = provisioner.deprovision(node, deprovisionCtx());
        assertThat(first).isInstanceOf(DeprovisionResult.Success.class);

        var second = provisioner.deprovision(node, deprovisionCtx());
        assertThat(second).isInstanceOf(DeprovisionResult.Success.class);
    }

    @Test
    void multipleNodes_deprovisionIndependently() {
        var agent = agentNode("agent-iso");
        var channel = channelNode("channel-iso");
        var endpoint = endpointNode("endpoint-iso");

        provisioner.provision(agent, provisionCtx());
        provisioner.provision(channel, provisionCtx());
        provisioner.provision(endpoint, provisionCtx());

        var r1 = provisioner.deprovision(agent, deprovisionCtx());
        var r2 = provisioner.deprovision(channel, deprovisionCtx());
        var r3 = provisioner.deprovision(endpoint, deprovisionCtx());

        assertThat(r1).isInstanceOf(DeprovisionResult.Success.class);
        assertThat(r2).isInstanceOf(DeprovisionResult.Success.class);
        assertThat(r3).isInstanceOf(DeprovisionResult.Success.class);

        var r1Again = provisioner.deprovision(agent, deprovisionCtx());
        assertThat(r1Again)
                .as("Re-deprovisioning after isolation should still succeed")
                .isInstanceOf(DeprovisionResult.Success.class);
    }

// --- Concurrent safety ---

    @Test
    void concurrentDeprovision_sameNode_bothComplete() throws Exception {
        var node = agentNode("agent-conc");
        provisioner.provision(node, provisionCtx());

        var barrier = new java.util.concurrent.CyclicBarrier(2);
        var exec    = java.util.concurrent.Executors.newFixedThreadPool(2);

        var f1 = exec.submit(() -> {
            barrier.await();
            return provisioner.deprovision(node, deprovisionCtx());
        });
        var f2 = exec.submit(() -> {
            barrier.await();
            return provisioner.deprovision(node, deprovisionCtx());
        });

        assertThat(f1.get()).isInstanceOf(DeprovisionResult.Success.class);
        assertThat(f2.get()).isInstanceOf(DeprovisionResult.Success.class);
        exec.shutdown();
    }

    @Test
    void concurrentProvisionAndDeprovision_noCorruption() throws Exception {
        var node = agentNode("agent-interleave");
        provisioner.provision(node, provisionCtx());

        var barrier = new java.util.concurrent.CyclicBarrier(2);
        var exec    = java.util.concurrent.Executors.newFixedThreadPool(2);

        var deprovisionFuture = exec.submit(() -> {
            barrier.await();
            return provisioner.deprovision(node, deprovisionCtx());
        });
        var provisionFuture = exec.submit(() -> {
            barrier.await();
            return provisioner.provision(node, provisionCtx());
        });

        var depResult  = deprovisionFuture.get();
        var provResult = provisionFuture.get();

        assertThat(depResult).isInstanceOf(DeprovisionResult.Success.class);
        assertThat(provResult).isInstanceOf(ProvisionResult.Success.class);
        exec.shutdown();
    }

// --- Observability and state consistency ---

    @Test
    void deprovisionSuccess_returnsSuccessResult() {
        var node = agentNode("agent-meta");
        provisioner.provision(node, provisionCtx());

        var result = provisioner.deprovision(node, deprovisionCtx());
        assertThat(result).isInstanceOf(DeprovisionResult.Success.class);
    }

    @Test
    void afterDeprovision_specHashCleared() {
        var spec = new AgentNodeSpec("agent-hash", "Worker", "worker", "anthropic", "claude", "4.6",
                                     "1.0", "fp1", "domain", "slot", "disp", null, Map.of(),
                                     List.of(new AgentCapability("cap-a", null, null, null, null, null, null, null, List.of(), List.of(), List.of(), Map.of(), null, List.of())),
                                     AgentDisposition.builder().delegation(false).build(), "US", "policy", null, List.of());
        var node = new DesiredNode(NodeId.of("agent-hash"), spec, HumanGating.NONE);

        provisioner.provision(node, provisionCtx());
        assertThat(specHashStore.hasDrifted(NodeId.of("agent-hash"), spec))
                .as("After provision, spec hash should be recorded — no drift")
                .isFalse();

        provisioner.deprovision(node, deprovisionCtx());
        assertThat(specHashStore.hasDrifted(NodeId.of("agent-hash"), spec))
                .as("After deprovision, spec hash should be cleared — reports as drifted")
                .isTrue();
    }

    @Test
    void afterDeprovision_reprovisionDetectsDrift() {
        var spec = new AgentNodeSpec("agent-drift", "Worker", "worker", "anthropic", "claude", "4.6",
                                     "1.0", "fp1", "domain", "slot", "disp", null, Map.of(),
                                     List.of(new AgentCapability("cap-a", null, null, null, null, null, null, null, List.of(), List.of(), List.of(), Map.of(), null, List.of())),
                                     AgentDisposition.builder().delegation(false).build(), "US", "policy", null, List.of());
        var node = new DesiredNode(NodeId.of("agent-drift"), spec, HumanGating.NONE);

        provisioner.provision(node, provisionCtx());
        provisioner.deprovision(node, deprovisionCtx());

        var reprovisionResult = provisioner.provision(node, provisionCtx());
        assertThat(reprovisionResult)
                .as("Re-provision after deprovision should succeed")
                .isInstanceOf(ProvisionResult.Success.class);
        assertThat(specHashStore.hasDrifted(NodeId.of("agent-drift"), spec))
                .as("After re-provision, spec hash should be re-recorded")
                .isFalse();
    }
}
