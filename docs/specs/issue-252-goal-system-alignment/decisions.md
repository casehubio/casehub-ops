# Decisions — Goal System Alignment (#252)

## D1: Migration scope — replace or wrap

**Choice:** Replace all GoalCompilers with YAML goal definitions. Full port, no wrappers, adapters, or bridges. Delete old GoalCompiler implementations entirely.
**Alternatives:**
- Test levels only — keep GoalCompilers in production, exercise goal system in tests only. Lower risk but production never uses the new system.
- Hybrid — migrate deployment first as proof-of-concept, other domains later. Safer but creates intermediate state with two compilation paths.
**Rationale:** The goal system is proven in infra's tests. All GoalCompilers follow the identical pattern (iterate entries, build DesiredNode + Dependency, return CompilationResult.single). No structural reason it wouldn't work for all domains. A clean break avoids maintaining two parallel systems.
**Trade-offs:** Higher blast radius — all domains change at once. Mitigated by structural uniformity across GoalCompilers.
**Sources:** InfraGoalDefinitionTest (proves YAML → planner → compilation path), all 5 GoalCompiler implementations (identical pattern)
**Exploration:** quick
**Status:** captured

## D2: Migration ordering — incremental or big bang

**Choice:** Big bang — migrate all domains and add all test levels in one pass.
**Alternatives:**
- Domain-first then test levels — migrate GoalCompilers first, add test levels after. Prerequisite ordering is cleaner but slower.
- Capability-driven interleaved — each capability as a vertical slice (domain migration + test level). Self-contained but constant context-switching.
**Rationale:** User preference to fail fast and fix the goal system where it doesn't fit, rather than protect against breakage. All GoalCompilers are structurally identical. The goal system is the stress test target — push all domains through it at once.
**Trade-offs:** If a domain's compilation pattern doesn't fit YAML goals, all domains are blocked until the goal system is fixed. Accepted — fixing the goal system is the point.
**Sources:** User direction: "fail fast, have to fix goals"
**Exploration:** quick
**Status:** captured

## D3: Test level structure — new phase or weave into existing

**Choice:** New fourth phase "GOAL" with levels 17-21. Clean separation: existing levels prove domain behavior, new levels prove planning intelligence.
**Alternatives:**
- Weave into existing phases — each capability lands where it naturally fits (drift near L05, gating near L15). More organic but the goal system story is fragmented.
- Replace existing levels — rewrite L05, L15 etc. to use goal capabilities. Keeps level count down but loses the existing test coverage narrative.
**Rationale:** The goal system capabilities are cross-cutting — they're about HOW the platform plans, not WHAT it deploys. A dedicated phase makes the planning capabilities visible as a coherent story.
**Trade-offs:** Level count grows from 16 to 21. Total test count manageable since each new level is focused.
**Sources:** Existing level progression: Deploy (01-10) → Operate (05-14) → Govern (15-16)
**Exploration:** quick
**Status:** captured

## D4: Domain-to-capability pairing for test levels

**Choice:** Each test level pairs a capability with the ops domain where it solves a real problem:
- L17 Capability-based resolution → Deployment (declare needs, planner resolves providers)
- L18 GOAP+ cost optimization → Container (A* finds cheapest provisioning path)
- L19 Human gating as annotation → Compliance (#@approval-required, granular governance)
- L20 Goal-driven drift reconciliation → Deployment (minimal replanning on probe failure)
- L21 Conditional goals → Compliance (framework-parameterized subgraphs: SOC2/GDPR/DORA)
**Alternatives:**
- Use deployment for all — focused but misses demonstrating goal system value across multiple domains.
- Different pairings — e.g. GOAP+ on deployment instead of container. Possible but container's alternative provisioning paths are a more natural fit for cost optimization.
**Rationale:** Each pairing demonstrates a real ops problem where the capability provides value that Terraform/Ansible cannot. Not toy demos — real domain scenarios.
**Trade-offs:** Requires YAML goals for 3 domains (deployment, container, compliance) to be written before all test levels work. Accepted — big bang approach means all domains are migrated anyway.
**Sources:** Domain analysis from brainstorming session
**Exploration:** quick
**Status:** captured

## D5: Queue item disposition

**Choice:**
- #244 (path traversal hardening) — independent, do separately (security fix is orthogonal)
- #245 (Level 16 dimension test) — absorbed into this work (blocker qhorus#528 resolved 2026-11-22)
- #246 (deduplicate playbook resolution) — verify during migration, likely superseded by GoalPreFlightAdapter
**Alternatives:**
- Do #244-246 first, then alignment. Delays the main work for smaller items.
- Merge all into this issue. Mixes concerns — #244 is a security fix unrelated to goal system.
**Rationale:** #245 is naturally part of this work (Level 16 gets its dimension test alongside Level 17-21). #246's duplication should disappear when playbook resolution moves to the goal system. #244 is independent security hardening.
**Trade-offs:** #244 stays open separately. If #246 isn't fully superseded, a follow-up may be needed.
**Sources:** qhorus#528 (closed 2026-11-22), PlaybookContentResolver analysis
**Exploration:** quick
**Status:** captured
