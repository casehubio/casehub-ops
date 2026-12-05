package io.casehub.ops.infra;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.casehub.desiredstate.api.ActualState;
import io.casehub.desiredstate.api.Dependency;
import io.casehub.desiredstate.api.DesiredNode;
import io.casehub.desiredstate.api.DesiredStateGraph;
import io.casehub.desiredstate.api.DesiredStateGraphFactory;
import io.casehub.desiredstate.api.FaultEvent;
import io.casehub.desiredstate.api.FaultType;
import io.casehub.desiredstate.api.HumanGating;
import io.casehub.desiredstate.api.NodeId;
import io.casehub.desiredstate.api.NodeStatus;
import io.casehub.desiredstate.api.ProvisionContext;
import io.casehub.desiredstate.api.ProvisionResult;
import io.casehub.desiredstate.runtime.DefaultDesiredStateGraphFactory;
import io.casehub.ops.api.approval.ApprovalDecision;
import io.casehub.ops.api.approval.ApprovalEvaluator;
import io.casehub.ops.api.approval.InMemoryPlanStore;
import io.casehub.ops.api.infra.InfraDesiredNodeSpec;
import io.casehub.ops.api.infra.InfraNodeSpec;
import io.casehub.ops.api.infra.K8sDeploymentSpec;
import io.casehub.ops.api.infra.K8sIngressSpec;
import io.casehub.ops.api.infra.K8sNamespaceSpec;
import io.casehub.ops.api.infra.K8sServiceSpec;
import io.casehub.ops.api.infra.spi.InfraBackend;
import io.casehub.ops.api.infra.spi.ResourceProvisioner;
import io.casehub.ops.api.infra.types.Labels;
import io.casehub.ops.api.infra.types.ResourceRequirements;
import io.casehub.ops.api.infra.types.ServiceType;
import io.casehub.ops.infra.standalone.InMemoryResourceProvisioner;
import io.casehub.ops.infra.standalone.StandaloneBackend;
import io.smallrye.mutiny.helpers.test.AssertSubscriber;

class InfraLifecycleIntegrationTest {

    private static final String BACKEND = "standalone";

    private static final DesiredStateGraphFactory GRAPH_FACTORY = new DefaultDesiredStateGraphFactory();

    private InMemoryResourceProvisioner provisioner;
    private StandaloneBackend standaloneBackend;
    private InfraNodeProvisioner nodeProvisioner;
    private InfraActualStateAdapter stateAdapter;

    @BeforeEach
    void setUp() {
        provisioner = new InMemoryResourceProvisioner();
        standaloneBackend = new StandaloneBackend(List.<ResourceProvisioner>of(provisioner));
        var backends = List.<InfraBackend>of(standaloneBackend);
        ApprovalEvaluator autoApprove = (node, action, tenancyId) -> new ApprovalDecision.AutoApproved();
        nodeProvisioner = new InfraNodeProvisioner(backends, autoApprove, new InMemoryPlanStore());
        stateAdapter = new InfraActualStateAdapter(backends);
    }

    private static DesiredNode infraNode(String id, InfraNodeSpec spec) {
        return new DesiredNode(NodeId.of(id), new InfraDesiredNodeSpec(spec, BACKEND), HumanGating.NONE);
    }

    @Test
    void fullLifecycle_declare_compile_provision_readState() {
        DesiredStateGraph graph = GRAPH_FACTORY.of(
                List.of(infraNode("ns1", new K8sNamespaceSpec("test-ns", Labels.empty()))),
                List.of());
        assertThat(graph.nodes()).hasSize(1);

        var node = graph.nodes().values().iterator().next();
        var ctx = new ProvisionContext("tenant-1", graph);
        var result = nodeProvisioner.provision(node, ctx);
        assertThat(result).isInstanceOf(ProvisionResult.Success.class);

        var actualState = stateAdapter.readActual(graph, "tenant-1");
        assertThat(actualState.statusOf(NodeId.of("ns1"))).contains(NodeStatus.PRESENT);
    }

