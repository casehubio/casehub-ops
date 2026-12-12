# CLAUDE.md

**Name:** casehub-ops

## CaseHub Platform Context

This repo is one of 31 in the CaseHub platform — a multi-repo Quarkus/Java
infrastructure stack for accountable multi-agent AI systems. You are working
in ONE repo. Other repos own adjacent capabilities. Before designing anything,
check what already exists and where boundaries are.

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

## Repository Role

Integration-tier domain implementations for the casehub-desiredstate generic runtime.
Each module provides SPI implementations (GoalCompiler, ActualStateAdapter, NodeProvisioner,
FaultPolicy) for a specific operational domain: deployment, compliance, infrastructure, containers.

---

## Work Tracking

**Issue tracking:** enabled
**GitHub repo:** casehubio/casehub-ops

---

## Routing

| Artifact   | Destination | Notes |
|------------|-------------|-------|
| adr        | project     | `docs/adr/` |
| specs      | project     | `docs/specs/` |
| blog       | project     | `docs/blog/` — promoted at work end |
| plans      | workspace   | stay permanently |
| handover   | workspace   | |

---

## Build & Test

```bash
mvn --batch-mode install                                        # build all modules
mvn --batch-mode -o test -pl app                                # app tests (offline)
mvn --batch-mode deploy -DskipTests                             # CI only
mvn --batch-mode test -pl topology-tests -Pintegration-live     # live integration tests
```

---

## Key Design Rules

- Each module is a standalone Jandex library activating by classpath presence — no config required.
- `testing` is **never** compile or runtime scope — test only.
- Human nodes generate casehub-work WorkItems, never blocking provisioner calls.
- `service/` implements the desiredstate SPI quad directly — NOT a domain module. `app/` is a thin Quarkus shell.
- Pruning always before growing — dependency-aware ordering by TransitionPlanner.

---

## IntelliJ MCP Tools

Two servers available: `mcp__intellij__*` and `mcp__intellij-index__*`. Prefer
IntelliJ over Bash for all code navigation. Check availability at session start.

---

## Writing Style Guide

Blog and diary entries: load `~/claude-workspace/writing-styles/blog-technical.md` before drafting.
