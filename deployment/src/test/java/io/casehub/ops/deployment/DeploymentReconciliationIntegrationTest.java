package io.casehub.ops.deployment;

import io.casehub.desiredstate.api.Dependency;
import io.casehub.desiredstate.api.DeprovisionContext;
import io.casehub.desiredstate.api.DesiredNode;
import io.casehub.desiredstate.api.DeprovisionResult;
import io.casehub.desiredstate.api.DesiredStateGraph;
import io.casehub.desiredstate.api.HumanGating;
import io.casehub.desiredstate.api.NodeId;
import io.casehub.desiredstate.api.NodeStatus;
import io.casehub.desiredstate.api.ProvisionContext;
import io.casehub.desiredstate.api.ProvisionResult;
import io.casehub.desiredstate.api.StepAction;
import io.casehub.desiredstate.runtime.DefaultDesiredStateGraphFactory;
import io.casehub.desiredstate.runtime.TransitionPlanner;
import io.casehub.ops.api.SpecHashStore;
import io.casehub.ops.api.deployment.AgentNodeSpec;
import io.casehub.ops.api.deployment.DeploymentGoals;
import io.casehub.ops.api.deployment.DetectionNodeSpec;
import io.casehub.ops.api.deployment.GoalEntry;
import io.casehub.ops.api.deployment.NodeDriftChecker;
import io.casehub.ops.api.deployment.PrebuiltImagePipeline;
import io.casehub.ops.deployment.drift.AgentDriftChecker;
import io.casehub.ops.deployment.drift.CaseTypeDriftChecker;
import io.casehub.ops.deployment.drift.ChannelDriftChecker;
import io.casehub.ops.deployment.drift.DetectionDriftChecker;
import io.casehub.ops.deployment.drift.EndpointDriftChecker;
import io.casehub.ops.deployment.drift.TrustPolicyDriftChecker;
import io.casehub.ops.deployment.handler.CaseHubAppProvisionHandler;
import io.casehub.ops.deployment.handler.CaseTypeProvisionHandler;
import io.casehub.ops.deployment.handler.ChannelProvisionHandler;
import io.casehub.ops.deployment.handler.DetectionProvisionHandler;
import io.casehub.ops.deployment.handler.EndpointProvisionHandler;
import io.casehub.ops.deployment.handler.TrustPolicyProvisionHandler;
import io.casehub.ops.testing.StubAgentRegistry;
import io.casehub.ops.testing.StubChannelBindingStore;
import io.casehub.ops.testing.StubChannelStore;
import io.casehub.ops.testing.StubDeploymentTarget;
import io.casehub.ops.testing.StubEndpointRegistry;
import io.casehub.ras.api.ChainMode;
import io.casehub.ras.api.SituationRegistrar;
import io.casehub.ras.api.SituationRegistration;
import io.casehub.ras.api.TriggerAction;
import io.casehub.ras.api.TriggerMode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;

class DeploymentReconciliationIntegrationTest {

    private static final String TENANCY_ID = "tenant-1";

    private DeploymentGoalLoader goalLoader;
    private io.casehub.desiredstate.api.DesiredStateGraphFactory compileFactory;
    private DeploymentNodeProvisioner provisioner;
    private DeploymentActualStateAdapter adapter;
    private TransitionPlanner planner;
    private DefaultDesiredStateGraphFactory graphFactory;

    private StubAgentRegistry agentRegistry;
    private StubEndpointRegistry endpointRegistry;
    private StubSituationRegistrar situationRegistrar;

