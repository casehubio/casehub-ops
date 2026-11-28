package io.casehub.ops.topology.compilation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.casehub.desiredstate.annotations.runtime.DependencyDescriptor;
import io.casehub.desiredstate.annotations.runtime.GraphDescriptor;
import io.casehub.desiredstate.annotations.runtime.NodeDescriptor;
import io.casehub.desiredstate.api.CompilationResult;
import io.casehub.desiredstate.api.DesiredNode;
import io.casehub.desiredstate.api.DesiredStateGraph;
import io.casehub.desiredstate.api.GoalCompiler;
import io.casehub.desiredstate.api.NodeTypeId;
import io.casehub.desiredstate.runtime.DefaultDesiredStateGraphFactory;
import io.casehub.desiredstate.yaml.YamlGraphRecorder;
import io.casehub.desiredstate.yaml.model.YamlGraph;
import io.casehub.desiredstate.yaml.model.YamlNode;
import io.casehub.ops.api.deployment.CaseHubApplicationSpec;
import io.casehub.ops.api.deployment.DeployConfig;
import io.casehub.ops.api.deployment.DeployResult;
import io.casehub.ops.api.deployment.DeploymentApplicationNodeSpec;
import io.casehub.ops.api.deployment.DeploymentNodeSpec;
import io.casehub.ops.api.infra.InfraNodeSpec;
import io.casehub.ops.claudony.ClaudonyDeploymentTarget;
import io.casehub.ops.claudony.HttpClaudonyFleetClient;
import io.casehub.yaml.core.module.YamlModule;
import io.casehub.yaml.core.module.YamlModuleFile;
import io.casehub.yaml.jackson.YamlMappers;

import io.casehub.ops.api.deployment.ChannelNodeSpec;
import io.casehub.ops.service.topology.PlaybookContentResolver;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

public abstract class TopologyTestBase {

    private static final ObjectMapper                    YAML_MAPPER = YamlMappers.createWithCoreModule();
    private static final DefaultDesiredStateGraphFactory FACTORY     = new DefaultDesiredStateGraphFactory();
    public static final  Map<String, String>             DEPLOYMENT_REGISTRY =
            buildTypeRegistryFrom(InfraNodeSpec.class, DeploymentNodeSpec.class);

    public static CaseHubApplicationSpec extractAppSpec(DesiredNode node) {
        if (node.spec() instanceof DeploymentApplicationNodeSpec dns) {
            return dns.spec();
        }
        return (CaseHubApplicationSpec) node.spec();
    }

    public static ClaudonyDeploymentTarget createClaudonyTarget(String url) {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        HttpClaudonyFleetClient client = new HttpClaudonyFleetClient(url, mapper);
        return new ClaudonyDeploymentTarget(client);
    }

    public static void deployAllNodes(DesiredStateGraph graph,
                                      ClaudonyDeploymentTarget target) throws IOException {
        for (DesiredNode node : graph.nodes().values()) {
            CaseHubApplicationSpec appSpec = extractAppSpec(node);
            DeployResult result = target.deploy(
                    appSpec.image(),
                    new DeployConfig(appSpec.applicationId(), appSpec.replicas(),
                                     appSpec.config(), Map.of()));
            assertThat(result)
                    .as("Deploy %s", appSpec.applicationId())
                    .isInstanceOf(DeployResult.Success.class);
        }
    }


    public static Map<String, String> buildTypeRegistry() {
        return buildTypeRegistryFrom(InfraNodeSpec.class);
    }

    public static Map<String, String> buildTypeRegistryFrom(Class<?>... sealedInterfaces) {
        Map<String, String> registry = new HashMap<>();
        for (Class<?> sealedIface : sealedInterfaces) {
            if (sealedIface.isSealed()) {
                for (Class<?> permit : sealedIface.getPermittedSubclasses()) {
                    NodeTypeId ann = permit.getAnnotation(NodeTypeId.class);
                    if (ann != null) {
                        registry.put(ann.value(), permit.getName());
                    }
                }
            }
        }
        return registry;
    }


    @SuppressWarnings("unchecked")
    public static GoalCompiler<Void> compileExemplar(String resourcePath) throws IOException {
        return compileExemplar(resourcePath, buildTypeRegistry());
    }

    @SuppressWarnings("unchecked")
    public static GoalCompiler<Void> compileExemplar(String resourcePath,
                                                     Map<String, String> typeRegistry) throws IOException {
        YamlGraph               yamlGraph = parseYaml(resourcePath);
        Map<String, YamlModule> modules   = discoverModules();

        List<io.casehub.desiredstate.annotations.runtime.ResolvedInvariant> invariants = new ArrayList<>();
        for (var inv : yamlGraph.invariants().entrySet()) {
            invariants.add(io.casehub.desiredstate.yaml.YamlInvariantConverter
                                   .toDeclarativeInvariant(inv.getKey(), inv.getValue()));
        }

        YamlGraphRecorder recorder = new YamlGraphRecorder();

        if (yamlGraph.lifecycle() != null) {
            return recorder.createYamlLifecycleGoalCompiler(
                    yamlGraph, typeRegistry,
                    yamlGraph.variables() != null ? yamlGraph.variables() : Map.of(),
                    invariants).getValue();
        }

        GraphDescriptor descriptor = toGraphDescriptor(yamlGraph, typeRegistry);
        return recorder.createYamlGoalCompiler(
                descriptor, typeRegistry,
                yamlGraph.variables() != null ? yamlGraph.variables() : Map.of(),
                invariants, yamlGraph, modules).getValue();
    }


