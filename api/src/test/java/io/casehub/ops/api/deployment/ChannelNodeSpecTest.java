package io.casehub.ops.api.deployment;

import java.util.List;
import java.util.Map;

import io.casehub.qhorus.api.channel.ChannelSemantic;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChannelNodeSpecTest {

    @Test
    void protocolPlaybooksKeyMustBeInProtocols() {
        assertThatThrownBy(() -> new ChannelNodeSpec(
                "gate", null, ChannelSemantic.APPEND, null, null, null, null,
                null, null, null, null, null, null, null,
                List.of("NEGOTIATION"),
                Map.of("QUORUM_APPROVAL", "approval-quorum"),
                null,
                List.of("coordinator"), Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("protocolPlaybooks key 'QUORUM_APPROVAL' not in protocols");
    }

    @Test
    void protocolPlaybooksAcceptedWhenKeysInProtocols() {
        var spec = new ChannelNodeSpec(
                "gate", null, ChannelSemantic.APPEND, null, null, null, null,
                null, null, null, null, null, null, null,
                List.of("QUORUM_APPROVAL"),
                Map.of("QUORUM_APPROVAL", "approval-quorum"),
                null,
                List.of("coordinator"), Map.of());
        assertThat(spec.protocolPlaybooks()).containsEntry("QUORUM_APPROVAL", "approval-quorum");
    }

    @Test
    void withProtocolPlaybookContentsCreatesNewSpec() {
        var spec = new ChannelNodeSpec(
                "gate", null, ChannelSemantic.APPEND, null, null, null, null,
                null, null, null, null, null, null, null,
                List.of("QUORUM_APPROVAL"),
                Map.of("QUORUM_APPROVAL", "approval-quorum"),
                null,
                List.of("coordinator"), Map.of());
        var enriched = spec.withProtocolPlaybookContents(
                Map.of("QUORUM_APPROVAL", "playbook-yaml-content"));
        assertThat(enriched.protocolPlaybookContents())
                .containsEntry("QUORUM_APPROVAL", "playbook-yaml-content");
        assertThat(enriched.protocolPlaybooks())
                .containsEntry("QUORUM_APPROVAL", "approval-quorum");
        assertThat(spec.protocolPlaybookContents()).isNull();
    }

    @Test
    void protocolPlaybookContentsDefensiveCopy() {
        var contents = new java.util.HashMap<String, String>();
        contents.put("QUORUM_APPROVAL", "yaml-content");
        var spec = new ChannelNodeSpec(
                "gate", null, ChannelSemantic.APPEND, null, null, null, null,
                null, null, null, null, null, null, null,
                List.of("QUORUM_APPROVAL"),
                Map.of("QUORUM_APPROVAL", "approval-quorum"),
                contents,
                List.of("coordinator"), Map.of());
        assertThatThrownBy(() -> spec.protocolPlaybookContents().put("X", "Y"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void protocolPlaybooksDefensiveCopy() {
        var playbooks = new java.util.HashMap<String, String>();
        playbooks.put("NEGOTIATION", "my-playbook");
        var spec = new ChannelNodeSpec(
                "gate", null, ChannelSemantic.APPEND, null, null, null, null,
                null, null, null, null, null, null, null,
                List.of("NEGOTIATION"),
                playbooks,
                null,
                null, null);
        assertThatThrownBy(() -> spec.protocolPlaybooks().put("X", "Y"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void nullProtocolPlaybooksAllowed() {
        var spec = new ChannelNodeSpec(
                "gate", null, ChannelSemantic.APPEND, null, null, null, null,
                null, null, null, null, null, null, null,
                null,
                null,
                null,
                null, null);
        assertThat(spec.protocolPlaybooks()).isNull();
        assertThat(spec.protocolPlaybookContents()).isNull();
    }

    @Test
    void mixedProtocols_someWithPlaybooksSomeWithout() {
        var spec = new ChannelNodeSpec(
                "gate", null, ChannelSemantic.APPEND, null, null, null, null,
                null, null, null, null, null, null, null,
                List.of("NEGOTIATION", "QUORUM_APPROVAL"),
                Map.of("QUORUM_APPROVAL", "approval-quorum"),
                null,
                List.of("coordinator", "reviewer-1"), Map.of());
        assertThat(spec.protocols()).containsExactly("NEGOTIATION", "QUORUM_APPROVAL");
        assertThat(spec.protocolPlaybooks()).containsOnlyKeys("QUORUM_APPROVAL");
    }
}
