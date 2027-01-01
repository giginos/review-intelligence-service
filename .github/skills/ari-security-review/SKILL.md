---
name: ari-security-review
description: Review ARI security controls before publication, including evidence lifecycle, database access, hooks, credential handling, staged verification, and build or container isolation. Test the governing invariants through the real consumers.
license: MIT
---

# ARI security review

[GitHub’s review documentation](https://docs.github.com/en/copilot/concepts/agent-capabilities/agent-powered-workflows-and-operations/code-review) describes gathering full repository context in addition to the proposed changes. Apply that approach locally before publication.

## Gather the complete context

- Record the base and candidate commit IDs. Read the full PR diff against its base and the complete changed files. Follow calls into unchanged readers, launchers, configuration, defaults, specs, and test fixtures. Include affected dependent stack PRs.
- Map the applicable spec clauses and acceptance criteria to observable behavior on the candidate. Name the entry point, test evidence and any unverified clause. Recheck the governing clause when reviewing a follow-up fix to a single example.
- Give an independent reviewer the exact candidate and the governing specs. Let them form findings from the code first, then reconcile those findings with existing review threads.

## Challenge each security boundary

- Write down the expected invariant at each step from input to outcome. Check both the intended path and alternate sources of the same input. Examples include the index versus the checkout, replacement objects, aliases, parent-directory discovery, and shared versus worktree-specific Git configuration.
- For configuration writes, compare Git’s effective value, its origin and the persisted scope. Exercise a later override and verify a refused migration leaves the original configuration intact.
- Compare the control with the actual consumer. Check how the pinned runtime interprets equivalent inputs after decoding, escaping, parsing, or configuration precedence. For a credential scanner, cover the relevant toolchain’s private paths, alternate filenames, and valid representations. Use synthetic values and verify diagnostics omit their contents.
- For process or resource ownership, test cancellation during acquisition, after acquisition, after the leader exits, and during final resource removal. Inject the failure at the handoff so a test that starts after the handle is available cannot miss the startup window.
- Check normal success, a realistic rejection and any adjacent caller that shares the behavior. When a defect is reproduced, name the failed invariant and use the same test to check sibling formats and entry points before choosing the fix.
- Treat review suggestions as hypotheses. Reproduce the reported behavior and challenge the proposed fix with an adjacent case that must still work. Keep the spec-backed behavior when a suggestion conflicts with it, and reply with the evidence. Capture recurring misses as a reusable review check or regression.
- When adjacent formats must be treated differently, test both sides through to the stored or displayed result. For example, vary supported phone prefixes and separators and verify that standalone dates survive. When one command prints input for another, pass that value directly between packaged commands under a nondefault locale.

## Review persisted data and role changes

- Read the affected migrations in order, including the last schema that could accept data the candidate rejects. Trace reads, deletes, grants, foreign keys, triggers, and cascades that affect the changed path. A new constraint only protects writes it governs.
- For invalidation, follow the stored dependency links separately from the rule that authorizes the operation. Seed a legacy link before the guard, vary each scope field used in a filter, and verify through the normal command that affected artifacts disappear and unrelated records survive.
- For eligibility and blocked outcomes, follow each field from its database projection through validation, storage, and display. Verify a mismatched row stays visible long enough to record the required reason. Check that unavailable evidence is distinguishable from a measured zero and that existing results can still be reopened.
- For permissions, verify both an existing role after upgrade and a role provisioned after migration whenever both are supported. Run the real consumer with the intended role, prove a denied operation, and check that fixture setup neither grants the permission under test nor drops coverage of another supported setup.
- When a migration carries access forward, test an authorized role and a role that exists without the underlying grants. Check that the migration preserves prior revocations.
- Give the independent reviewer the relevant prior schema and provisioning path as well as the candidate. Record the starting schema or role, the command exercised, and the observed result. A clean install or a successful build alone leaves upgrade behavior unverified.

## Check acceptance scenarios through the user workflow

- For each acceptance example, check its specific outcome through every supported reader and command that the example names. Reopen persisted success and rejection results. Exercise separate lifecycle commands even when they share database logic.
- Vary each condition of a decision independently. Include a case where one condition passes while another fails. For displayed decisions, include inputs that become indistinguishable after rounding or normalization and verify the display still explains the decision.
- When changing a test fixture, list the behaviors it previously proved and check that each still has direct coverage with the relevant entry point, configuration, and identity.
- When available, run Copilot on the uncommitted changes before publishing. In IntelliJ, use [Copilot: Review Code Changes](https://docs.github.com/en/copilot/how-tos/use-copilot-agents/use-code-review?tool=jetbrains) in the Commit tool window. Reconcile findings with the specs and keep the GitHub review on the final PR head.

## Gate publication on evidence

Treat a confirmed mismatch between the governing spec and implemented behavior as a merge blocker, including when a review suggestion introduced it. Verify the corrected behavior against the owning clause on the exact candidate.

Reproduce actionable findings before patching and verify them afterward through the normal entry point. Record file, effect, evidence, and severity. Resolve verified high-impact findings before pushing. If the code changes after review, repeat verification on the final revision.

After retargeting, rebasing or resolving conflicts, compare the cumulative feature diff to the last verified tree and account for intended upstream changes. Run the acceptance checks against the resulting head. Check the latest Copilot review before handoff and check the merged base PR for late findings when reviewing its dependent PR.

Scan the complete tree of each immutable outgoing commit, run full verification on every affected candidate head, and publish those verified SHAs. Record the revision, checks and verification gaps. Request GitHub Copilot after the local review passes. See [engineering quality](../../../specs/non-functional-constraints/engineering-quality.md) and [repository workflow](../../../AGENTS.md).