    public static DesiredStateGraph compileSingleGraph(String resourcePath) throws IOException {
        GoalCompiler<Void> compiler = compileExemplar(resourcePath);
        CompilationResult  result   = compiler.compile(null, FACTORY);
        assertThat(result).isInstanceOf(CompilationResult.SingleGraph.class);
        return ((CompilationResult.SingleGraph) result).graph();
    }

    public static DesiredStateGraph compileSingleGraph(String resourcePath,
                                                       Map<String, String> typeRegistry) throws IOException {
        GoalCompiler<Void> compiler = compileExemplar(resourcePath, typeRegistry);
        CompilationResult  result   = compiler.compile(null, FACTORY);
        assertThat(result).isInstanceOf(CompilationResult.SingleGraph.class);
        return ((CompilationResult.SingleGraph) result).graph();
    }


    public static DesiredStateGraph compileAndResolvePlaybooks(String yamlResourcePath,
                                                                  Map<String, String> typeRegistry) throws IOException {
        DesiredStateGraph graph = compileSingleGraph(yamlResourcePath, typeRegistry);
        try {
            var yamlUrl = TopologyTestBase.class.getClassLoader().getResource(yamlResourcePath);
            assertThat(yamlUrl).as("resource must exist: " + yamlResourcePath).isNotNull();
            Path topologyDir = Path.of(yamlUrl.toURI()).getParent();
            var resolver = new PlaybookContentResolver();
            var allNodes = new ArrayList<DesiredNode>();
            for (var node : graph.nodes().values()) {
                if (node.spec() instanceof ChannelNodeSpec channelSpec
                        && channelSpec.protocolPlaybooks() != null
                        && !channelSpec.protocolPlaybooks().isEmpty()) {
                    var contents = resolver.resolve(channelSpec.protocolPlaybooks(), topologyDir);
                    var enriched = channelSpec.withProtocolPlaybookContents(contents);
                    allNodes.add(new DesiredNode(node.id(), enriched, node.humanGating(),
                            node.hooks(), node.targetStatus()));
                } else {
                    allNodes.add(node);
                }
            }
            return FACTORY.of(allNodes, List.copyOf(graph.dependencies()));
        } catch (URISyntaxException e) {
            throw new IOException("Failed to resolve topology directory", e);
        }
    }

    public static CompilationResult.Lifecycle compileLifecycle(String resourcePath) throws IOException {
        GoalCompiler<Void> compiler = compileExemplar(resourcePath);
        CompilationResult  result   = compiler.compile(null, FACTORY);
        assertThat(result).isInstanceOf(CompilationResult.Lifecycle.class);
        return (CompilationResult.Lifecycle) result;
    }

    private static YamlGraph parseYaml(String resourcePath) throws IOException {
        try (InputStream is = TopologyTestBase.class.getClassLoader().getResourceAsStream(resourcePath)) {
            assertThat(is).as("YAML file must be on classpath: " + resourcePath).isNotNull();
            return YAML_MAPPER.readValue(is, YamlGraph.class);
        }
    }

    private static Map<String, YamlModule> discoverModules() throws IOException {
        Map<String, YamlModule> modules     = new HashMap<>();
        String[]                moduleNames = {"load-balancer", "ha-multi-az", "service-mesh", "multi-region"};
        for (String name : moduleNames) {
            String path = "META-INF/desiredstate/modules/" + name + ".yaml";
            try (InputStream is = TopologyTestBase.class.getClassLoader().getResourceAsStream(path)) {
                if (is != null) {
                    YamlModuleFile moduleFile = YAML_MAPPER.readValue(is, YamlModuleFile.class);
                    modules.put(moduleFile.toModule().name(), moduleFile.toModule());
                }
            } catch (IOException e) {
                // Module deserialization may fail if API has changed — skip
            }
        }
        return modules;
    }

    private static GraphDescriptor toGraphDescriptor(YamlGraph yamlGraph, Map<String, String> typeRegistry) {
        List<NodeDescriptor>       nodes = new ArrayList<>();
        List<DependencyDescriptor> deps  = new ArrayList<>();
        for (Map.Entry<String, YamlNode> entry : yamlGraph.nodes().entrySet()) {
            String   nodeId        = entry.getKey();
            YamlNode yamlNode      = entry.getValue();
            String   specClassName = typeRegistry.get(yamlNode.type());
            nodes.add(new NodeDescriptor.InlineNode(nodeId, specClassName,
                                                    yamlNode.spec() != null ? yamlNode.spec() : Map.of(),
                                                    yamlNode.humanGating()));
            for (String dep : yamlNode.dependencyNodeIds()) {
                deps.add(new DependencyDescriptor(nodeId, dep));
            }
        }
        return new GraphDescriptor(
                yamlGraph.desiredState().namespace(),
                yamlGraph.desiredState().name(),
                null, null, nodes, deps,
                List.of(), null, List.of(), List.of());
    }
}
