package io.casehub.ops.topology.reconciliation;

import io.casehub.desiredstate.api.DeprovisionContext;
import io.casehub.desiredstate.api.DeprovisionResult;
import io.casehub.desiredstate.api.DesiredNode;
import io.casehub.desiredstate.api.DesiredStateGraph;
import io.casehub.desiredstate.api.HumanGating;
import io.casehub.desiredstate.api.NodeId;
import io.casehub.desiredstate.api.NodeSpec;
import io.casehub.desiredstate.api.NodeType;
import io.casehub.desiredstate.api.ProvisionContext;
import io.casehub.desiredstate.api.ProvisionResult;
import io.casehub.desiredstate.runtime.DefaultDesiredStateGraphFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("reconciliation")
class FailableNodeProvisionerTest {

    private static final DesiredStateGraph EMPTY_GRAPH = new DefaultDesiredStateGraphFactory().empty();

    private FailableNodeProvisioner provisioner;

    @BeforeEach
    void setUp() {
        provisioner = new FailableNodeProvisioner();
        provisioner.setHandledTypes(Set.of(NodeType.of("k8s_deployment")));
    }

    @Test
    void provision_succeeds_by_default() {
        DesiredNode     node   = new DesiredNode(NodeId.of("app"), new TestSpec("k8s_deployment"), HumanGating.NONE);
        ProvisionResult result = provisioner.provision(node, new ProvisionContext("tenant", EMPTY_GRAPH));
        assertThat(result).isInstanceOf(ProvisionResult.Success.class);
        assertThat(provisioner.provisioned).containsExactly(node);
    }

    @Test
    void provision_fails_when_node_configured_to_fail() {
        provisioner.failNode("app", 2);
        DesiredNode      node = new DesiredNode(NodeId.of("app"), new TestSpec("k8s_deployment"), HumanGating.NONE);
        ProvisionContext ctx  = new ProvisionContext("tenant", EMPTY_GRAPH);

        ProvisionResult r1 = provisioner.provision(node, ctx);
        assertThat(r1).isInstanceOf(ProvisionResult.Failed.class);

        ProvisionResult r2 = provisioner.provision(node, ctx);
        assertThat(r2).isInstanceOf(ProvisionResult.Failed.class);

        ProvisionResult r3 = provisioner.provision(node, ctx);
        assertThat(r3).isInstanceOf(ProvisionResult.Success.class);
    }

    @Test
    void deprovision_succeeds_by_default() {
        DesiredNode       node   = new DesiredNode(NodeId.of("app"), new TestSpec("k8s_deployment"), HumanGating.NONE);
        DeprovisionResult result = provisioner.deprovision(node, new DeprovisionContext("tenant", EMPTY_GRAPH));
        assertThat(result).isInstanceOf(DeprovisionResult.Success.class);
        assertThat(provisioner.deprovisioned).containsExactly(node);
    }

    @Test
    void records_provision_order() {
        DesiredNode      a   = new DesiredNode(NodeId.of("a"), new TestSpec("k8s_deployment"), HumanGating.NONE);
        DesiredNode      b   = new DesiredNode(NodeId.of("b"), new TestSpec("k8s_deployment"), HumanGating.NONE);
        ProvisionContext ctx = new ProvisionContext("tenant", EMPTY_GRAPH);
        provisioner.provision(a, ctx);
        provisioner.provision(b, ctx);
        assertThat(provisioner.provisioned).containsExactly(a, b);
    }

    @Test
    void clear_resets_state() {
        provisioner.failNode("x", 1);
        DesiredNode node = new DesiredNode(NodeId.of("x"), new TestSpec("k8s_deployment"), HumanGating.NONE);
        provisioner.provision(node, new ProvisionContext("tenant", EMPTY_GRAPH));
        provisioner.clear();
        assertThat(provisioner.provisioned).isEmpty();
        ProvisionResult result = provisioner.provision(node, new ProvisionContext("tenant", EMPTY_GRAPH));
        assertThat(result).isInstanceOf(ProvisionResult.Success.class);
    }


    @Test
    void deprovision_fails_when_node_configured_to_fail() {
        provisioner.failDeprovision("app", 2);
        DesiredNode        node = new DesiredNode(NodeId.of("app"), new TestSpec("k8s_deployment"), HumanGating.NONE);
        DeprovisionContext ctx  = new DeprovisionContext("tenant", EMPTY_GRAPH);

        DeprovisionResult r1 = provisioner.deprovision(node, ctx);
        assertThat(r1).isInstanceOf(DeprovisionResult.Failed.class);
        assertThat(((DeprovisionResult.Failed) r1).reason()).contains("app");

        DeprovisionResult r2 = provisioner.deprovision(node, ctx);
        assertThat(r2).isInstanceOf(DeprovisionResult.Failed.class);

        DeprovisionResult r3 = provisioner.deprovision(node, ctx);
        assertThat(r3).isInstanceOf(DeprovisionResult.Success.class);
    }


    @Test
    void clear_resets_deprovision_state() {
        provisioner.failDeprovision("x", 1);
        DesiredNode       node = new DesiredNode(NodeId.of("x"), new TestSpec("k8s_deployment"), HumanGating.NONE);
        DeprovisionResult r1   = provisioner.deprovision(node, new DeprovisionContext("tenant", EMPTY_GRAPH));
        assertThat(r1).isInstanceOf(DeprovisionResult.Failed.class);

        provisioner.clear();
        DeprovisionResult r2 = provisioner.deprovision(node, new DeprovisionContext("tenant", EMPTY_GRAPH));
        assertThat(r2).isInstanceOf(DeprovisionResult.Success.class);
    }


    @Test
    void concurrent_deprovision_failureBudget_oneFailsOneSucceeds() throws Exception {
        provisioner.failDeprovision("app", 1);
        DesiredNode        node = new DesiredNode(NodeId.of("app"), new TestSpec("k8s_deployment"), HumanGating.NONE);
        DeprovisionContext ctx  = new DeprovisionContext("tenant", EMPTY_GRAPH);

        var barrier = new java.util.concurrent.CyclicBarrier(2);
        var exec    = java.util.concurrent.Executors.newFixedThreadPool(2);

        var f1 = exec.submit(() -> {
            barrier.await();
            return provisioner.deprovision(node, ctx);
        });
        var f2 = exec.submit(() -> {
            barrier.await();
            return provisioner.deprovision(node, ctx);
        });

        var r1 = f1.get();
        var r2 = f2.get();

        long failCount = java.util.stream.Stream.of(r1, r2)
                                                .filter(r -> r instanceof DeprovisionResult.Failed).count();
        long successCount = java.util.stream.Stream.of(r1, r2)
                                                   .filter(r -> r instanceof DeprovisionResult.Success).count();

        assertThat(failCount).as("Exactly one thread should get Failed").isEqualTo(1);
        assertThat(successCount).as("Exactly one thread should get Success").isEqualTo(1);
        assertThat(provisioner.deprovisioned).hasSize(2);
        exec.shutdown();
    }

    private record TestSpec(String type) implements NodeSpec {
        @Override
        public NodeType nodeType() {
            return NodeType.of(type);
        }
    }
}
