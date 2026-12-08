# Decisions — issue-263-level-credential-change

## D1: Test at both goal-definition and planner-cascade levels

**Choice:** Test both the structural declaration (outputs/consumes/rollback in YAML) and the
planner behavior (cascade invalidation via satisfaction predicates) in a single dimension.
**Alternatives:**
- Goal-definition only — simpler but misses the cascade mechanism that is the tutorial's point
- Planner-cascade only — would skip verifying the YAML declarations are correct
**Rationale:** The issue explicitly calls out four dimensions (correctness, ordering, audit trail,
idempotency) that span both levels. The cascade is the differentiating feature; the declarations
are prerequisites. Testing both in one dimension is consistent with how existing dimensions
(MonitoringEscalationDimension, ComplianceEscalationDimension) combine parsing + behavior verification.
**Trade-offs:** Slightly larger dimension class than a pure parsing test.
**Sources:** GoalEdge.causesCascade(), ConsumedOutput, ImpactKind (desiredstate-goal-api),
MonitoringEscalationDimension, CapabilityResolutionDimension, DriftReconciliationDimension (testing module)
**Exploration:** quick
**Status:** captured
