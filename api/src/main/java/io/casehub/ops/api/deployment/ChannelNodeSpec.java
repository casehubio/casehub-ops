package io.casehub.ops.api.deployment;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.casehub.desiredstate.api.NodeType;
import io.casehub.desiredstate.api.NodeTypeId;
import io.casehub.qhorus.api.channel.ChannelSemantic;
import io.casehub.qhorus.api.message.MessageType;

import java.util.List;
import java.util.Map;
import java.util.Set;

@JsonIgnoreProperties(ignoreUnknown = true)
@NodeTypeId("channel")
public record ChannelNodeSpec(
        String name,
        String description,
        ChannelSemantic semantic,
        Set<MessageType> allowedTypes,
        Set<MessageType> deniedTypes,
        String allowedWriters,
        String adminInstances,
        String barrierContributors,
        Integer rateLimitPerChannel,
        Integer rateLimitPerInstance,
        String inboundConnectorId,
        String externalKey,
        String outboundConnectorId,
        String outboundDestination,
        List<String> protocols,
        @JsonAlias("protocol-playbooks") Map<String, String> protocolPlaybooks,
        @JsonAlias("protocol-playbook-contents") Map<String, String> protocolPlaybookContents,
        @JsonAlias("protocol-participants") List<String> protocolParticipants,
        @JsonAlias("policy-overrides") Map<String, String> policyOverrides
) implements DeploymentNodeSpec {

    public ChannelNodeSpec {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("channel name is required");
        }
        if (semantic == null) {
            throw new IllegalArgumentException("channel semantic is required");
        }
        allowedTypes = allowedTypes != null ? Set.copyOf(allowedTypes) : null;
        deniedTypes  = deniedTypes != null ? Set.copyOf(deniedTypes) : null;
        protocols    = protocols != null ? List.copyOf(protocols) : null;
        if (protocolPlaybooks != null) {
            var protocolSet = protocols != null ? Set.copyOf(protocols) : Set.<String>of();
            for (String key : protocolPlaybooks.keySet()) {
                if (!protocolSet.contains(key)) {
                    throw new IllegalArgumentException(
                            "protocolPlaybooks key '" + key + "' not in protocols");
                }
            }
            protocolPlaybooks = Map.copyOf(protocolPlaybooks);
        }
        protocolPlaybookContents = protocolPlaybookContents != null ? Map.copyOf(protocolPlaybookContents) : null;
        protocolParticipants     = protocolParticipants != null ? List.copyOf(protocolParticipants) : null;
        policyOverrides          = policyOverrides != null ? Map.copyOf(policyOverrides) : null;
    }

    public ChannelNodeSpec withProtocolPlaybookContents(Map<String, String> contents) {
        return new ChannelNodeSpec(name, description, semantic, allowedTypes, deniedTypes,
                                   allowedWriters, adminInstances, barrierContributors, rateLimitPerChannel,
                                   rateLimitPerInstance, inboundConnectorId, externalKey, outboundConnectorId,
                                   outboundDestination, protocols, protocolPlaybooks, contents,
                                   protocolParticipants, policyOverrides);
    }

    @Override
    public String nodeId() {
        return name;
    }

    @Override
    public NodeType nodeType() {
        return NodeType.of("channel");
    }
}
