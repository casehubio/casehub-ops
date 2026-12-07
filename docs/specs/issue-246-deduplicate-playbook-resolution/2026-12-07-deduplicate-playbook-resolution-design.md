# Deduplicate Playbook Resolution Logic

**Issue:** casehubio/casehub-ops#246
**Date:** 2026-12-07
**Scale:** XS / **Complexity:** Low

## Problem

`TopologyCompilerService.resolvePlaybookContents()` and
`TopologyTestBase.compileAndResolvePlaybooks()` duplicate the same
DesiredNode reconstruction loop: iterate nodes, pattern-match
`ChannelNodeSpec` with `protocolPlaybooks`, resolve content via
`PlaybookContentResolver`, enrich the spec, rebuild the node. If the
production path changes (e.g., adding variable resolution), the test
helper won't track.

## Design

Add a static method to `PlaybookContentResolver`:

```java
public static List<DesiredNode> resolveAndEnrich(
        List<DesiredNode> nodes, Path topologyDir)
```

This method:
1. Creates a `PlaybookContentResolver` internally
2. Iterates nodes, checking for `ChannelNodeSpec` with non-empty
   `protocolPlaybooks`
3. Resolves playbook content and enriches via
   `withProtocolPlaybookContents()`
4. Rebuilds `DesiredNode` with the enriched spec
5. Returns the new list

Both `TopologyCompilerService.resolvePlaybookContents()` and
`TopologyTestBase.compileAndResolvePlaybooks()` delegate to this method,
eliminating the duplicated loop.

### What changes

**`PlaybookContentResolver.java`** — add `resolveAndEnrich()` static
method containing the shared loop logic. Needs imports for `DesiredNode`,
`ChannelNodeSpec`, `List`, `ArrayList`.

**`TopologyCompilerService.java`** — replace the body of
`resolvePlaybookContents()` with a one-line delegation to
`PlaybookContentResolver.resolveAndEnrich(nodes, topologyDir)`.

**`TopologyTestBase.java`** — replace the duplicated loop in
`compileAndResolvePlaybooks()` with a call to
`PlaybookContentResolver.resolveAndEnrich(nodes, topologyDir)`, then
pass the result to the graph factory.

**`PlaybookContentResolverTest.java`** — add a test for
`resolveAndEnrich()` verifying it enriches channel nodes with playbook
content and passes through non-channel nodes unchanged.

### What doesn't change

- The `resolve()` instance method — still used internally by
  `resolveAndEnrich()`
- The path traversal guard added in #244 — lives inside `resolve()`,
  automatically protects `resolveAndEnrich()`
- `Level16DimensionTest` or any dimension test — unaffected by this
  internal refactor

## References

- `service/src/main/java/io/casehub/ops/service/topology/PlaybookContentResolver.java` — target for new static method
- `service/src/main/java/io/casehub/ops/service/topology/TopologyCompilerService.java:114-131` — production duplicate
- `topology-tests/src/test/java/io/casehub/ops/topology/compilation/TopologyTestBase.java:156-169` — test duplicate
- casehubio/casehub-ops#202 — review finding R7
- casehubio/casehub-ops#244 — path traversal guard (preserved by this refactor)
