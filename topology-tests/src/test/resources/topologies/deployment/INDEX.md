# Deployment Topology Levels

YAML-driven integration tests demonstrating CaseHub app deployment
via the desiredstate reconciliation loop. Each level adds a platform
capability on top of a working core.

**Use case companion track:** [use-cases/](../use-cases/) — real-world
application scenarios built on the same platform capabilities.

## Levels

| # | Folder | Methodology Step | Use Case Companion | What it demonstrates |
|---|--------|-----------------|-------------------|---------------------|
| 01 | [01-hello-llm/](01-hello-llm/) | DEPLOY — First App | [UC01 Customer FAQ](../use-cases/UC01-customer-faq-agent/) | Deploy a complete LLM app — eidos + engine + LLM via claudony |
| 02 | [02-accountability/](02-accountability/) | DEPLOY — Audit Trail | [UC02 Audited Support](../use-cases/UC02-audited-support/) | Add ledger + work — every deployment audited, every task tracked |
| 03 | [03-case-management/](03-case-management/) | DEPLOY — Case Operations | [UC03 Escalation Flow](../use-cases/UC03-escalation-flow/) | Add qhorus — case-driven operations |
| 04 | [04-llm-fleet/](04-llm-fleet/) | DEPLOY — Fleet Scaling | [UC04 Multi-Specialist](../use-cases/UC04-multi-specialist-desk/) | Scale to a fleet of 3 differentiated LLM instances via forEach |
| 05 | [05-config-drift/](05-config-drift/) | OPERATE — Drift Reconciliation | [UC05 Policy Rollout](../use-cases/UC05-policy-rollout/) | Detect config drift and reconcile only changed nodes |
| 06 | [06-lifecycle/](06-lifecycle/) | OPERATE — Suspend and Resume | [UC06 Maintenance Window](../use-cases/UC06-maintenance-window/) | Suspend and resume fleet instances with status transitions |
| 07 | [07-topology-mutations/](07-topology-mutations/) | OPERATE — Declarative Mutations | [UC07 Market Expansion](../use-cases/UC07-market-expansion/) | Declarative add/remove — prune before grow |
| 08 | [08-fleet-observability/](08-fleet-observability/) | OPERATE — Health and Recovery | [UC08 SLA Monitoring](../use-cases/UC08-sla-monitoring/) | Health probes, status monitoring, degradation → recovery |
| 09 | [09-chat-ui/](09-chat-ui/) | DEPLOY — Chat Interface | — | Chat UI deployment with LLM fleet backend |
| 10 | [10-pool-deployment/](10-pool-deployment/) | DEPLOY — Managed Instance Pool | — | Pool provisioning, scaling, and unhealthy instance replacement |
| 12 | [12-adhoc-llm-deployer/](12-adhoc-llm-deployer/) | OPERATE — Autonomous Specialist Deployment | — | Autonomous specialist LLM deployment via runtime topology mutation on RAS events |
| 14 | [14-fault-recovery/](14-fault-recovery/) | OPERATE — Fault Detection and Replacement | — | Fault detection, automatic recovery, and escalation to human review |
| 15 | [15-governed-interaction/](15-governed-interaction/) | GOVERN — Negotiation Patterns | — | Multi-agent negotiation with built-in NEGOTIATION protocol |
| 16 | [16-playbook-approval-gate/](16-playbook-approval-gate/) | GOVERN — Custom Governance Patterns | — | Custom governance via playbook-backed protocol — quorum approval gate |
| 17 | — | OPERATE — Capability Resolution | — | Planner resolves capability requirements to concrete goal providers |
| 18 | — | OPERATE — Cost Optimization | — | GOAP+ path selection across alternative goal strategies |
| 19 | — | GOVERN — Human Gating | — | Human approval gates on provisioning actions |
| 20 | — | OPERATE — Drift Reconciliation | — | Planner produces minimal remediation for drifted goals |
| 21 | — | OPERATE — Conditional Goals | — | Runtime conditional goal activation based on environment |
| 22 | — | OPERATE — Credential Change Cascade | [UC Credential Change](../use-cases/UC-credential-change/) | Structural dependency cascade — output change triggers rollback and re-provision |
| 23 | — | OPERATE — Compliance Framework Switch | — | Surgical invalidation across compliance domains — framework change triggers selective rollback |
| 24 | — | OPERATE — Graceful Migration | [UC Graceful Migration](../use-cases/UC-graceful-migration/) | Asymmetric rollback — drain, export, destroy with data preservation |

Each level folder contains the topology YAML and a README.md walkthrough.
