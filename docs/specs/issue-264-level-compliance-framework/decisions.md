# Decisions — issue-264-level-compliance-framework

## D1: Reuse existing production compliance goals, no new YAML

**Choice:** Use the existing compliance goal files directly — test framework transitions by
building different registries with different condition configurations.
**Alternatives:**
- Create new test-scoped goal files with consumed outputs for structural dependency — adds
  complexity and duplicates production goals without testing real artifacts
- Modify production goal files to add outputs/consumes — changes production code for test purposes
**Rationale:** The production compliance goals already have conditions, rollback blocks, and
dependency structure. Testing transitions between framework configurations exercises the real
goal definitions. ConditionalGoalDimension proved this pattern works.
**Trade-offs:** Doesn't exercise the consumed output cascade mechanism (that's #263's job).
**Sources:** ConditionalGoalDimension, compliance goal YAML files, ComplianceEscalationDimension
**Exploration:** quick
**Status:** captured
