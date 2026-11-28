# Design Decisions — #202 Playbook Protocol Topology

## D1: Playbook file location — colocated by convention

**Choice:** `protocol-playbook: approval-quorum` resolves to `approval-quorum.playbook.yaml` in the same topology directory. Compiler filter extends from exact-match `playbook.yaml` to pattern-match `*.playbook.yaml`.
**Alternatives:**
- Registry-based — resolve from a central playbook catalog. More flexible but adds indirection and classpath resolution.
- Inline in data: section — embed playbook steps in the topology YAML. No file resolution but couples authoring.
**Rationale:** Playbook travels with its topology. The existing filename exclusion pattern (`playbook.yaml`, `topology-metadata.yaml`) already treats colocated non-graph files as expected. No resolution infrastructure needed.
**Trade-offs:** Playbooks can't be shared across topologies without copying. Acceptable — shared playbooks belong in the platform catalog; topology-specific governance patterns belong with their topology.
**Sources:** `TopologyCompilerService.java:97` (existing exclusion), `DefinitionPayloadLoader` (precedent for file embedding)
**Exploration:** quick
**Status:** captured

## D2: Integration depth — YAML + compilation + lifecycle wiring

**Choice:** Add `protocolPlaybook` to `ChannelNodeSpec`, resolve and embed the playbook file at compilation, implement `PlaybookProtocolLifecycleHandler` (qhorus SPI) that registers the playbook with the platform evaluator on channel init. Test that the lifecycle fires. The platform evaluator being a stub is fine — the wiring is the value.
**Alternatives:**
- YAML + compilation only — smaller scope but doesn't prove the integration works end-to-end.
- Full stack including evaluator implementation — cross-repo, significantly larger scope.
**Rationale:** The lifecycle wiring is where the value is — it proves the topology-to-runtime path works. The evaluator being a stub means the platform can fill in the runtime independently without touching ops.
**Trade-offs:** Depends on qhorus `ProtocolLifecycleHandler` SPI staying stable. Acceptable — the SPI is production-ready (qhorus#497 is closed).
**Sources:** `ProtocolLifecycleHandler` SPI (qhorus), `PlaybookProtocolEvaluator` stub (platform), `ChannelProvisionHandler` (ops)
**Exploration:** quick
**Status:** captured

## D3: Tutorial level — new Level 16

**Choice:** New Level 16 (playbook-backed approval gate), distinct from Level 15 (built-in NEGOTIATION protocol). Shows the progression: Level 15 teaches built-in protocols, Level 16 teaches custom playbook-backed protocols.
**Alternatives:**
- Extend Level 15 — adds a second channel with playbook protocol alongside NEGOTIATION. Shows contrast but overloads Level 15's scope.
**Rationale:** Each level teaches one concept. Level 15's concept is "channels have protocols with configuration." Level 16's concept is "you can define the protocol as a playbook."
**Trade-offs:** One more level in the ladder. Acceptable — the ladder is designed to grow.
**Sources:** Level 15 topology YAML, topology ladder progression
**Exploration:** quick
**Status:** captured

## D4: Playbook content handling — read and embed at compilation

**Choice:** Compiler reads `<name>.playbook.yaml` from the topology directory, stores raw YAML content on `ChannelNodeSpec` as `protocolPlaybookContent`. The embedded content travels inside the `DesiredStateGraph`. No file access needed at runtime.
**Alternatives:**
- Reference only — compiler validates file exists, lifecycle handler reads at runtime. Requires file access at runtime, not just compile time.
- Compile to IR — compiler runs the playbook compiler on the content. Couples the topology compiler to the playbook compiler.
**Rationale:** Follows the `DefinitionPayloadLoader` / `CaseTypeNodeSpec.definitionPayload()` precedent — the compiler reads external files and embeds content in the spec. The lifecycle handler receives the content from the graph, not from the filesystem.
**Depends on:** D1 (file location)
**Sources:** `DefinitionPayloadLoader`, `CaseTypeNodeSpec.definitionPayload()`
**Exploration:** quick
**Status:** captured

## D5: Architectural framing — governed agent collaboration

**Choice:** Playbook-backed protocols are the governance layer for multi-agent deliberation. Channels provide shared conversational context; playbooks provide facilitation (turn-taking, convergence, deadlines, role assignment). This is the native expression of "how should this conversation go" for LLM agents.
**Alternatives:**
- Pure orchestrator model — an orchestrator calls agents in sequence and synthesises outputs. Simpler but agents never see each other's reasoning.
- Unstructured channel — agents self-organise on a channel with no governance. LLMs don't self-organise well yet.
**Rationale:** Multi-agent deliberation (design review, incident triage, compliance assessment) requires genuine interaction between agents, not just aggregation of independent opinions. Governance prevents degeneration into repetition or contradiction. The playbook primitives (barriers, signals, timeouts, structured output interpretation) map directly to meeting facilitation.
**Trade-offs:** Heavier than the orchestrator model for simple tasks. The topology ladder teaches both: earlier levels use orchestration (single agent + reconciliation); later levels introduce deliberation (multi-agent + governed channels).
**Exploration:** quick
**Status:** captured