    @BeforeEach
    void setUp() {
        agentRegistry = new StubAgentRegistry();
        var channelStore = new StubChannelStore();
        var bindingStore = new StubChannelBindingStore();
        var channelOps = new StubChannelOperations(channelStore, TENANCY_ID);
        endpointRegistry = new StubEndpointRegistry();
        var providerConfigStore = new DeploymentProviderConfigStore();
        var caseTypeHandler = new CaseTypeProvisionHandler();
        var trustProvider = new DeploymentTrustRoutingPolicyProvider();
        situationRegistrar = new StubSituationRegistrar();

        var specHashStore = new SpecHashStore();

        var driftCheckers = List.<NodeDriftChecker>of(
                new AgentDriftChecker(agentRegistry),
                new ChannelDriftChecker(channelStore, bindingStore),
                new CaseTypeDriftChecker(caseTypeHandler),
                new TrustPolicyDriftChecker(trustProvider),
                new EndpointDriftChecker(endpointRegistry),
                new DetectionDriftChecker(situationRegistrar));

        goalLoader = new DeploymentGoalLoader();
        compileFactory = graphFactory;
        provisioner = new DeploymentNodeProvisioner(
                agentRegistry,
                providerConfigStore,
                new ChannelProvisionHandler(channelOps),
                caseTypeHandler,
                new TrustPolicyProvisionHandler(trustProvider),
                new EndpointProvisionHandler(endpointRegistry),
                new DetectionProvisionHandler(situationRegistrar),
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
        adapter = new DeploymentActualStateAdapter(driftCheckers, specHashStore);
        planner = new TransitionPlanner();
        graphFactory = new DefaultDesiredStateGraphFactory();
    }

    @Test
    void greenField_yamlLoad_provisionAll_loopClosure() {
        var goals = loadGoalsWithDetection();
        var desired = compileGoals(goals, graphFactory);
        assertThat(desired.nodes()).hasSize(6);

        var actual = adapter.readActual(desired, TENANCY_ID);
        for (var status : actual.statuses().values()) {
            assertThat(status).isEqualTo(NodeStatus.ABSENT);
        }

        var plan = planner.plan(desired, actual);
        assertThat(plan.flatAdditions()).isNotEmpty();

        for (var step : plan.flatAdditions()) {
            if (step.action() == StepAction.PROVISION) {
                var result = provisioner.provision(step.node(), new ProvisionContext(TENANCY_ID, desired));
                assertThat(result).as("provisioning %s", step.node().id()).isInstanceOf(ProvisionResult.Success.class);
            }
        }

        var actualAfter = adapter.readActual(desired, TENANCY_ID);
        for (var entry : actualAfter.statuses().entrySet()) {
            assertThat(entry.getValue()).as("node %s", entry.getKey()).isEqualTo(NodeStatus.PRESENT);
        }

        var secondPlan = planner.plan(desired, actualAfter);
        assertThat(secondPlan.flatAdditions()).isEmpty();
        assertThat(secondPlan.flatRemovals()).isEmpty();
    }

    @Test
    void driftRemediation_modifySpec_recompile_remediate() {
        var goals = loadGoalsWithDetection();
        var desired = compileGoals(goals, graphFactory);
        provisionAll(desired);

        var modifiedGoals = withModifiedAgentName(goals, "Modified Agent Name");
        var modifiedDesired = compileGoals(modifiedGoals, graphFactory);

        var driftActual = adapter.readActual(modifiedDesired, TENANCY_ID);
        assertThat(driftActual.statusOf(NodeId.of("recon-agent"))).contains(NodeStatus.DRIFTED);

        var remediationPlan = planner.plan(modifiedDesired, driftActual);
        assertThat(remediationPlan.flatAdditions()).isNotEmpty();

        for (var step : remediationPlan.flatAdditions()) {
            if (step.action() == StepAction.PROVISION) {
                var result = provisioner.provision(step.node(), new ProvisionContext(TENANCY_ID, modifiedDesired));
                assertThat(result).isInstanceOf(ProvisionResult.Success.class);
            }
        }

        var afterRemediation = adapter.readActual(modifiedDesired, TENANCY_ID);
        for (var entry : afterRemediation.statuses().entrySet()) {
            assertThat(entry.getValue()).as("node %s after remediation", entry.getKey()).isEqualTo(NodeStatus.PRESENT);
        }

        var closurePlan = planner.plan(modifiedDesired, afterRemediation);
        assertThat(closurePlan.flatAdditions()).isEmpty();
        assertThat(closurePlan.flatRemovals()).isEmpty();
    }

    @Test
    void nodeRemoval_removeDetection_deprovision_positiveAbsence() {
        var goals = loadGoalsWithDetection();
        var desired = compileGoals(goals, graphFactory);
        provisionAll(desired);

        assertThat(situationRegistrar.exists("recon-detect")).isTrue();

        var reducedGoals = withoutDetections(goals);
        var reducedDesired = compileGoals(reducedGoals, graphFactory);
        assertThat(reducedDesired.nodes()).hasSize(5);

        var fullActual = adapter.readActual(desired, TENANCY_ID);
        var removalPlan = planner.plan(reducedDesired, fullActual);
        assertThat(removalPlan.flatRemovals()).isNotEmpty();
        assertThat(removalPlan.flatRemovals()).anySatisfy(step -> {
            assertThat(step.node().id()).isEqualTo(NodeId.of("recon-detect"));
            assertThat(step.action()).isEqualTo(StepAction.DEPROVISION);
        });

        for (var step : removalPlan.flatRemovals()) {
            if (step.action() == StepAction.DEPROVISION) {
                var originalNode = desired.nodes().get(step.node().id());
                var result = provisioner.deprovision(originalNode, new DeprovisionContext(TENANCY_ID, reducedDesired));
                assertThat(result).isInstanceOf(DeprovisionResult.Success.class);
            }
        }

        assertThat(situationRegistrar.exists("recon-detect")).isFalse();

        var afterRemoval = adapter.readActual(reducedDesired, TENANCY_ID);
        for (var entry : afterRemoval.statuses().entrySet()) {
            assertThat(entry.getValue()).as("node %s still present", entry.getKey()).isEqualTo(NodeStatus.PRESENT);
        }
    }

    private DeploymentGoals loadGoalsWithDetection() {
        var yamlGoals = goalLoader.load("test-deployment/reconciliation-topology.yaml");
        var detection = new DetectionNodeSpec(
                "recon-detect", Set.of("test.event"),
                Duration.ofMinutes(5), null,
                new ChainMode.Streak("g1", 3),
                new TriggerAction.NotifyOnly(),
                new TriggerMode.FireOnce());
        return new DeploymentGoals(
                yamlGoals.agents(), yamlGoals.channels(), yamlGoals.caseTypes(),
                yamlGoals.trust(), yamlGoals.endpoints(),
                List.of(new GoalEntry<>(detection, List.of())),
                yamlGoals.pools(),
                yamlGoals.applications(),
                yamlGoals.adaptations());
    }

    private void provisionAll(DesiredStateGraph desired) {
        var actual = adapter.readActual(desired, TENANCY_ID);
        var plan = planner.plan(desired, actual);
        for (var step : plan.flatAdditions()) {
            if (step.action() == StepAction.PROVISION) {
                provisioner.provision(step.node(), new ProvisionContext(TENANCY_ID, desired));
            }
        }
    }

    private DeploymentGoals withModifiedAgentName(DeploymentGoals goals, String newName) {
        var modifiedAgents = goals.agents().stream().map(entry -> {
            var s = entry.spec();
            var modified = new AgentNodeSpec(
                    s.agentId(), newName, s.slot(), s.provider(),
                    s.modelFamily(), s.modelVersion(), s.version(),
                    s.weightsFingerprint(), s.domainVocabulary(), s.slotVocabulary(),
                    s.dispositionVocabulary(), s.styleVocabulary(), s.axisVocabularies(),
                    s.capabilities(), s.disposition(), s.jurisdiction(),
                    s.dataHandlingPolicy(), s.briefing(), s.providerConfigs());
            return new GoalEntry<>(modified, entry.dependsOn());
        }).toList();
        return new DeploymentGoals(modifiedAgents, goals.channels(), goals.caseTypes(),
                goals.trust(), goals.endpoints(), goals.detections(), goals.pools(), goals.applications(), goals.adaptations());
    }

    private DeploymentGoals withoutDetections(DeploymentGoals goals) {
        return new DeploymentGoals(goals.agents(), goals.channels(), goals.caseTypes(),
                goals.trust(), goals.endpoints(), List.of(), goals.pools(), goals.applications(), goals.adaptations());
    }

    static class StubSituationRegistrar implements SituationRegistrar {
        private final Map<String, SituationRegistration> registered = new ConcurrentHashMap<>();

        @Override
        public void register(SituationRegistration registration) {
            registered.put(registration.definition().situationId(), registration);
        }

        @Override
        public void deregister(String situationId) {
            registered.remove(situationId);
        }

        @Override
        public boolean exists(String situationId) {
            return registered.containsKey(situationId);
        }
    }

    private static DesiredStateGraph compileGoals(
            DeploymentGoals goals, io.casehub.desiredstate.api.DesiredStateGraphFactory factory) {
        List<DesiredNode> nodes = new ArrayList<>();
        List<Dependency> deps = new ArrayList<>();
        addEntries(goals.agents(), nodes, deps);
        addEntries(goals.channels(), nodes, deps);
        addEntries(goals.caseTypes(), nodes, deps);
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
