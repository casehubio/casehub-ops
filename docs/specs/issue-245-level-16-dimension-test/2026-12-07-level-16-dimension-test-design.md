# Level 16 Dimension Test — Playbook Content Transport Verification

**Issue:** casehubio/casehub-ops#245
**Date:** 2026-12-07
**Scale:** S / **Complexity:** Low

## Problem

`Level16DimensionTest` exists structurally with `PlaybookApprovalDimension`
wired in, but the playbook-specific aspect — verifying that playbook YAML
content survives transport to the provisioned channel — is not exercised.
`GovernedChannelDimension.execute()` checks protocols, participants, and
policy overrides, but never checks playbook content.

This was gated on qhorus#528 (playbook-executor-backed ChannelProtocol
bridge), which is now closed. The qhorus REST API exposes protocol
definitions at `GET /api/channels/{channelId}/protocol-definitions/{protocolName}`,
returning a `ProtocolDefinition` with `yamlContent`.

## Design

Override `execute()` in `PlaybookApprovalDimension` to verify playbook
content transport after provisioning:

1. Call `super.execute()` — existing channel/protocol/participant/policy checks
2. Read `governed_channel_id` from `DimensionState` (set by `GovernedChannelDimension`)
3. Hit `GET {serviceUrl}/api/channels/{channelId}/protocol-definitions/QUORUM_APPROVAL`
4. Assert 200 response
5. Parse JSON response and assert `yamlContent` contains `"dispatch-events"`
   (the same content marker the compilation test at
   `DeploymentCompilationTest:797` uses)

### What changes

**`PlaybookApprovalDimension.java`** — override `execute()` with
super call + protocol-definitions endpoint verification.

### What doesn't change

- `GovernedChannelDimension` — stays generic, no playbook awareness
- `Level16DimensionTest` — already has the right structure, no changes needed
- `Level15DimensionTest` — uses `GovernedChannelDimension` directly, unaffected

## References

- `testing/src/main/java/io/casehub/ops/testing/dimension/PlaybookApprovalDimension.java` — the class to modify
- `testing/src/main/java/io/casehub/ops/testing/dimension/GovernedChannelDimension.java:101` — sets `governed_channel_id` in state
- `qhorus/playbook-bridge/src/main/java/io/casehub/qhorus/playbook/bridge/ProtocolDefinitionResource.java` — the REST endpoint to verify against
- `topology-tests/src/test/java/io/casehub/ops/topology/compilation/DeploymentCompilationTest.java:797` — compilation test using same content marker
- casehubio/qhorus#528 — the transport wiring that enables this verification
