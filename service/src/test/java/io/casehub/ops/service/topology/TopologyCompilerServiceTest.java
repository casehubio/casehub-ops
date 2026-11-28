package io.casehub.ops.service.topology;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TopologyCompilerServiceTest {

    @Test
    void listTopologiesFromPath_findsSubdirectories(@TempDir Path tempDir) throws IOException {
        Path topoDir = tempDir.resolve("topologies");
        Files.createDirectories(topoDir.resolve("alpha"));
        Files.createDirectories(topoDir.resolve("beta"));
        Files.writeString(topoDir.resolve("alpha").resolve("topology.yaml"), "nodes: {}");
        Files.writeString(topoDir.resolve("beta").resolve("topology.yaml"), "nodes: {}");

        var service = new TopologyCompilerService();
        List<TopologyDescriptor> topologies = service.listTopologiesFromPath(topoDir.toString());

        assertThat(topologies).hasSize(2);
        assertThat(topologies).extracting(TopologyDescriptor::name)
                .containsExactlyInAnyOrder("alpha", "beta");
        assertThat(topologies).allMatch(t -> "filesystem".equals(t.source()));
    }

    @Test
    void listTopologiesFromPath_emptyDirectory_returnsEmpty(@TempDir Path tempDir) throws IOException {
        Path topoDir = tempDir.resolve("topologies");
        Files.createDirectories(topoDir);

        var service = new TopologyCompilerService();
        List<TopologyDescriptor> topologies = service.listTopologiesFromPath(topoDir.toString());

        assertThat(topologies).isEmpty();
    }

    @Test
    void listTopologiesFromPath_nonExistentDirectory_returnsEmpty() {
        var service = new TopologyCompilerService();
        List<TopologyDescriptor> topologies = service.listTopologiesFromPath("/nonexistent/path");

        assertThat(topologies).isEmpty();
    }

    @Test
    void listTopologiesFromPath_ignoresNonDirectoryEntries(@TempDir Path tempDir) throws IOException {
        Path topoDir = tempDir.resolve("topologies");
        Files.createDirectories(topoDir.resolve("real-topo"));
        Files.writeString(topoDir.resolve("README.md"), "not a topology");

        var service = new TopologyCompilerService();
        List<TopologyDescriptor> topologies = service.listTopologiesFromPath(topoDir.toString());

        assertThat(topologies).hasSize(1);
        assertThat(topologies.get(0).name()).isEqualTo("real-topo");
    }

    @Test
    void selectTopologyFiles_includesDesiredStateFiles(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("topology.yaml"),
                "desiredState:\n  namespace: test\n  name: test\nnodes: {}\n");
        Files.writeString(tempDir.resolve("topology-metadata.yaml"),
                "description: test\nlevel: 1\n");
        Files.writeString(tempDir.resolve("playbook.yaml"),
                "- step: provision\n");
        Files.writeString(tempDir.resolve("approval.playbook.yaml"),
                "playbook: \"1.0\"\nschema: protocol\n---\n- log: test\n");
        Files.writeString(tempDir.resolve("README.md"),
                "# Not a yaml file\n");

        List<Path> selected = TopologyCompilerService.selectTopologyFiles(tempDir);
        assertThat(selected).hasSize(1);
        assertThat(selected.get(0).getFileName().toString()).isEqualTo("topology.yaml");
    }

    @Test
    void selectTopologyFiles_includesMultipleTopologyFiles(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("deployment.yaml"),
                "desiredState:\n  namespace: test\n  name: deploy\nnodes: {}\n");
        Files.writeString(tempDir.resolve("adaptations.yaml"),
                "desiredState:\n  namespace: test\n  name: adapt\nlifecycle:\n  events: []\n");

        List<Path> selected = TopologyCompilerService.selectTopologyFiles(tempDir);
        assertThat(selected).hasSize(2);
    }

    @Test
    void selectTopologyFiles_emptyDirectory(@TempDir Path tempDir) throws IOException {
        List<Path> selected = TopologyCompilerService.selectTopologyFiles(tempDir);
        assertThat(selected).isEmpty();
    }

    @Test
    void selectTopologyFiles_yamlWithoutDesiredStateSkipped(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("good.yaml"),
                "desiredState:\n  namespace: test\n  name: good\nnodes: {}\n");
        Files.writeString(tempDir.resolve("other.yaml"),
                "description: not a topology\nlevel: 1\n");

        List<Path> selected = TopologyCompilerService.selectTopologyFiles(tempDir);
        assertThat(selected).hasSize(1);
        assertThat(selected.get(0).getFileName().toString()).isEqualTo("good.yaml");
    }

    @Test
    void selectTopologyFiles_listRootYamlSkipped(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("good.yaml"),
                "desiredState:\n  namespace: test\n  name: good\nnodes: {}\n");
        Files.writeString(tempDir.resolve("steps.yaml"),
                "- step: provision\n- step: configure\n");

        List<Path> selected = TopologyCompilerService.selectTopologyFiles(tempDir);
        assertThat(selected).hasSize(1);
        assertThat(selected.get(0).getFileName().toString()).isEqualTo("good.yaml");
    }
}
