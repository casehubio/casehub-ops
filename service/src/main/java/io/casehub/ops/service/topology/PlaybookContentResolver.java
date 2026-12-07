package io.casehub.ops.service.topology;

import io.casehub.platform.compiler.CompilationOutcome;
import io.casehub.platform.compiler.PlaybookCompiler;
import io.casehub.yaml.core.playbook.PlaybookDocument;
import io.casehub.yaml.step.statemachine.PlaybookParser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

public class PlaybookContentResolver {

    private final PlaybookCompiler compiler;

    public PlaybookContentResolver() {
        this.compiler = new PlaybookCompiler();
    }

    public PlaybookContentResolver(PlaybookCompiler compiler) {
        this.compiler = compiler;
    }

    public Map<String, String> resolve(Map<String, String> protocolPlaybooks, Path topologyDir) {
        if (protocolPlaybooks == null || protocolPlaybooks.isEmpty()) {
            return Map.of();
        }

        var result = new LinkedHashMap<String, String>();
        for (var entry : protocolPlaybooks.entrySet()) {
            String protocolName = entry.getKey();
            String playbookName = entry.getValue();
            if (playbookName.indexOf('/') >= 0 || playbookName.indexOf('\\') >= 0) {
                throw new IllegalArgumentException(
                        "Playbook name '" + playbookName + "' contains a path separator");
            }
            String fileName = playbookName + ".playbook.yaml";
            Path playbookPath = topologyDir.resolve(fileName);

            if (!Files.exists(playbookPath)) {
                throw new IllegalArgumentException(
                        "Playbook file not found: " + fileName + " in " + topologyDir);
            }

            String content;
            try {
                content = Files.readString(playbookPath);
            } catch (IOException e) {
                throw new IllegalStateException("Failed to read " + fileName, e);
            }

            validate(fileName, content);
            result.put(protocolName, content);
        }
        return Map.copyOf(result);
    }

    public static java.util.List<io.casehub.desiredstate.api.DesiredNode> resolveAndEnrich(
            java.util.List<io.casehub.desiredstate.api.DesiredNode> nodes, Path topologyDir) {
        var resolver = new PlaybookContentResolver();
        var result   = new java.util.ArrayList<io.casehub.desiredstate.api.DesiredNode>(nodes.size());
        for (var node : nodes) {
            if (node.spec() instanceof io.casehub.ops.api.deployment.ChannelNodeSpec channelSpec
                && channelSpec.protocolPlaybooks() != null
                && !channelSpec.protocolPlaybooks().isEmpty()) {
                var contents = resolver.resolve(channelSpec.protocolPlaybooks(), topologyDir);
                var enriched = channelSpec.withProtocolPlaybookContents(contents);
                result.add(new io.casehub.desiredstate.api.DesiredNode(
                        node.id(), enriched, node.humanGating(), node.hooks(), node.targetStatus()));
            } else {
                result.add(node);
            }
        }
        return result;
    }


    private void validate(String fileName, String content) {
        PlaybookDocument doc;
        try {
            doc = PlaybookParser.parse(content);
        } catch (Exception e) {
            throw new IllegalArgumentException(
                    "Invalid playbook " + fileName + ": " + e.getMessage(), e);
        }

        CompilationOutcome outcome = compiler.compile(doc);
        if (outcome instanceof CompilationOutcome.Failure failure) {
            throw new IllegalArgumentException(
                    "Playbook compilation failed for " + fileName + ": " + failure.diagnostics());
        }
    }
}
