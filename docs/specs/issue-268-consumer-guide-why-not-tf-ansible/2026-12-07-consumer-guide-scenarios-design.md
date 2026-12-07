# Consumer Guide: Operational Scenarios Section

**Issue:** casehubio/casehub-ops#268
**Date:** 2026-12-07

## Scope

Add a new section to `docs/guides/consumer-guide.md` showing operational scenarios that demonstrate what lifecycle-aware desired state management adds. Inserted after "Purpose" (line 16), before "Module Structure" (line 18).

## Framing Principles

- **Show CaseHub, describe industry.** CaseHub goal YAML is the code evidence. Industry-standard IaC gaps are described in prose using "industry" as the generic reference — no specific tool names.
- **"Here's what CaseHub provides"** — not "here's what others can't do."
- **Concise.** The consumer guide is a reference doc. This section should be ~60-80 lines, not dwarf the reference content.

## New Section Content

### Section Title

"Operational Scenarios — What Lifecycle-Aware Management Adds"

### Scenario 1: Credential Rotation

**Narrative:** An agent's credentials expire. The old registration must be revoked before the new credentials are provisioned. With CaseHub, `achieve:` and `rollback:` are co-located in the same goal file — revocation can't drift from provisioning.

**Code — `agent.yaml`:**
```yaml
achieve:
  - provision:
      type: agent
      spec:
        name: ${agent.name}
        role: ${agent.role}
        capability: ${agent.capability}

rollback:
  - revoke-credentials:
      agent: ${agent.name}
  - deregister:
      type: agent
      name: ${agent.name}
```

**Industry context paragraph:** With industry-standard IaC tools, resource destruction is typically implicit — the reverse of creation. Revoking credentials or calling a deregistration API during teardown requires separate scripts maintained independently from the provisioning configuration. These separate artifacts drift over time — provisioning evolves while cleanup lags behind. CaseHub eliminates this gap by co-locating both lifecycle phases in the same file, under the same review cycle.

### Scenario 2: Compliance Framework Switch

**Narrative:** An organisation switches compliance frameworks (e.g. from SOC2 to DORA). Some compliance infrastructure must be decommissioned, but audit data must be retained — regulatory requirements prohibit deletion. CaseHub's rollback is intentionally asymmetric: deactivate the pipeline, preserve the data.

**Code — `audit-logging.yaml`:**
```yaml
#@goal(audit-logging)
#@requires(monitoring-agent)
#@provides(compliance:audit-trail)
#@condition(${framework.soc2})

achieve:
  - provision:
      type: audit-logging
      spec:
        name: compliance-audit
        retentionDays: ${audit.retentionDays}

rollback:
  - deactivate-pipeline:
      name: compliance-audit
```

**Industry context paragraph:** Industry-standard IaC tools treat resource deletion as symmetric — the runtime reverses the creation action. For compliance infrastructure, this means audit data is destroyed during decommissioning, violating retention requirements (SOC2, GDPR Art. 17). Operators must intervene manually to export data before teardown — a step that is undeclared, unaudited, and easily forgotten. CaseHub's `rollback:` block declares exactly what decommissioning means for each resource, including intentional asymmetry where the domain requires it.

### Closing Paragraph

Brief note connecting to the research doc: "For the full analysis of lifecycle-aware desired state properties — co-located lifecycle, surgical invalidation, explicit side-effect cleanup, and audit trail — see the platform evolution research doc."

## Structural Integration

The section is self-contained and doesn't depend on any module-specific content. It references goal YAML files that exist in the repo (`deployment/agent.yaml`, `compliance/audit-logging.yaml`) as evidence.

## References

- casehubio/casehub-ops#268 — this issue
- casehubio/casehub-ops#267 — research doc differentiation (companion issue)
- `docs/guides/consumer-guide.md` — target file
- `deployment/src/main/resources/META-INF/desiredstate/goals/agent.yaml` — scenario 1 evidence
- `compliance/src/main/resources/META-INF/desiredstate/goals/audit-logging.yaml` — scenario 2 evidence
- `docs/specs/issue-267-research-doc-lifecycle-diff/2026-12-07-research-doc-lifecycle-diff-design.md` — #267 spec (framing decisions)
