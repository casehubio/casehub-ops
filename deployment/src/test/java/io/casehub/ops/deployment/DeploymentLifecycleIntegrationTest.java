package io.casehub.ops.deployment;

import io.casehub.desiredstate.api.ActualState;
import io.casehub.desiredstate.api.Dependency;
import io.casehub.desiredstate.api.DesiredNode;
import io.casehub.desiredstate.api.DesiredStateGraph;
import io.casehub.desiredstate.api.FaultEvent;
import io.casehub.desiredstate.api.FaultType;
import io.casehub.desiredstate.api.HumanGating;
import io.casehub.desiredstate.api.NodeId;
import io.casehub.desiredstate.api.NodeStatus;
import io.casehub.desiredstate.api.ProvisionContext;
import io.casehub.desiredstate.api.ProvisionResult;
import io.casehub.desiredstate.runtime.DefaultDesiredStateGraphFactory;
import io.casehub.eidos.api.AgentCapability;
import io.casehub.eidos.api.AgentDisposition;
import io.casehub.ops.api.SpecHashStore;
import io.casehub.ops.api.deployment.AgentNodeSpec;
import io.casehub.ops.api.deployment.CaseTypeNodeSpec;
import io.casehub.ops.api.deployment.ChannelNodeSpec;
import io.casehub.ops.api.deployment.DeploymentGoals;
import io.casehub.ops.api.deployment.EndpointNodeSpec;
import io.casehub.ops.api.deployment.GoalEntry;
import io.casehub.ops.api.deployment.PrebuiltImagePipeline;
import io.casehub.ops.api.deployment.TrustPolicyNodeSpec;
import io.casehub.ops.deployment.drift.AgentDriftChecker;
import io.casehub.ops.deployment.drift.CaseTypeDriftChecker;
import io.casehub.ops.deployment.drift.ChannelDriftChecker;
import io.casehub.ops.deployment.drift.EndpointDriftChecker;
import io.casehub.ops.deployment.drift.TrustPolicyDriftChecker;
import io.casehub.ops.deployment.handler.CaseHubAppProvisionHandler;
import io.casehub.ops.deployment.handler.CaseTypeProvisionHandler;
import io.casehub.ops.deployment.handler.ChannelProvisionHandler;
import io.casehub.ops.deployment.handler.EndpointProvisionHandler;
import io.casehub.ops.deployment.handler.TrustPolicyProvisionHandler;
import io.casehub.ops.testing.StubAgentRegistry;
import io.casehub.ops.testing.StubChannelBindingStore;
import io.casehub.ops.testing.StubChannelStore;
import io.casehub.ops.testing.StubDeploymentTarget;
import io.casehub.ops.testing.StubEndpointRegistry;
import io.casehub.platform.api.endpoints.EndpointCapability;
import io.casehub.platform.api.endpoints.EndpointPropertyKeys;
import io.casehub.platform.api.endpoints.EndpointProtocol;
import io.casehub.platform.api.endpoints.EndpointType;
import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.api.message.MessageType;
import io.smallrye.mutiny.helpers.test.AssertSubscriber;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class DeploymentLifecycleIntegrationTest {

    private DefinitionPayloadLoader definitionLoader;
    private DeploymentNodeProvisioner provisioner;
    private DeploymentActualStateAdapter adapter;
    private DeploymentEventSource eventSource;
    private DeploymentFaultPolicy faultPolicy;
    private DefaultDesiredStateGraphFactory graphFactory;

    private StubAgentRegistry agentRegistry;
    private StubChannelOperations channelOps;
    private StubChannelStore channelStore;
    private StubChannelBindingStore bindingStore;
    private StubEndpointRegistry endpointRegistry;
    private CaseTypeProvisionHandler caseTypeHandler;
    private DeploymentTrustRoutingPolicyProvider trustProvider;
    private SpecHashStore specHashStore;
    private DeploymentProviderConfigStore providerConfigStore;

    private static final String TENANCY_ID = "tenant-1";

    @BeforeEach
    void setUp() {
        // Create stubs
        agentRegistry = new StubAgentRegistry();
        channelStore = new StubChannelStore();
        bindingStore = new StubChannelBindingStore();
        channelOps = new StubChannelOperations(channelStore, TENANCY_ID);
        endpointRegistry = new StubEndpointRegistry();
        providerConfigStore = new DeploymentProviderConfigStore();
        caseTypeHandler = new CaseTypeProvisionHandler();
        trustProvider = new DeploymentTrustRoutingPolicyProvider();

        // Create shared spec hash store
        specHashStore = new SpecHashStore();

        // Create drift checkers that use the stubs
        var agentChecker = new AgentDriftChecker(agentRegistry);
        var channelChecker = new ChannelDriftChecker(channelStore, bindingStore);
        var caseTypeChecker = new CaseTypeDriftChecker(caseTypeHandler);
        var trustChecker = new TrustPolicyDriftChecker(trustProvider);
        var endpointChecker = new EndpointDriftChecker(endpointRegistry);

        // Wire everything
        definitionLoader = new DefinitionPayloadLoader();
        provisioner = new DeploymentNodeProvisioner(
                agentRegistry,
                providerConfigStore,
                new ChannelProvisionHandler(channelOps),
                caseTypeHandler,
                new TrustPolicyProvisionHandler(trustProvider),
                new EndpointProvisionHandler(endpointRegistry),
                new io.casehub.ops.deployment.handler.DetectionProvisionHandler(new io.casehub.ras.api.SituationRegistrar() {
                    @Override public void register(io.casehub.ras.api.SituationRegistration r) {}
                    @Override public void deregister(String id) {}
                    @Override public boolean exists(String id) { return false; }
                }),
                new io.casehub.ops.deployment.handler.PoolProvisionHandler(java.util.List.of(new io.casehub.ops.api.deployment.PoolOperations() {
                    @Override public String backendId() { return "noop"; }
                    @Override public java.util.Optional<io.casehub.ops.api.deployment.PoolInfo> getPool(String applicationId, String poolId) { return java.util.Optional.empty(); }
                    @Override public io.casehub.ops.api.deployment.PoolInfo createPool(io.casehub.ops.api.deployment.PoolCreateRequest request) { return null; }
                    @Override public io.casehub.ops.api.deployment.PoolInfo updatePool(String applicationId, String poolId, io.casehub.ops.api.deployment.PoolUpdateRequest request) { return null; }
                    @Override public void destroyPool(String applicationId, String poolId) {}
                })),
                new CaseHubAppProvisionHandler(new PrebuiltImagePipeline(), new StubDeploymentTarget(), new InstanceIdStore(), null),
                specHashStore,
                (node, action, tenancyId) -> new io.casehub.ops.api.approval.ApprovalDecision.AutoApproved(),
                new io.casehub.ops.api.approval.InMemoryPlanStore());
        adapter = new DeploymentActualStateAdapter(
                List.of(agentChecker, channelChecker, caseTypeChecker, trustChecker, endpointChecker),
                specHashStore);
        eventSource = new DeploymentEventSource();
        faultPolicy = new DeploymentFaultPolicy();
        graphFactory = new DefaultDesiredStateGraphFactory();
    }

    @Test
    void fullLifecycle_declare_compile_provision_readState() {
        // Declare 5 nodes (one of each type including endpoint)
        var agentCap = new AgentCapability("cap-a", null, null, null, null, null, null, null, List.of(), List.of(), List.of(), Map.of(), null, List.of());
        var agentDisp = AgentDisposition.builder().delegation(false).build();
        var claudonyConfig = new io.casehub.ops.api.deployment.ProviderConfig("claudony", Map.of("tools", "read,write"));
        var agentSpec = new AgentNodeSpec("agent-1", "Worker Agent", "worker", "anthropic", "claude", "4.6",
                "1.0", "fp1", "domain", "slot", "disp", null, Map.of(), List.of(agentCap), agentDisp, "US", "policy", "Reviews code quality", List.of(claudonyConfig));

        var channelSpec = new ChannelNodeSpec("dev/work", "desc", ChannelSemantic.APPEND,
                Set.of(MessageType.COMMAND), Set.of(), null, null, null, null, null, null, null, null, null,
                null, null, null, null, null);

        var caseTypeSpec = new CaseTypeNodeSpec("io.casehub.devtown", "pr-review", "1.0", "PR Review", "Automated", "test-case-defs/pr-review.yaml", null);

        var trustSpec = new TrustPolicyNodeSpec("cap-a", 0.8, 5, 0.1, 0.5, Map.of(), false);

        var endpointSpec = new EndpointNodeSpec(
                "test/kafka-stream",
                EndpointType.SERVICE,
                EndpointProtocol.KAFKA,
                Map.of(EndpointPropertyKeys.TOPIC, "test.events"),
                null,
                Set.of(EndpointCapability.RECEIVE));

        var deploymentGoals = new DeploymentGoals(
                List.of(new GoalEntry<>(agentSpec, List.of("test/kafka-stream"))),
                List.of(new GoalEntry<>(channelSpec, List.of())),
                List.of(new GoalEntry<>(caseTypeSpec, List.of())),
                List.of(new GoalEntry<>(trustSpec, List.of())),
                List.of(new GoalEntry<>(endpointSpec, List.of())),
                List.of(),
                List.of(),
                List.of(),
                List.of());

        // Compile
        var desired = compileGoals(deploymentGoals, graphFactory);
        assertThat(desired.nodes()).hasSize(5);
        assertThat(desired.dependencies()).hasSize(1);

        // Verify cross-type dependency: agent → endpoint
        var dep = desired.dependencies().iterator().next();
        assertThat(dep.from()).isEqualTo(NodeId.of("agent-1"));
        assertThat(dep.to()).isEqualTo(NodeId.of("test/kafka-stream"));

        // Provision all
        var provisionContext = new ProvisionContext(TENANCY_ID, desired);
        for (var node : desired.nodes().values()) {
            var result = provisioner.provision(node, provisionContext);
            assertThat(result)
                    .as("provisioning %s", node.id())
                    .isInstanceOf(ProvisionResult.Success.class);
        }

        // Read actual state
        var actual = adapter.readActual(desired, TENANCY_ID);
        assertThat(actual.statuses()).hasSize(5);
        for (var status : actual.statuses().values()) {
            assertThat(status).isEqualTo(NodeStatus.PRESENT);
        }

        // Verify provider configs stored
        assertThat(providerConfigStore.forAgent("agent-1")).containsKey("claudony");
        var storedConfig = providerConfigStore.forAgent("agent-1").get("claudony");
        assertThat(storedConfig.providerName()).isEqualTo("claudony");
        assertThat(storedConfig.config().get("tools")).isEqualTo("read,write");

        // Verify case type definition payload resolved
        var caseTypeNode = desired.nodes().values().stream()
                .filter(n -> n.spec() instanceof CaseTypeNodeSpec)
                .findFirst()
                .orElseThrow();
        var resolvedSpec = (CaseTypeNodeSpec) caseTypeNode.spec();
        assertThat(resolvedSpec.definitionPayload()).isNotNull();
        assertThat(resolvedSpec.definitionPayload().get("namespace")).isEqualTo("io.casehub.devtown");
        assertThat(resolvedSpec.definitionPayload().get("name")).isEqualTo("pr-review");
    }

    @Test
    void driftDetection_specHashChangeReportsDrifted() {
        // Create and provision an agent
        var agentCap = new AgentCapability("cap-b", null, null, null, null, null, null, null, List.of(), List.of(), List.of(), Map.of(), null, List.of());
        var agentDisp = AgentDisposition.builder().delegation(false).build();
        var agentSpec = new AgentNodeSpec("agent-drift", "Original", "worker", "anthropic", "claude", "4.6",
                "1.0", "fp1", "domain", "slot", "disp", null, Map.of(), List.of(agentCap), agentDisp, "US", "policy", null, List.of());

        var deploymentGoals = new DeploymentGoals(
                List.of(new GoalEntry<>(agentSpec, List.of())),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of());

        var desired = compileGoals(deploymentGoals, graphFactory);
        var provisionContext = new ProvisionContext(TENANCY_ID, desired);
        var node = desired.nodes().values().iterator().next();
        var result = provisioner.provision(node, provisionContext);
        assertThat(result).isInstanceOf(ProvisionResult.Success.class);

        // Compile a modified agent (different name field = different spec hash)
        var modifiedSpec = new AgentNodeSpec("agent-drift", "Modified Name", "worker", "anthropic", "claude", "4.6",
                "1.0", "fp1", "domain", "slot", "disp", null, Map.of(), List.of(agentCap), agentDisp, "US", "policy", null, List.of());
        var modifiedGoals = new DeploymentGoals(
                List.of(new GoalEntry<>(modifiedSpec, List.of())),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of());
        var modifiedDesired = compileGoals(modifiedGoals, graphFactory);

        // Read actual state — should detect drift
        var actual = adapter.readActual(modifiedDesired, TENANCY_ID);
        var status = actual.statuses().get(NodeId.of("agent-drift"));
        assertThat(status).isEqualTo(NodeStatus.DRIFTED);
    }

    @Test
    void driftDetection_endpointPropertyChangeReportsDrifted() {
        // Create and provision a KAFKA endpoint
        var endpointSpec = new EndpointNodeSpec(
                "test/kafka-drift",
                EndpointType.SERVICE,
                EndpointProtocol.KAFKA,
                Map.of(EndpointPropertyKeys.TOPIC, "original.topic"),
                null,
                Set.of(EndpointCapability.RECEIVE));

        var deploymentGoals = new DeploymentGoals(
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(new GoalEntry<>(endpointSpec, List.of())),
                List.of(),
                List.of(),
                List.of(),
                List.of());

        var desired = compileGoals(deploymentGoals, graphFactory);
        var provisionContext = new ProvisionContext(TENANCY_ID, desired);
        var node = desired.nodes().values().iterator().next();
        var result = provisioner.provision(node, provisionContext);
        assertThat(result).isInstanceOf(ProvisionResult.Success.class);

        // Compile a modified endpoint (different topic = different properties)
        var modifiedSpec = new EndpointNodeSpec(
                "test/kafka-drift",
                EndpointType.SERVICE,
                EndpointProtocol.KAFKA,
                Map.of(EndpointPropertyKeys.TOPIC, "modified.topic"),
                null,
                Set.of(EndpointCapability.RECEIVE));
        var modifiedGoals = new DeploymentGoals(
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(new GoalEntry<>(modifiedSpec, List.of())),
                List.of(),
                List.of(),
                List.of(),
                List.of());
        var modifiedDesired = compileGoals(modifiedGoals, graphFactory);

        // Read actual state — should detect drift
        var actual = adapter.readActual(modifiedDesired, TENANCY_ID);
        var status = actual.statuses().get(NodeId.of("test/kafka-drift"));
        assertThat(status).isEqualTo(NodeStatus.DRIFTED);
    }

    @Test
    void eventSource_emitDrift() {
        var subscriber = eventSource.stream()
                .subscribe().withSubscriber(AssertSubscriber.create(10));

        eventSource.emitDrift(NodeId.of("node-1"));

        var items = subscriber.getItems();
        assertThat(items).hasSize(1);
        assertThat(items.get(0).node()).isEqualTo(NodeId.of("node-1"));
        assertThat(items.get(0).newStatus()).isEqualTo(NodeStatus.DRIFTED);
    }

    @Test
    void faultPolicy_returnsNoMutations() {
        var graph = graphFactory.empty();
        var event = new FaultEvent(NodeId.of("node-1"), FaultType.PROVISION_FAILED, "test error");

        var mutations = faultPolicy.onFault("tenant-1", event, graph, new ActualState(Map.of()));

        assertThat(mutations).isEmpty();
    }

    private DesiredStateGraph compileGoals(
            DeploymentGoals goals, io.casehub.desiredstate.api.DesiredStateGraphFactory factory) {
        List<DesiredNode> nodes = new ArrayList<>();
        List<Dependency> deps = new ArrayList<>();
        var resolvedCaseTypes = goals.caseTypes().stream().map(entry -> {
            var spec = entry.spec();
            if (spec.definitionFile() != null && spec.definitionPayload() == null) {
                var payload = definitionLoader.load(spec.definitionFile());
                var resolved = new CaseTypeNodeSpec(spec.namespace(), spec.name(), spec.version(),
                        spec.title(), spec.summary(), spec.definitionFile(), payload);
                return new GoalEntry<>(resolved, entry.dependsOn());
            }
            return entry;
        }).toList();
        addEntries(goals.agents(), nodes, deps);
        addEntries(goals.channels(), nodes, deps);
        addEntries(resolvedCaseTypes, nodes, deps);
        addEntries(goals.trust(), nodes, deps);
        addEntries(goals.endpoints(), nodes, deps);
        addEntries(goals.detections(), nodes, deps);
        addEntries(goals.applications(), nodes, deps);
        for (var entry : goals.pools()) {
            var spec = entry.spec();
            nodes.add(new DesiredNode(NodeId.of(spec.nodeId()), spec, HumanGating.NONE));
            deps.add(new Dependency(NodeId.of(spec.nodeId()), NodeId.of(spec.applicationId())));
            for (String dep : entry.dependsOn()) {
                deps.add(new Dependency(NodeId.of(spec.nodeId()), NodeId.of(dep)));
            }
        }
        return factory.of(nodes, deps);
    }

    private static <S extends io.casehub.ops.api.deployment.DeploymentNodeSpec> void addEntries(
            List<GoalEntry<S>> entries, List<DesiredNode> nodes, List<Dependency> deps) {
        for (var entry : entries) {
            var spec = entry.spec();
            nodes.add(new DesiredNode(NodeId.of(spec.nodeId()), spec, HumanGating.NONE));
            for (String dep : entry.dependsOn()) {
                deps.add(new Dependency(NodeId.of(spec.nodeId()), NodeId.of(dep)));
            }
        }
    }
}
