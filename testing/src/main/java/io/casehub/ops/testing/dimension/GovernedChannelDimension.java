package io.casehub.ops.testing.dimension;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.HttpURLConnection;
import java.net.URI;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

public class GovernedChannelDimension implements TestDimension {

    private final String channelName;
    private final String expectedProtocol;
    private final String[] expectedParticipants;
    private final String[][] expectedPolicyOverrides;

    public GovernedChannelDimension() {
        this("design-review", "NEGOTIATION",
                new String[]{"coordinator", "reviewer-1", "reviewer-2"},
                new String[][]{{"negotiation.acceptance", "majority"}, {"negotiation.max-rounds", "3"}});
    }

    public GovernedChannelDimension(String channelName, String expectedProtocol,
                                    String[] expectedParticipants,
                                    String[][] expectedPolicyOverrides) {
        this.channelName = channelName;
        this.expectedProtocol = expectedProtocol;
        this.expectedParticipants = expectedParticipants;
        this.expectedPolicyOverrides = expectedPolicyOverrides;
    }

    @Override
    public String name() { return "governed-channel"; }

    @Override
    public Set<String> requires() { return Set.of("deploy"); }

    @Override
    public void execute(ServiceUrls urls, DimensionState state) throws Exception {
        String serviceUrl = state.getString(DeployDimension.SERVICE_URL);
        ObjectMapper mapper = new ObjectMapper();

        HttpURLConnection list = (HttpURLConnection)
                URI.create(serviceUrl + "/api/channels").toURL().openConnection();
        list.setRequestProperty("X-Tenancy-ID", "e2e-test");
        list.setConnectTimeout(5000);
        list.setReadTimeout(5000);
        try {
            assertThat(list.getResponseCode()).as("List channels").isEqualTo(200);
            String body = new String(list.getInputStream().readAllBytes());
            JsonNode channels = mapper.readTree(body);

            JsonNode target = null;
            for (JsonNode ch : channels) {
                if (channelName.equals(ch.path("name").asText())) {
                    target = ch;
                    break;
                }
            }
            assertThat(target).as("Channel '%s' exists", channelName).isNotNull();

            if (expectedProtocol != null) {
                JsonNode protocols = target.path("protocols");
                assertThat(protocols.isArray()).as("protocols is array").isTrue();
                boolean found = false;
                for (JsonNode p : protocols) {
                    if (expectedProtocol.equals(p.asText())) {
                        found = true;
                        break;
                    }
                }
                assertThat(found).as("Protocol '%s' present", expectedProtocol).isTrue();
            }

            if (expectedParticipants != null && expectedParticipants.length > 0) {
                JsonNode participants = target.path("protocolParticipants");
                assertThat(participants.isArray()).as("protocolParticipants is array").isTrue();
                for (String participant : expectedParticipants) {
                    boolean found = false;
                    for (JsonNode p : participants) {
                        if (participant.equals(p.asText())) {
                            found = true;
                            break;
                        }
                    }
                    assertThat(found).as("Participant '%s' present", participant).isTrue();
                }
            }

            if (expectedPolicyOverrides != null) {
                JsonNode overrides = target.path("policyOverrides");
                for (String[] kv : expectedPolicyOverrides) {
                    assertThat(overrides.path(kv[0]).asText())
                            .as("Policy override '%s'", kv[0])
                            .isEqualTo(kv[1]);
                }
            }

            state.put("governed_channel_id", target.path("id").asText());
        } finally {
            list.disconnect();
        }
    }
}
