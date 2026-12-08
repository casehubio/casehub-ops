package io.casehub.ops.container;

import io.casehub.desiredstate.api.DeprovisionContext;
import io.casehub.desiredstate.api.DeprovisionResult;
import io.casehub.desiredstate.api.DesiredNode;
import io.casehub.desiredstate.api.DesiredStateGraph;
import io.casehub.desiredstate.api.HumanGating;
import io.casehub.desiredstate.api.NodeId;
import io.casehub.desiredstate.runtime.DefaultDesiredStateGraphFactory;
import io.casehub.ops.container.podman.PodmanContainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ContainerRollbackIdempotencyTest {

    private PodmanNodeProvisionerTest.RecordingPodmanClient recorder;
    private PodmanNodeProvisioner provisioner;
    private final DefaultDesiredStateGraphFactory graphFactory = new DefaultDesiredStateGraphFactory();

    @BeforeEach
    void setUp() {
        recorder = new PodmanNodeProvisionerTest.RecordingPodmanClient();
        provisioner = new PodmanNodeProvisioner(recorder);
    }

    private DesiredStateGraph graphOf(DesiredNode node) {
        return graphFactory.of(List.of(node), List.of());
    }

    private DeprovisionContext ctx(DesiredStateGraph graph) {
        return new DeprovisionContext("tenant", graph);
    }

    private void assertDeprovisionSuccess(DesiredNode node) {
        var graph = graphOf(node);
        var result = provisioner.deprovision(node, ctx(graph));
        assertThat(result).isInstanceOf(DeprovisionResult.Success.class);
    }

    // --- app-container ---

    @Test
    void appContainerRollbackIsIdempotent() {
        recorder.existingContainers.add(new PodmanContainer("c1", List.of("my-app"), "running", "img:1"));
        var spec = new AppContainerSpec("my-app", "img:1", Map.of(8080, 8080), Map.of(), Map.of());
        var node = new DesiredNode(NodeId.of("my-app"), spec, HumanGating.NONE);
        var graph = graphOf(node);

        var first = provisioner.deprovision(node, ctx(graph));
        assertThat(first).isInstanceOf(DeprovisionResult.Success.class);
        assertThat(recorder.stoppedContainers).hasSize(1);
        assertThat(recorder.removedContainers).hasSize(1);

        recorder.existingContainers.clear();
        var second = provisioner.deprovision(node, ctx(graph));
        assertThat(second).isInstanceOf(DeprovisionResult.Success.class);
        assertThat(recorder.stoppedContainers).hasSize(1);
        assertThat(recorder.removedContainers).hasSize(1);
    }

    @Test
    void appContainerRollbackOnAbsentSucceeds() {
        var spec = new AppContainerSpec("my-app", "img:1", Map.of(8080, 8080), Map.of(), Map.of());
        var node = new DesiredNode(NodeId.of("my-app"), spec, HumanGating.NONE);
        assertDeprovisionSuccess(node);
    }

    // --- database-container ---

    @Test
    void databaseContainerRollbackIsIdempotent() {
        recorder.existingContainers.add(new PodmanContainer("c2", List.of("my-db"), "running", "postgres:16"));
        var spec = new DatabaseContainerSpec("my-db", null, "testdb", "admin", "secret", "db-data");
        var node = new DesiredNode(NodeId.of("my-db"), spec, HumanGating.NONE);
        var graph = graphOf(node);

        var first = provisioner.deprovision(node, ctx(graph));
        assertThat(first).isInstanceOf(DeprovisionResult.Success.class);
        assertThat(recorder.stoppedContainers).hasSize(1);

        recorder.existingContainers.clear();
        var second = provisioner.deprovision(node, ctx(graph));
        assertThat(second).isInstanceOf(DeprovisionResult.Success.class);
        assertThat(recorder.stoppedContainers).hasSize(1);
    }

    @Test
    void databaseContainerRollbackOnAbsentSucceeds() {
        var spec = new DatabaseContainerSpec("my-db", null, "testdb", "admin", "secret", "db-data");
        var node = new DesiredNode(NodeId.of("my-db"), spec, HumanGating.NONE);
        assertDeprovisionSuccess(node);
    }

    // --- container-network ---

    @Test
    void networkRollbackIsIdempotent() {
        var spec = new NetworkSpec("ops-net");
        var node = new DesiredNode(NodeId.of("ops-net"), spec, HumanGating.NONE);
        var graph = graphOf(node);

        var first = provisioner.deprovision(node, ctx(graph));
        assertThat(first).isInstanceOf(DeprovisionResult.Success.class);

        var second = provisioner.deprovision(node, ctx(graph));
        assertThat(second).isInstanceOf(DeprovisionResult.Success.class);
    }

    @Test
    void networkRollbackOnAbsentSucceeds() {
        var spec = new NetworkSpec("ops-net");
        var node = new DesiredNode(NodeId.of("ops-net"), spec, HumanGating.NONE);
        assertDeprovisionSuccess(node);
    }

    // --- volume ---

    @Test
    void volumeRollbackIsIdempotent() {
        var spec = new VolumeSpec("data-vol", "local");
        var node = new DesiredNode(NodeId.of("data-vol"), spec, HumanGating.NONE);
        var graph = graphOf(node);

        var first = provisioner.deprovision(node, ctx(graph));
        assertThat(first).isInstanceOf(DeprovisionResult.Success.class);

        var second = provisioner.deprovision(node, ctx(graph));
        assertThat(second).isInstanceOf(DeprovisionResult.Success.class);
    }

    @Test
    void volumeRollbackOnAbsentSucceeds() {
        var spec = new VolumeSpec("data-vol", "local");
        var node = new DesiredNode(NodeId.of("data-vol"), spec, HumanGating.NONE);
        assertDeprovisionSuccess(node);
    }
}
