# Level — Compliance Framework Switch Topology

**Issue:** casehubio/casehub-ops#264
**Branch:** issue-264-level-compliance-framework

## Summary

A topology test demonstrating surgical invalidation during compliance framework transitions.
When an organisation switches frameworks (e.g., adding GDPR to existing SOC2), only the
structurally-affected goals are invalidated and re-provisioned. Unconditional goals like
monitoring-agent stay running throughout. Uses the existing production compliance goal files
— no new YAML needed.

## Tutorial Theme

A US company (SOC2-compliant) acquires a European subsidiary and must add GDPR. The topology
detects which goals are framework-conditional, activates GDPR controls, and verifies that
SOC2 controls requiring restructuring are rolled back and re-provisioned while unconditional
infrastructure stays untouched.

**Teaches:** Surgical invalidation — CaseHub knows which goals are affected by the framework
change. Terraform would destroy and recreate everything.

## Topology Structure

Uses existing production compliance goal files from `compliance/src/main/resources/META-INF/desiredstate/goals/`:

| Goal | Condition | Framework | Depends on |
|------|-----------|-----------|------------|
| monitoring-agent | None (unconditional) | — | — |
| access-policy | `${framework.soc2}` | SOC2 | monitoring-agent |
| audit-logging | `${framework.soc2}` | SOC2 | monitoring-agent |
| data-classification | `${framework.gdpr}` | GDPR | — |
| consent-tracking | `${framework.gdpr}` | GDPR | data-classification |
| ict-risk-assessment | `${framework.dora}` | DORA | — |

## Test Transitions

### Transition 1: SOC2-only → SOC2+GDPR
- **Added:** data-classification, consent-tracking (GDPR goals activate)
- **Unchanged:** access-policy, audit-logging, monitoring-agent
- **Removed:** none
- Verifies: new framework adds goals without disturbing existing controls

### Transition 2: SOC2+GDPR → GDPR-only
- **Added:** none
- **Unchanged:** data-classification, consent-tracking, monitoring-agent
- **Removed:** access-policy, audit-logging (SOC2 goals deactivate, need rollback)
- Verifies: removed goals have rollback steps, monitoring-agent unaffected

### Transition 3: All frameworks → none
- **Added:** none
- **Unchanged:** monitoring-agent only
- **Removed:** all conditional goals
- Verifies: monitoring-agent (unconditional) is never rolled back

## Test Dimensions

All verified in a single `ComplianceFrameworkSwitchDimension` class.

### 1. Correctness — only framework-conditional goals change
- Build registries for before/after configs using `buildRegistry()` pattern from ConditionalGoalDimension
- Compare goal sets across transitions, verify correct additions/removals

### 2. Surgical precision — unconditional goals unaffected
- In every transition, monitoring-agent is present in both before and after registries
- monitoring-agent is never in any "removed goals" set

### 3. Rollback asymmetry — audit data retention preserved
- audit-logging's rollback has only 1 step: `deactivate-pipeline`
- No data deletion step — retention at 365 days survives rollback (regulatory requirement)
- consent-tracking's rollback has 2 steps: `export-consent-records` then `deactivate-consent-tracker`
  — data is exported before deactivation (GDPR Art. 17)

### 4. Audit trail — distinct rollback step names
- Each removed goal's rollback steps have unique names
- Rollback steps differ from achieve steps for lifecycle event clarity

## Module Mapping

| Artifact | Module |
|----------|--------|
| `ComplianceFrameworkSwitchDimension.java` | `testing/` |
| `Level23DimensionTest.java` | `topology-tests/` |

## References

- `compliance/src/main/resources/META-INF/desiredstate/goals/*.yaml` — production goal files
- `ConditionalGoalDimension` — testing module, `buildRegistry`/`isActivated` pattern
- `ComplianceEscalationDimension` — testing module, rollback asymmetry verification pattern
- casehubio/casehub-ops#256 — parent rollback tutorial track
- casehubio/casehub-desiredstate#286, #287 — blockers (both closed)
