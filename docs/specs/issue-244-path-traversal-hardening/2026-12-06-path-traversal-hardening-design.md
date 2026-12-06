# Path Traversal Hardening — PlaybookContentResolver

**Issue:** casehubio/casehub-ops#244
**Date:** 2026-12-06
**Scale:** XS / **Complexity:** Low

## Problem

`PlaybookContentResolver.resolve()` takes `playbookName` from topology YAML
author input and constructs a file path via `topologyDir.resolve(playbookName +
".playbook.yaml")`. A value containing path separators (e.g.
`../../etc/passwd`) resolves outside the topology directory.

Risk is low — these are compile-time operations on topology files authored by
trusted users — but defence in depth requires validating the input regardless.

## Design

Validate that `playbookName` contains no path separator characters (`/` or `\`)
before constructing the file path. Reject with `IllegalArgumentException`
carrying a clear message naming the offending playbook and the invalid
characters.

The validation goes inline in `PlaybookContentResolver.resolve()`, inside the
loop, before the `topologyDir.resolve()` call on line 36. No utility extraction
— this is the only filesystem path resolution from user-supplied input in the
codebase.

### What changes

**`PlaybookContentResolver.java`** — add a guard after line 34 (`String
playbookName = entry.getValue()`) that rejects names containing `/` or `\`.

**`PlaybookContentResolverTest.java`** — add one test: a playbook name with
`../` is rejected with `IllegalArgumentException` mentioning the name and "path
separator".

### What doesn't change

- The `validate()` method (parse + compile check) is unrelated and stays as-is.
- No changes to `TopologyCompilerService` or `TopologyTestBase` — the guard is
  internal to `PlaybookContentResolver`.
- No new classes, no new dependencies.

## References

- `service/src/main/java/io/casehub/ops/service/topology/PlaybookContentResolver.java:36` — the vulnerable resolve call
- `service/src/main/java/io/casehub/ops/service/topology/TopologyCompilerService.java:122` — sole production caller
- casehubio/casehub-ops#202 — review finding R4 that identified this issue
