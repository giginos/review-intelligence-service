---
name: ari-security-review
description: Review ARI security controls before publishing changes to hooks, credential handling, staged verification, or build and container isolation. Gather repository context and test invariants against the real consumers.
license: MIT
---

# ARI security review

[GitHub’s review documentation](https://docs.github.com/en/copilot/concepts/agent-capabilities/agent-powered-workflows-and-operations/code-review) describes gathering full repository context in addition to the proposed changes. Apply that approach locally before publication.

## Gather the complete context

- Record the base and candidate commit IDs. Read the full PR diff against its base and the complete changed files. Follow calls into unchanged readers, launchers, configuration, defaults, specs, and test fixtures. Include affected dependent stack PRs.
- Give an independent reviewer the exact candidate and the governing specs. Let them form findings from the code first, then reconcile those findings with existing review threads.

## Challenge each security boundary

- Write down the expected invariant at each step from input to outcome. Check both the intended path and alternate sources of the same input. Examples include the index versus the checkout, replacement objects, aliases, parent-directory discovery, and shared versus worktree-specific Git configuration.
- For configuration writes, compare Git’s effective value, its origin and the persisted scope. Exercise a later override and verify a refused migration leaves the original configuration intact.
- Compare the control with the actual consumer. Check how the pinned runtime interprets equivalent inputs after decoding, escaping, parsing, or configuration precedence. For a credential scanner, cover the relevant toolchain’s private paths, alternate filenames, and valid representations. Use synthetic values and verify diagnostics omit their contents.
- For process or resource ownership, test cancellation during acquisition, after acquisition, after the leader exits, and during final resource removal. Inject the failure at the handoff so a test that starts after the handle is available cannot miss the startup window.
- Check normal success, a realistic rejection and any adjacent caller that shares the behavior. When a defect is reproduced, name the failed invariant and use the same test to check sibling formats and entry points before choosing the fix.

## Gate publication on evidence

Reproduce actionable findings before patching and verify them afterward through the normal entry point. Record file, effect, evidence, and severity. Resolve verified high-impact findings before pushing. If the code changes after review, repeat verification on the final revision.

Scan the complete tree of each immutable outgoing commit, run full verification on every affected candidate head, and publish those verified SHAs. Record the revision, checks and verification gaps. Request GitHub Copilot after the local review passes. See [engineering quality](../../../specs/non-functional-constraints/engineering-quality.md) and [repository workflow](../../../AGENTS.md).
