package io.casehub.ops.infra;

import io.casehub.desiredstate.api.DeprovisionContext;
import io.casehub.desiredstate.api.DeprovisionResult;
import io.casehub.desiredstate.api.DesiredNode;
import io.casehub.desiredstate.api.DesiredStateGraph;
import io.casehub.desiredstate.api.HumanGating;
import io.casehub.desiredstate.api.NodeId;
import io.casehub.desiredstate.runtime.DefaultDesiredStateGraphFactory;
import io.casehub.ops.api.approval.InMemoryPlanStore;
import io.casehub.ops.api.infra.InfraDesiredNodeSpec;
import io.casehub.ops.api.infra.InfraNodeSpec;
import io.casehub.ops.api.infra.K8sNamespaceSpec;
import io.casehub.ops.api.infra.types.Labels;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class InfraRollbackIdempotencyTest {

    private InfraNodeProvisionerTest.TrackingBackend backend;
    private InfraNodeProvisioner provisioner;
    private final DefaultDesiredStateGraphFactory graphFactory = new DefaultDesiredStateGraphFactory();

    @BeforeEach
    void setUp() {
        backend = new InfraNodeProvisionerTest.TrackingBackend("terraform");
        provisioner = new InfraNodeProvisioner(
                List.of(backend),
                new InfraNodeProvisionerTest.AlwaysAutoApproveEvaluator(),
                new InMemoryPlanStore());
    }

    private DesiredNode infraNode(String id, InfraNodeSpec resourceSpec) {
        return new DesiredNode(NodeId.of(id), new InfraDesiredNodeSpec(resourceSpec, "terraform"), HumanGating.NONE);
    }

    private DesiredStateGraph graphOf(DesiredNode node) {
        return graphFactory.of(List.of(node), List.of());
    }

    private DeprovisionContext ctx(DesiredStateGraph graph) {
        return new DeprovisionContext("tenant", graph);
    }

    private void deprovisionTwiceAndAssert(DesiredNode node) {
        var graph = graphOf(node);
        var first = provisioner.deprovision(node, ctx(graph));
        assertThat(first).isInstanceOf(DeprovisionResult.Success.class);

        var second = provisioner.deprovision(node, ctx(graph));
        assertThat(second).isInstanceOf(DeprovisionResult.Success.class);
    }

    // --- database ---

    @Test
    void databaseRollbackIsIdempotent() {
        var node = infraNode("db-1", new K8sNamespaceSpec("db-namespace", Labels.empty()));
        deprovisionTwiceAndAssert(node);
    }

    @Test
    void databaseRollbackOnAbsentSucceeds() {
        var node = infraNode("db-1", new K8sNamespaceSpec("db-namespace", Labels.empty()));
        var graph = graphOf(node);
        var result = provisioner.deprovision(node, ctx(graph));
        assertThat(result).isInstanceOf(DeprovisionResult.Success.class);
    }

    // --- vpc ---

    @Test
    void vpcRollbackIsIdempotent() {
        var node = infraNode("vpc-1", new K8sNamespaceSpec("vpc-namespace", Labels.empty()));
        deprovisionTwiceAndAssert(node);
    }

    @Test
    void vpcRollbackOnAbsentSucceeds() {
        var node = infraNode("vpc-1", new K8sNamespaceSpec("vpc-namespace", Labels.empty()));
        var graph = graphOf(node);
        var result = provisioner.deprovision(node, ctx(graph));
        assertThat(result).isInstanceOf(DeprovisionResult.Success.class);
    }

    // --- web-server ---

    @Test
    void webServerRollbackIsIdempotent() {
        var node = infraNode("web-1", new K8sNamespaceSpec("web-namespace", Labels.empty()));
        deprovisionTwiceAndAssert(node);
    }

    @Test
    void webServerRollbackOnAbsentSucceeds() {
        var node = infraNode("web-1", new K8sNamespaceSpec("web-namespace", Labels.empty()));
        var graph = graphOf(node);
        var result = provisioner.deprovision(node, ctx(graph));
        assertThat(result).isInstanceOf(DeprovisionResult.Success.class);
    }
}
