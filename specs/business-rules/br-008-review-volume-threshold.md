# BR-008 Review-volume threshold

**Status** · Confirmed

The default minimum for full analysis is **500 unique usable text reviews in the selected analysis scope**. For the approved standalone synthetic slice, the scope is the selected target company and review type. Count only eligible reviews after normalization and deduplication. Use the configured minimum recorded for the specific run under [BR-009](br-009-run-specific-review-minimum.md). The volume threshold is one part of eligibility. Comparative analysis also requires sufficient comparable evidence per company under [BR-012](br-012-comparable-evidence.md).

## Pre-check policy

Normalize and deduplicate first. Star-only, empty, unusable and unassignable records are excluded. Check target attribution and evaluate comparability by mode. The threshold is an eligibility rule. Coverage, selection bias and representativeness require separate assessment.

**Proposed for the synthetic standalone slice:** Accept only records in the explicitly configured target and review type with source identity, valid stable source record ID, parseable date, configured language and minimized text containing a Unicode letter. Treat same-source repeated identical records as duplicates. Quarantine conflicting identities unless a deterministic version order is specified. Flag near-duplicates and ambiguous cross-source matches for review. Define exact precedence for exclusions so headline counts reconcile, and include an explicit unknown age bucket where invalid or missing dates prevent attribution. Distinguish raw source counts from unique review counts when provenance spans sources.

Real-data minimum text quality, date requirements, freshness windows, language handling, cross-source identity rules, comparison strata and per-company minimums remain open. Comparator processing stays blocked until those comparison rules are approved.

## Traceability

- Functional constraints — [FC-010](../functional-constraints/README.md#fc-010-analysis-pre-check)
- Acceptance — [AC-03](../delivery-plan.md#proposed-pr-stack)
