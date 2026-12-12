<!-- GENERATED FILE — do not edit directly.
     Edit claude-md.yaml in this repo + platform.yaml in parent,
     then run: python3 ../parent/docs/claude-md/generate.py
     Source: docs/claude-md/template.md + platform.yaml + claude-md.yaml -->

# CLAUDE.md

**Name:** casehub-ops

## CaseHub Platform Context

**This repo:** CaseHub deployment, infrastructure, compliance posture

**CaseHub** is a 31-repo Quarkus/Java platform for accountable multi-agent AI systems.
Four tiers:
- **Foundation:** platform, ledger, work, qhorus, eidos, neocortex, connectors, worker, ras, desiredstate, iot, pages, mosaic
- **Orchestration:** engine
- **Integration:** agency, claudony, workers, openclaw, ops, chat-app, casehub-langchain4j
- **Applications:** aml, clinical, devtown, life, drafthouse, quarkmind, soc, fsitrading, scaffold

This repo sits in the **integration** tier.

**Pre-release discipline:**
- Best design is paramount — APIs can change across repos. No backward compatibility constraints.
- Right work in the right repo. Check platform docs first: does this already exist? Is this the right owner?
- Check decisions against the platform for coherence. Don't reinvent what another repo provides.

**Documentation — read via parent, write locally:**

Read all docs — including this repo's — through parent:
- `../parent/docs/INDEX.md` — start here, links to every repo and topic
- `../parent/docs/brief/PLATFORM-BRIEF.md` — full capability catalog
- `../parent/docs/repos/<name>/` — any repo's guides via submodule
- GitHub fallback: `https://raw.githubusercontent.com/casehubio/parent/main/docs/`

Parent aggregates all 31 repos as submodules under `docs/repos/<name>/`.
That includes this repo — don't follow links back into your own repo
through parent; you're already here.

Parent is READ-ONLY. Never commit or write to parent.

Write guide updates to this repo's local copies:
- `docs/guides/consumer-guide.md`
- `docs/guides/contributor-guide.md`

CI syncs local guides into parent's copies automatically.

---

## Project Type

**Type:** java
**Stack:** Java 21 (on Java 26 JVM), Quarkus 3.39.3

---

## Work Tracking

**Issue tracking:** enabled
**Repository:** casehubio/casehub-ops

All commits reference an issue — `Refs #N` or `Closes #N`. Before implementation,
check for an active issue. If none, run issue-workflow Phase 1 first.

---

## Routing

| Artifact | Destination | Notes |
|----------|-------------|-------|
| adr | project | `docs/adr/` |
| specs | project | `docs/specs/` |
| blog | project | `docs/blog/` — promoted at work end |
| plans | workspace | stay permanently |
| handover | workspace |  |

---

## Documentation Index

| Topic | Document | Section |
|-------|----------|---------|
| SPI Quad pattern (GoalCompiler, NodeProvisioner, ActualStateAdapter, FaultPolicy) | `docs/guides/contributor-guide.md` | §The SPI Quad Pattern |
| Deployment module internals | `docs/guides/contributor-guide.md` | §Deployment Module Internals |
| Infrastructure module internals | `docs/guides/contributor-guide.md` | §Infrastructure Module Internals |
| Compliance module internals | `docs/guides/contributor-guide.md` | §Compliance Module Internals |
| IoT module internals | `docs/guides/contributor-guide.md` | §IoT Module Internals |
| App module (ops console, K8s) | `docs/guides/contributor-guide.md` | §App Module Internals |
| Module structure & deployment modes | `docs/guides/consumer-guide.md` | §Module Structure |
| Deployment, compliance, infra, IoT SPIs | `docs/guides/consumer-guide.md` | §Deployment Module |
| Kubernetes integration | `docs/guides/consumer-guide.md` | §Kubernetes Integration |
| Terraform bridge (credentials, import, mTLS, GPG) | `docs/guides/consumer-guide.md` | §Terraform Bridge |

---

## Build & Test

```bash
mvn --batch-mode install                                        # build all modules
mvn --batch-mode -o test -pl app                                # app tests (offline)
mvn --batch-mode deploy -DskipTests                             # CI only
mvn --batch-mode test -pl topology-tests -Pintegration-live     # live integration tests
```

**Versions:** Quarkus `3.39.3`, casehub `0.4-SNAPSHOT`. Bump together across all repos.

---

## Key Design Rules

- Each module is a standalone Jandex library activating by classpath presence — no config required.
- `testing` is **never** compile or runtime scope — test only.
- Human nodes generate casehub-work WorkItems, never blocking provisioner calls.
- `service/` implements the desiredstate SPI quad directly — NOT a domain module. `app/` is a thin Quarkus shell.
- Pruning always before growing — dependency-aware ordering by TransitionPlanner.


---

## IntelliJ MCP Tools

Two servers available: `mcp__intellij__*` and `mcp__intellij-index__*`. Prefer IntelliJ over Bash for all code navigation. Check availability at session start.


---

## Writing Style Guide

Blog and diary entries: load `~/claude-workspace/writing-styles/blog-technical.md` before drafting.
