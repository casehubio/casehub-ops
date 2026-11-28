# Level 15: Governed Interaction

**Methodology step:** GOVERN — Negotiation Patterns
**Prerequisites:** Level 01
**Use case companion:** —

## When to use this pattern

Multiple agents need to deliberate and reach consensus — design reviews, incident triage, compliance assessments. Without governance, LLM agents on a shared channel repeat each other, contradict without resolution, or defer indefinitely. A protocol enforces turn-taking, acceptance criteria, and termination.

## Walkthrough

1. Deploy platform, coordinator, and two reviewer agents via claudony
2. Create a `design-review` channel with `protocols: [NEGOTIATION]`
3. Coordinator depends on platform; both reviewers depend on coordinator — this ensures the facilitator is ready before reviewers join
4. Channel depends on all three agents — it provisions only after all participants are deployed
5. `protocolParticipants` declares which agents participate in the protocol
6. `policyOverrides` configures the protocol: `negotiation.acceptance: majority` and `negotiation.max-rounds: "3"`

## Verify after deployment

1. All 4 application nodes deploy with `casehubio/casehub-runtime:latest`
2. Channel provisions with NEGOTIATION protocol and 3 participants
3. Policy overrides propagate: majority acceptance, 3-round limit
4. Dependency ordering: platform → coordinator → reviewers → channel

## Common failure modes

- Channel created before agents → check `dependsOn` edges include all participants
- Protocol not recognised → verify the protocol name matches a registered `ChannelProtocol` implementation
- Policy overrides ignored → keys must match the protocol's expected configuration namespace
