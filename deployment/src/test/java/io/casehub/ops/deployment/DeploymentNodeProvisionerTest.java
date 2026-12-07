package io.casehub.ops.deployment;

import io.casehub.desiredstate.api.DeprovisionContext;
import io.casehub.desiredstate.api.DeprovisionResult;
import io.casehub.desiredstate.api.DesiredNode;
import io.casehub.desiredstate.api.DesiredStateGraph;
import io.casehub.desiredstate.api.NodeId;
import io.casehub.desiredstate.api.NodeSpec;
import io.casehub.desiredstate.api.NodeType;
import io.casehub.desiredstate.api.PlanApproval;
import io.casehub.desiredstate.api.ProvisionContext;
import io.casehub.desiredstate.api.ProvisionResult;
import io.casehub.desiredstate.runtime.DefaultDesiredStateGraphFactory;
import io.casehub.eidos.api.AgentCapability;
import io.casehub.eidos.api.AgentDescriptor;
import io.casehub.eidos.api.AgentDisposition;
import io.casehub.eidos.api.AgentMatch;
import io.casehub.eidos.api.AgentQuery;
import io.casehub.eidos.api.AgentRegistry;
import io.casehub.ops.api.SpecHashStore;
import io.casehub.ops.api.deployment.PoolCreateRequest;
import io.casehub.ops.api.deployment.PoolInfo;
import io.casehub.ops.api.deployment.PoolOperations;
import io.casehub.ops.api.deployment.PoolUpdateRequest;
import io.casehub.ops.api.approval.InMemoryPlanStore;
import io.casehub.ops.api.deployment.AgentNodeSpec;
import io.casehub.ops.api.deployment.ChannelNodeSpec;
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
import io.casehub.platform.api.endpoints.EndpointDescriptor;
import io.casehub.platform.api.endpoints.EndpointQuery;
import io.casehub.platform.api.endpoints.EndpointRegistry;
import io.casehub.platform.api.path.Path;
import io.casehub.qhorus.api.channel.Channel;
import io.casehub.qhorus.api.channel.ChannelCreateRequest;
import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.api.message.MessageType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeploymentNodeProvisionerTest {

    private DeploymentNodeProvisioner provisioner;
    private StubAgentRegistry agentRegistry;
    private StubChannelOperations channelOps;
    private StubEndpointRegistry endpointRegistry;
    private SpecHashStore specHashStore;
    private DesiredStateGraph emptyGraph;
    private InMemoryPlanStore planStore;

    @BeforeEach
    void setUp() {
        agentRegistry = new StubAgentRegistry();
        channelOps = new StubChannelOperations();
        endpointRegistry = new StubEndpointRegistry();
        specHashStore = new SpecHashStore();
        planStore = new InMemoryPlanStore();
        var providerConfigStore = new DeploymentProviderConfigStore();
        var caseTypeHandler = new CaseTypeProvisionHandler();
        var trustProvider = new DeploymentTrustRoutingPolicyProvider();
        var trustHandler = new TrustPolicyProvisionHandler(trustProvider);
        emptyGraph = new DefaultDesiredStateGraphFactory().empty();

        provisioner = new DeploymentNodeProvisioner(
                agentRegistry,
                providerConfigStore,
                new ChannelProvisionHandler(channelOps),
                caseTypeHandler,
                trustHandler,
                new EndpointProvisionHandler(endpointRegistry),
                new DetectionProvisionHandler(new io.casehub.ras.api.SituationRegistrar() {
                    @Override public void register(io.casehub.ras.api.SituationRegistration r) {}
                    @Override public void deregister(String id) {}
                    @Override public boolean exists(String id) { return false; }
                }),
                new PoolProvisionHandler(java.util.List.of(new NoOpPoolOperations())),
                new CaseHubAppProvisionHandler(new PrebuiltImagePipeline(), new StubDeploymentTarget(), new InstanceIdStore(), null),
                specHashStore,
                new DeploymentApprovalEvaluator(),
                planStore);
    }

    @Test
    void dispatchesAgentToHandler() {
        var cap = new AgentCapability("cap-a", null, null, null, null, null, null, null, List.of(), List.of(), List.of(), Map.of(), null, List.of());
        var disp = AgentDisposition.builder().delegation(false).build();
        var spec = new AgentNodeSpec("agent-1", "Worker Agent", "worker", "anthropic", "claude", "4.6",
                "1.0", "fp1", "domain", "slot", "disp", null, Map.of(), List.of(cap), disp, "US", "policy", null, List.of());
        var node = new DesiredNode(NodeId.of("a1"), spec, io.casehub.desiredstate.api.HumanGating.NONE);
        var context = new ProvisionContext("tenant-1", emptyGraph);

        var result = provisioner.provision(node, context);

        assertTrue(result instanceof ProvisionResult.Success);
        assertTrue(agentRegistry.descriptors.containsKey("agent-1:tenant-1"));
    }

    @Test
    void dispatchesChannelToHandler() {
        var spec = new ChannelNodeSpec("dev/work", "desc", ChannelSemantic.APPEND,
                Set.of(MessageType.COMMAND), Set.of(), null, null, null, null, null, null, null, null, null,
                null, null, null, null, null);
        var node = new DesiredNode(NodeId.of("ch1"), spec, io.casehub.desiredstate.api.HumanGating.NONE);
        var context = new ProvisionContext("tenant-1", emptyGraph);

        var result = provisioner.provision(node, context);

        assertTrue(result instanceof ProvisionResult.Success);
        assertTrue(channelOps.channels.containsKey("dev/work"));
    }

    @Test
    void rejectsNonDeploymentNodeSpec() {
        // Use a simple stub spec that's not DeploymentNodeSpec
        NodeSpec unknownSpec = new NodeSpec() { public NodeType nodeType() { return NodeType.of("unknown"); } };
        var node = new DesiredNode(NodeId.of("ns1"), unknownSpec, io.casehub.desiredstate.api.HumanGating.NONE);
        var context = new ProvisionContext("tenant-1", emptyGraph);

        var result = provisioner.provision(node, context);

        assertTrue(result instanceof ProvisionResult.Failed);
        var failed = (ProvisionResult.Failed) result;
        assertTrue(failed.reason().contains("not DeploymentNodeSpec"));
    }

    @Test
    void provisionRecordsSpecHash() {
        var spec = new AgentNodeSpec("agent-1", "Agent", "worker", "anthropic", "claude", "4.6",
                "1.0", null, null, null, null, null, null, List.of(), null, null, null, null, List.of());
        var node = new DesiredNode(NodeId.of("a1"), spec, io.casehub.desiredstate.api.HumanGating.NONE);
        provisioner.provision(node, new ProvisionContext("tenant-1", emptyGraph));
        assertThat(specHashStore.hasDrifted(NodeId.of("a1"), spec)).isFalse();
    }

    @Test
    void deprovisionRemovesSpecHash() {
        var spec = new ChannelNodeSpec("dev/work", "desc", ChannelSemantic.APPEND,
                null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null);
        var node = new DesiredNode(NodeId.of("ch1"), spec, io.casehub.desiredstate.api.HumanGating.NONE);
        provisioner.provision(node, new ProvisionContext("tenant-1", emptyGraph));
        assertThat(specHashStore.hasDrifted(NodeId.of("ch1"), spec)).isFalse();
        provisioner.deprovision(node, new DeprovisionContext("tenant-1", emptyGraph));
        assertThat(specHashStore.hasDrifted(NodeId.of("ch1"), spec)).isTrue();
    }

    @Test
    void failedProvisionDoesNotRecordHash() {
        NodeSpec unknownSpec = new NodeSpec() { public NodeType nodeType() { return NodeType.of("unknown"); } };
        var node = new DesiredNode(NodeId.of("ns1"), unknownSpec, io.casehub.desiredstate.api.HumanGating.NONE);
        provisioner.provision(node, new ProvisionContext("tenant-1", emptyGraph));
        // Unknown spec causes Failed — should not record hash
        assertThat(specHashStore.hasDrifted(NodeId.of("ns1"), unknownSpec)).isTrue();
    }

    // --- Approval flow tests ---

    @Test
    void highRiskNodeReturnsPendingApproval() {
        var spec = new TrustPolicyNodeSpec("claims-routing", 0.85, 10, 0.1, 0.3, Map.of(), true);
        var node = new DesiredNode(NodeId.of("tp-1"), spec, io.casehub.desiredstate.api.HumanGating.NONE);
        var context = new ProvisionContext("tenant-1", emptyGraph);

        var result = provisioner.provision(node, context);

        assertThat(result).isInstanceOf(ProvisionResult.PendingApproval.class);
        var pending = (ProvisionResult.PendingApproval) result;
        assertThat(pending.nodeId()).isEqualTo(NodeId.of("tp-1"));
        assertThat(pending.planReference()).isNotNull();
        // Plan should be stored
        assertThat(planStore.retrieve(pending.planReference())).isPresent();
    }

    @Test
    void lowRiskNodeProvisionsDirect() {
        var spec = new ChannelNodeSpec("dev/work", "desc", ChannelSemantic.APPEND,
                null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null);
        var node = new DesiredNode(NodeId.of("ch-1"), spec, io.casehub.desiredstate.api.HumanGating.NONE);
        var context = new ProvisionContext("tenant-1", emptyGraph);

        var result = provisioner.provision(node, context);

        assertThat(result).isInstanceOf(ProvisionResult.Success.class);
        assertThat(channelOps.channels.containsKey("dev/work")).isTrue();
    }

    @Test
    void reEntryWithValidApprovalProvisions() {
        var spec = new TrustPolicyNodeSpec("claims-routing", 0.85, 10, 0.1, 0.3, Map.of(), true);
        var node = new DesiredNode(NodeId.of("tp-1"), spec, io.casehub.desiredstate.api.HumanGating.NONE);

        // First call — gets PendingApproval
        var firstResult = provisioner.provision(node, new ProvisionContext("tenant-1", emptyGraph));
        assertThat(firstResult).isInstanceOf(ProvisionResult.PendingApproval.class);
        var pending = (ProvisionResult.PendingApproval) firstResult;
        String planRef = pending.planReference();

        // Re-entry with approval
        var approval = new PlanApproval(planRef, "admin", Instant.now());
        var reEntryContext = new ProvisionContext("tenant-1", emptyGraph, approval);

        var result = provisioner.provision(node, reEntryContext);

        assertThat(result).isInstanceOf(ProvisionResult.Success.class);
        // Plan should be removed after successful provision
        assertThat(planStore.retrieve(planRef)).isEmpty();
    }

    @Test
    void reEntryWithStaleSpecReEvaluates() {
        var originalSpec = new TrustPolicyNodeSpec("claims-routing", 0.85, 10, 0.1, 0.3, Map.of(), true);
        var originalNode = new DesiredNode(NodeId.of("tp-1"), originalSpec, io.casehub.desiredstate.api.HumanGating.NONE);

        // First call — gets PendingApproval
        var firstResult = provisioner.provision(originalNode, new ProvisionContext("tenant-1", emptyGraph));
        assertThat(firstResult).isInstanceOf(ProvisionResult.PendingApproval.class);
        var pending = (ProvisionResult.PendingApproval) firstResult;
        String originalRef = pending.planReference();

        // Spec changed between approval and re-entry
        var changedSpec = new TrustPolicyNodeSpec("claims-routing", 0.95, 10, 0.1, 0.3, Map.of(), true);
        var changedNode = new DesiredNode(NodeId.of("tp-1"), changedSpec, io.casehub.desiredstate.api.HumanGating.NONE);

        var approval = new PlanApproval(originalRef, "admin", Instant.now());
        var reEntryContext = new ProvisionContext("tenant-1", emptyGraph, approval);

        var result = provisioner.provision(changedNode, reEntryContext);

        // Should get a new PendingApproval since spec changed and TrustPolicy is still HIGH risk
        assertThat(result).isInstanceOf(ProvisionResult.PendingApproval.class);
        var newPending = (ProvisionResult.PendingApproval) result;
        // Original plan should be removed
        assertThat(planStore.retrieve(originalRef)).isEmpty();
        // New plan should be stored
        assertThat(newPending.planReference()).isNotEqualTo(originalRef);
        assertThat(planStore.retrieve(newPending.planReference())).isPresent();
    }

    @Test
    void deprovisionApprovalFlow() {
        var spec = new TrustPolicyNodeSpec("claims-routing", 0.85, 10, 0.1, 0.3, Map.of(), true);
        var node = new DesiredNode(NodeId.of("tp-1"), spec, io.casehub.desiredstate.api.HumanGating.NONE);

        // Deprovision — should require approval
        var deprovResult = provisioner.deprovision(node, new DeprovisionContext("tenant-1", emptyGraph));
        assertThat(deprovResult).isInstanceOf(DeprovisionResult.PendingApproval.class);
        var pending = (DeprovisionResult.PendingApproval) deprovResult;
        String planRef = pending.planReference();
        assertThat(planStore.retrieve(planRef)).isPresent();

        // Re-entry with approval
        var approval = new PlanApproval(planRef, "admin", Instant.now());
        var reEntryContext = new DeprovisionContext("tenant-1", emptyGraph, approval);

        var result = provisioner.deprovision(node, reEntryContext);

        assertThat(result).isInstanceOf(DeprovisionResult.Success.class);
        assertThat(planStore.retrieve(planRef)).isEmpty();
    }

    // Test stubs
    static class StubAgentRegistry implements AgentRegistry {
        final Map<String, AgentDescriptor> descriptors = new ConcurrentHashMap<>();

        @Override
        public void register(AgentDescriptor descriptor) {
            String key = descriptor.agentId() + ":" + descriptor.tenancyId();
            descriptors.put(key, descriptor);
        }

        @Override
        public Optional<AgentDescriptor> findById(String agentId, String tenancyId) {
            String key = agentId + ":" + tenancyId;
            return Optional.ofNullable(descriptors.get(key));
        }

        @Override
        public List<AgentMatch> find(AgentQuery query) {
            return descriptors.values().stream()
                    .map(d -> new AgentMatch(d, null))
                    .collect(java.util.stream.Collectors.toList());
        }
    }

    static class StubChannelOperations implements ChannelProvisionHandler.ChannelOperations {
        final Map<String, Channel> channels = new ConcurrentHashMap<>();

        @Override
        public Optional<Channel> findByName(String name) {
            return Optional.ofNullable(channels.get(name));
        }

        @Override
        public Channel create(ChannelCreateRequest req) {
            Channel ch = Channel.builder(req.name())
                    .id(UUID.randomUUID())
                    .semantic(req.semantic())
                    .build();
            channels.put(ch.name(), ch);
            return ch;
        }

        @Override
        public void delete(UUID channelId, boolean force) {
            channels.values().removeIf(ch -> ch.id().equals(channelId));
        }

        @Override
        public Channel setTypeConstraints(UUID channelId, Set<MessageType> allowed, Set<MessageType> denied) {
            return channels.values().stream().filter(ch -> ch.id().equals(channelId)).findFirst().orElse(null);
        }

        @Override
        public Channel setRateLimits(UUID channelId, Integer perChannel, Integer perInstance) {
            return channels.values().stream().filter(ch -> ch.id().equals(channelId)).findFirst().orElse(null);
        }

        @Override
        public Channel setAllowedWriters(UUID channelId, List<String> allowedWriters) {
            return channels.values().stream().filter(ch -> ch.id().equals(channelId)).findFirst().orElse(null);
        }

        @Override
        public Channel setAdminInstances(UUID channelId, List<String> adminInstances) {
            return channels.values().stream().filter(ch -> ch.id().equals(channelId)).findFirst().orElse(null);
        }

        @Override
        public Channel setProtocols(UUID channelId, List<String> protocols) {return null;}

        @Override
        public Channel setProtocolParticipants(UUID channelId, List<String> protocolParticipants) {return null;}

        @Override
        public Channel setPolicyOverrides(UUID channelId, Map<String, String> policyOverrides) {return null;}

    }

    static class StubEndpointRegistry implements EndpointRegistry {
        private final Map<String, EndpointDescriptor> endpoints = new ConcurrentHashMap<>();

        private String key(Path path, String tenancyId) {
            return path.value() + ":" + tenancyId;
        }

        @Override
        public void register(EndpointDescriptor endpoint) {
            endpoints.put(key(endpoint.path(), endpoint.tenancyId()), endpoint);
        }

        @Override
        public Optional<EndpointDescriptor> resolve(Path path, String tenancyId) {
            return Optional.ofNullable(endpoints.get(key(path, tenancyId)));
        }

        @Override
        public List<EndpointDescriptor> discover(EndpointQuery query) {
            return new ArrayList<>(endpoints.values());
        }

        @Override
        public void deregister(Path path, String tenancyId) {
            endpoints.remove(key(path, tenancyId));
        }
    }

    static class NoOpPoolOperations implements PoolOperations {
        @Override
        public String backendId()                                                                  {return "noop";}

        @Override
        public Optional<PoolInfo> getPool(String applicationId, String poolId)                     {return Optional.empty();}

        @Override
        public PoolInfo createPool(PoolCreateRequest request)                                      {return new PoolInfo(request.applicationId(), request.agentId(), "ACTIVE", request.minActive(), request.maxActive(), null, null, null, null, null);}

        @Override
        public PoolInfo updatePool(String applicationId, String poolId, PoolUpdateRequest request) {return null;}

        @Override
        public void destroyPool(String applicationId, String poolId)                               {}
    }
}
