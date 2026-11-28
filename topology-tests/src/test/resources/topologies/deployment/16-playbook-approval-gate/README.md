# Level 16: Playbook Approval Gate

**Methodology step:** GOVERN — Custom Governance Patterns
**Prerequisites:** Level 15
**Use case companion:** —

## When to use this pattern

The governance pattern you need can't be expressed with a built-in protocol. A quorum-based approval gate requires temporal coordination (deadlines), durable state (accumulating votes that survive restarts), and structured output interpretation (classifying messages as approvals or rejections). A playbook defines these as composable steps.

## Walkthrough

1. Deploy platform, coordinator, and three reviewer agents via claudony
2. Create an `approval-gate` channel with `protocols: [QUORUM_APPROVAL]`
3. Bind the protocol to a playbook: `protocolPlaybooks: {QUORUM_APPROVAL: approval-quorum}`
4. The compiler resolves `approval-quorum.playbook.yaml` from the topology directory, validates it with `PlaybookCompiler`, and embeds the content in `protocolPlaybookContents`
5. `policyOverrides` configure the gate: `approval.quorum: "3"` (3 of 4 participants must approve) and `approval.deadline: PT4H` (4-hour window)
6. The playbook matches incoming messages by type (APPROVAL, REJECTION) and emits advisories on rejection

## What Level 16 adds over Level 15

| Level 15 | Level 16 |
|----------|----------|
| Built-in NEGOTIATION protocol | Custom QUORUM_APPROVAL via playbook |
| Protocol logic in platform code | Protocol logic in colocated YAML |
| Fixed acceptance criteria | Configurable quorum + deadline |
| 3 participants | 4 participants (3-of-4 quorum) |

## Verify after deployment

1. All 5 application nodes deploy with `casehubio/casehub-runtime:latest`
2. Channel provisions with QUORUM_APPROVAL protocol and 4 participants
3. `protocolPlaybooks` contains the binding: `QUORUM_APPROVAL → approval-quorum`
4. After playbook resolution, `protocolPlaybookContents` contains the embedded YAML with `dispatch-events`
5. Policy overrides propagate: quorum of 3, 4-hour deadline

## Common failure modes

- Playbook file not found → filename must be `<name>.playbook.yaml` in the same directory as the topology YAML
- Playbook compilation fails → check playbook format: `playbook: "1.0"`, `schema: protocol`, bare-list steps after `---`
- `protocolPlaybooks` key not in protocols → every key must appear in the `protocols` list
