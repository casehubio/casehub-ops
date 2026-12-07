package io.casehub.ops.topology.integration;

import io.casehub.platform.agent.AgentInvocationResult;
import io.casehub.platform.agent.AgentProvider;
import io.casehub.platform.agent.router.RoutingAgentProvider;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("integration-live")
class HelloWorldLlmTest {

    private final AgentProvider provider =
            RoutingAgentProvider.discover(Path.of(System.getProperty("user.home")));

    @Test
    void manifestRouting_respondsToHello() {
        AgentInvocationResult result = provider.invokeBlocking(
                "You are a helpful assistant.",
                "Say hello and nothing else.",
                Duration.ofSeconds(90));

        assertThat(result.text()).isNotEmpty();

        String backendKey = result.backendKey();
        if (backendKey != null) {
            System.out.printf("  route: %s/%s%n", backendKey, result.instanceId());
            if (!"simulation".equals(backendKey)) {
                assertThat(result.text().toLowerCase()).contains("hello");
            }
        }
    }
}
