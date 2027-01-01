# P9 synthetic comparison policy

**Status** · Approved under D-04 for synthetic data. This policy supports [AC-09](../delivery-plan.md#proposed-pr-stack), [FC-005](README.md#fc-005-evidence-grouping-and-comparison), and [FC-010](README.md#fc-010-analysis-pre-check).

See [ADR 005](../../docs/adr/005-synthetic-comparison.md) for cohort identity and comparison result invalidation.

## Scope and attribution

- Compare the existing fictional target with one configured fictional comparator in the same simulated merchant category. Display the comparator relationship and rationale. The first pair demonstrates like-for-like merchant feedback in the synthetic fixture. It carries no real-company or market relevance claim.
- Import each company into its own immutable snapshot using the existing synthetic JSON, normalization and privacy rules. Use an explicit allowlisted cohort for comparator import. Match both snapshots on source, merchant review type and English language. Keep stable source review IDs unique across both cohorts. Reject ambiguous attribution rather than counting a review under two companies. Reject cross-cohort membership at the database boundary.
- Keep the standalone import and analysis paths on the existing target scope. Use deterministic extraction for the comparison. P9 authorizes no real review collection, model calls or external charges.

## Eligibility

1. Select the target and comparator snapshots and an explicit as-of date. Validate that the selected roles and the source, review type and language match the configured pair.
2. Limit both snapshots to the most recent 365 calendar days, including the as-of date. Use only the intersection of their eligible publication-date ranges inside that window. Exclude reviews outside that shared interval from the analyzed denominators. A missing overlap blocks comparison.
3. Default to **500 unique usable reviews per company within the common interval**. Allow the run to set a higher shared minimum and record the effective value. Check each denominator independently. A large target sample cannot compensate for a smaller comparator sample. Before deciding whether to analyze, report each snapshot's raw count, primary import exclusions, retained counts by scope and age, counts excluded by the date policy, common-interval eligible count and shortfall.
4. Persist the outcome with both snapshot references and the effective policy. Block analysis when scope or volume fails. A separate standalone analysis runs only when explicitly requested and applies its own existing eligibility policy.

## Results and lifecycle

- Show which company, source, review type, language and dates were analyzed. For each theme, show each company's count of unique linked reviews over that company's eligible denominator. Compare sample rates. Retain the supporting review references and disclose uneven sample size, timing and selection limitations, including first-match literal phrase detection. Show a peer relationship only when the configured target and comparator roles match.
- Apply the existing qualifying-request rule to hypotheses. A difference in observed rates may prompt a hypothesis where qualifying evidence supports it. Without a verified offering, label it as an unverified hypothesis. Counts and rate differences do not establish representativeness, an unmet need, commercial impact or causality.
- Reopen the stored comparison through the CLI and the local read-only dashboard. Reopening performs no precheck or extraction. Invalidate comparison results and their evidence when either underlying snapshot is invalidated. Blocked outcomes with valid source snapshots are viewable. An unknown snapshot creates no result.

## AC-09 acceptance examples

| Case | Expected outcome |
| --- | --- |
| Same stratum, 500 eligible target reviews and 499 comparator reviews in the common interval | Blocked for a comparator shortfall of one. A separately requested target standalone analysis still passes its own check. |
| Either company has 500 reviews only when counting dates outside the common interval | Blocked and report the count excluded by the date policy. |
| The run raises the minimum to 600 and one side has 599 eligible reviews in the common interval | Blocked with the effective minimum of 600 and that company's shortfall of one. |
| Both snapshots meet the volume threshold but source, type or language differs, or the dates do not overlap | Blocked with the mismatched dimension or missing overlap identified and no extraction. Report date exclusions as unavailable for a scope failure and all retained reviews excluded for a missing shared period. |
| Same stratum and at least 500 eligible reviews per company | Display exact counts, company denominators, sample rates, common scope and evidence references. Qualifying opportunities show uncertainty and any unverified offering gap remains a hypothesis. |
| Reopen or revoke after completion | Reopen the same stored evidence without new analysis. Revoking evidence in either underlying snapshot makes the affected comparison unavailable. |