    @Test
    void dependencyChain_namespace_deployment_service() {
        DesiredStateGraph graph = GRAPH_FACTORY.of(
                List.of(
                        infraNode("ns1", new K8sNamespaceSpec("production", Labels.empty())),
                        infraNode("d1", new K8sDeploymentSpec("production", "my-deploy", "nginx:1.25", 1,
                                new ResourceRequirements("100m", "500m", "128Mi", "512Mi"), Labels.empty())),
                        infraNode("s1", new K8sServiceSpec("production", "my-svc", 80, 8080,
                                ServiceType.CLUSTER_IP, Labels.empty(), Labels.empty()))),
                List.of(
                        new Dependency(NodeId.of("d1"), NodeId.of("ns1")),
                        new Dependency(NodeId.of("s1"), NodeId.of("d1"))));
        assertThat(graph.nodes()).hasSize(3);
        assertThat(graph.dependencies()).hasSize(2);

        // PROVISION all 3 nodes in dependency order
        var ctx = new ProvisionContext("tenant-1", graph);
        for (var node : graph.nodes().values()) {
            var result = nodeProvisioner.provision(node, ctx);
            assertThat(result)
                    .as("provisioning %s", node.id())
                    .isInstanceOf(ProvisionResult.Success.class);
        }

        // READ STATE: all 3 should be PRESENT
        var actualState = stateAdapter.readActual(graph, "tenant-1");
        assertThat(actualState.statusOf(NodeId.of("ns1"))).contains(NodeStatus.PRESENT);
        assertThat(actualState.statusOf(NodeId.of("d1"))).contains(NodeStatus.PRESENT);
        assertThat(actualState.statusOf(NodeId.of("s1"))).contains(NodeStatus.PRESENT);
    }

    @Test
    void detectDrift_emitsDriftEvent() {
        DesiredStateGraph graph = GRAPH_FACTORY.of(
                List.of(infraNode("ns1", new K8sNamespaceSpec("drift-ns", Labels.empty()))),
                List.of());
        var node = graph.nodes().values().iterator().next();
        nodeProvisioner.provision(node, new ProvisionContext("tenant-1", graph));

        // DRIFT: emit drift event and verify it arrives
        var eventSource = new InfraEventSource();
        var subscriber = eventSource.stream()
                .subscribe().withSubscriber(AssertSubscriber.create(10));

        eventSource.emitDrift(NodeId.of("ns1"));

        var items = subscriber.getItems();
        assertThat(items).hasSize(1);
        assertThat(items.get(0).node()).isEqualTo(NodeId.of("ns1"));
        assertThat(items.get(0).newStatus()).isEqualTo(NodeStatus.DRIFTED);
    }

    @Test
    void faultPolicy_provisionFailed_returnsNoMutation() {
        var faultPolicy = new InfraFaultPolicy();
        var faultEvent = new FaultEvent(
                NodeId.of("broken-node"),
                FaultType.PROVISION_FAILED,
                "unsupported resource type");

        var mutations = faultPolicy.onFault("tenant-1", faultEvent, GRAPH_FACTORY.empty(), new ActualState(java.util.Map.of()));

        assertThat(mutations).isEmpty();
    }

    @Test
    void multipleResourceTypes_allProvisionSuccessfully() {
        DesiredStateGraph graph = GRAPH_FACTORY.of(
                List.of(
                        infraNode("ns1", new K8sNamespaceSpec("multi-ns", Labels.empty())),
                        infraNode("d1", new K8sDeploymentSpec("multi-ns", "app-deploy", "app:latest", 1,
                                new ResourceRequirements("100m", "500m", "128Mi", "512Mi"), Labels.empty())),
                        infraNode("s1", new K8sServiceSpec("multi-ns", "app-svc", 80, 8080,
                                ServiceType.CLUSTER_IP, Labels.empty(), Labels.empty())),
                        infraNode("i1", new K8sIngressSpec("multi-ns", "app-ingress", "app.example.com",
                                List.of(), Labels.empty()))),
                List.of(
                        new Dependency(NodeId.of("d1"), NodeId.of("ns1")),
                        new Dependency(NodeId.of("s1"), NodeId.of("d1")),
                        new Dependency(NodeId.of("i1"), NodeId.of("s1"))));
        assertThat(graph.nodes()).hasSize(4);
        var ctx = new ProvisionContext("tenant-1", graph);
        for (var node : graph.nodes().values()) {
            var result = nodeProvisioner.provision(node, ctx);
            assertThat(result)
                    .as("provisioning %s", node.id())
                    .isInstanceOf(ProvisionResult.Success.class);
        }

        // READ STATE: all 4 should be PRESENT
        var actualState = stateAdapter.readActual(graph, "tenant-1");
        assertThat(actualState.statusOf(NodeId.of("ns1"))).contains(NodeStatus.PRESENT);
        assertThat(actualState.statusOf(NodeId.of("d1"))).contains(NodeStatus.PRESENT);
        assertThat(actualState.statusOf(NodeId.of("s1"))).contains(NodeStatus.PRESENT);
        assertThat(actualState.statusOf(NodeId.of("i1"))).contains(NodeStatus.PRESENT);
    }

    @Test
    void readState_unprovisionedNode_returnsUnknown() {
        DesiredStateGraph graph = GRAPH_FACTORY.of(
                List.of(infraNode("ns1", new K8sNamespaceSpec("ghost-ns", Labels.empty()))),
                List.of());
        var actualState = stateAdapter.readActual(graph, "tenant-1");
        assertThat(actualState.statusOf(NodeId.of("ns1"))).contains(NodeStatus.UNKNOWN);
    }
}
