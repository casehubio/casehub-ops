package io.casehub.ops.testing.dimension;

public class PlaybookApprovalDimension extends GovernedChannelDimension {

    public PlaybookApprovalDimension() {
        super("approval-gate", "QUORUM_APPROVAL",
                new String[]{"coordinator", "reviewer-1", "reviewer-2", "reviewer-3"},
                new String[][]{{"approval.quorum", "3"}, {"approval.deadline", "PT4H"}});
    }

    @Override
    public String name() { return "playbook-approval"; }
}
