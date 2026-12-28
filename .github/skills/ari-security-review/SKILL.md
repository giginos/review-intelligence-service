---
name: ari-security-review
description: Review ARI security controls before publishing changes to hooks, credential handling, staged verification, or build and container isolation. Trace the full affected workflow and validate findings against real tools.
license: MIT
---

# ARI security review

Use the approved spec and exact candidate diff to start an independent review. Read the actual caller and consumer on both sides of each changed boundary, including dependent PRs. When revisiting GitHub feedback, form findings from the code and spec first, then reconcile them with the review threads.

## Trace the security control

- Follow the same input from the enabled Git hook through the index, snapshot, scan, test runner and final build. For each stage, identify which code and configuration it trusts. Check what happens when the expected input, configuration or test evidence is absent.
- Check alternate inputs documented by the installed version of the tool. Examples include checkout versus index, replacement objects, symlinks, parent-directory discovery, and environment or user configuration. Use benign fixtures and inspect effective behavior through the normal entry point.
- For a credential scanner, inventory relevant private paths and conventional file formats from the approved toolchain. Check defaults, path handling, and diagnostics with synthetic values. For format-specific changes, compare accepted and rejected examples with the pinned runtime's parser. Include valid references and malformed or escaped values.
- Check adjacent paths that share the control. If a standalone hook uses Maven and a dependent slice uses Compose, verify the boundary in both and test cleanup and failure reporting.

## Verify findings and publication readiness

For each finding, identify the code path, effect on the spec, and evidence. Prioritize a verified bypass, sensitive data exposure, or unchecked execution over a speculative edge case. Prefer minimal defensive changes with a failing regression before the fix and a passing run afterward.

Before publication, run the complete local verification for each affected slice and request an independent review of the final candidate and the stated trust boundaries. Scan the immutable outgoing commits for sensitive content and push the verified head SHA. Record the exact revision, passed checks, unresolved findings, and any verification gap. Reply to relevant review threads with concrete evidence when authorized. See [engineering quality](../../../specs/non-functional-constraints/engineering-quality.md) and [repository workflow](../../../AGENTS.md).
