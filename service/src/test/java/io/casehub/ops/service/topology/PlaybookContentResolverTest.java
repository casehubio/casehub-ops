package io.casehub.ops.service.topology;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlaybookContentResolverTest {

    @TempDir
    Path tempDir;

    @Test
    void resolvesColocatedPlaybook() throws IOException {
        Files.writeString(tempDir.resolve("approval-quorum.playbook.yaml"),
                "playbook: \"1.0\"\nschema: protocol\nname: quorum-approval\n---\n- log: \"dispatch\"\n");
        var resolver = new PlaybookContentResolver();
        var result = resolver.resolve(Map.of("QUORUM_APPROVAL", "approval-quorum"), tempDir);
        assertThat(result).containsKey("QUORUM_APPROVAL");
        assertThat(result.get("QUORUM_APPROVAL")).contains("dispatch");
    }

    @Test
    void missingPlaybookFileThrows() {
        var resolver = new PlaybookContentResolver();
        assertThatThrownBy(() -> resolver.resolve(Map.of("X", "nonexistent"), tempDir))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nonexistent.playbook.yaml");
    }

    @Test
    void emptyPlaybooksMapReturnsEmpty() {
        var resolver = new PlaybookContentResolver();
        var result = resolver.resolve(Map.of(), tempDir);
        assertThat(result).isEmpty();
    }

    @Test
    void nullPlaybooksMapReturnsEmpty() {
        var resolver = new PlaybookContentResolver();
        var result = resolver.resolve(null, tempDir);
        assertThat(result).isEmpty();
    }

    @Test
    void multiplePlaybooksResolved() throws IOException {
        Files.writeString(tempDir.resolve("alpha.playbook.yaml"),
                "playbook: \"1.0\"\nschema: protocol\nname: alpha\n---\n- log: \"a\"\n");
        Files.writeString(tempDir.resolve("beta.playbook.yaml"),
                "playbook: \"1.0\"\nschema: protocol\nname: beta\n---\n- log: \"b\"\n");
        var resolver = new PlaybookContentResolver();
        var result = resolver.resolve(Map.of("PROTO_A", "alpha", "PROTO_B", "beta"), tempDir);
        assertThat(result).hasSize(2);
        assertThat(result).containsKeys("PROTO_A", "PROTO_B");
    }

    @Test
    void unparseablePlaybookThrows() throws IOException {
        Files.writeString(tempDir.resolve("bad.playbook.yaml"), "not valid playbook content at all");
        var resolver = new PlaybookContentResolver();
        assertThatThrownBy(() -> resolver.resolve(Map.of("X", "bad"), tempDir))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("bad.playbook.yaml");
    }


    @Test
    void pathTraversalInPlaybookNameThrows() {
        var resolver = new PlaybookContentResolver();
        assertThatThrownBy(() -> resolver.resolve(Map.of("X", "../etc/passwd"), tempDir))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("../etc/passwd")
                .hasMessageContaining("path separator");
    }

    @Test
    void parseableButInvalidPlaybookThrows() throws IOException {
        Files.writeString(tempDir.resolve("broken.playbook.yaml"),
                "playbook: \"1.0\"\nschema: protocol\nname: broken\n---\n- unknown-step-type: \"will fail compilation\"\n");
        var resolver = new PlaybookContentResolver();
        assertThatThrownBy(() -> resolver.resolve(Map.of("X", "broken"), tempDir))
                .hasMessageContaining("broken.playbook.yaml");
    }

    @Test
    void resolveAndEnrichEnrichesChannelNodes() throws IOException {
        Files.writeString(tempDir.resolve("approval-quorum.playbook.yaml"),
                          "playbook: \"1.0\"\nschema: protocol\nname: quorum-approval\n---\n- log: \"dispatch\"\n");
        var withPlaybooks = new io.casehub.ops.api.deployment.ChannelNodeSpec(
                "gate", null, io.casehub.qhorus.api.channel.ChannelSemantic.APPEND, null, null, null, null,
                null, null, null, null, null, null, null,
                java.util.List.of("QUORUM_APPROVAL"),
                Map.of("QUORUM_APPROVAL", "approval-quorum"),
                null,
                java.util.List.of("coordinator"), Map.of());
        var withoutPlaybooks = new io.casehub.ops.api.deployment.ChannelNodeSpec(
                "plain", null, io.casehub.qhorus.api.channel.ChannelSemantic.APPEND, null, null, null, null,
                null, null, null, null, null, null, null,
                null, null, null, null, null);
        var nodeWithPlaybooks = new io.casehub.desiredstate.api.DesiredNode(
                io.casehub.desiredstate.api.NodeId.of("ch1"), withPlaybooks, io.casehub.desiredstate.api.HumanGating.NONE, null, io.casehub.desiredstate.api.TargetStatus.ACTIVE);
        var nodeWithout = new io.casehub.desiredstate.api.DesiredNode(
                io.casehub.desiredstate.api.NodeId.of("ch2"), withoutPlaybooks, io.casehub.desiredstate.api.HumanGating.NONE, null, io.casehub.desiredstate.api.TargetStatus.ACTIVE);

        var result = PlaybookContentResolver.resolveAndEnrich(
                java.util.List.of(nodeWithPlaybooks, nodeWithout), tempDir);

        assertThat(result).hasSize(2);
        var enrichedSpec = (io.casehub.ops.api.deployment.ChannelNodeSpec) result.get(0).spec();
        assertThat(enrichedSpec.protocolPlaybookContents()).containsKey("QUORUM_APPROVAL");
        assertThat(enrichedSpec.protocolPlaybookContents().get("QUORUM_APPROVAL")).contains("dispatch");
        assertThat(result.get(1).id()).isEqualTo(io.casehub.desiredstate.api.NodeId.of("ch2"));
    }
}
