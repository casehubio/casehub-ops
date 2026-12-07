package io.casehub.ops.testing.dimension;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.HttpURLConnection;
import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;

public class PlaybookApprovalDimension extends GovernedChannelDimension {

    public PlaybookApprovalDimension() {
        super("approval-gate", "QUORUM_APPROVAL",
                new String[]{"coordinator", "reviewer-1", "reviewer-2", "reviewer-3"},
                new String[][]{{"approval.quorum", "3"}, {"approval.deadline", "PT4H"}});
    }

    @Override
    public String name() { return "playbook-approval"; }

    @Override
    public void execute(ServiceUrls urls, DimensionState state) throws Exception {
        super.execute(urls, state);

        String serviceUrl = state.getString(DeployDimension.SERVICE_URL);
        String channelId  = state.getString("governed_channel_id");

        HttpURLConnection conn = (HttpURLConnection)
                                         URI.create(serviceUrl + "/api/channels/" + channelId
                                                    + "/protocol-definitions/QUORUM_APPROVAL")
                                            .toURL().openConnection();
        conn.setRequestProperty("X-Tenancy-ID", "e2e-test");
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(5000);
        try {
            assertThat(conn.getResponseCode())
                    .as("Protocol definition GET for QUORUM_APPROVAL")
                    .isEqualTo(200);
            String   body = new String(conn.getInputStream().readAllBytes());
            JsonNode def  = new ObjectMapper().readTree(body);
            assertThat(def.path("yamlContent").asText())
                    .as("Playbook YAML content transported")
                    .contains("dispatch-events");
        } finally {
            conn.disconnect();
        }
    }

}
