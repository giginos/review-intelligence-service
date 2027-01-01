# P10 POC evaluation

**Status** · Zero-cost preparation approved for [AC-10](../delivery-plan.md#proposed-pr-stack). The quality evaluation is pending the [D-06 and privacy approvals](openai-inference-poc.md#paid-evaluation-gate).

## Frozen input and reference

Use the P10 v1 fixture in the packaged integration test. Import 500 distinct English synthetic merchant reviews for the fictional target. The test verifies both input hashes and the exact 500 eligible IDs and texts delivered to each method. The as-of date is 2026-12-30.

The [reference TSV](../../src/test/resources/evaluation/reference-v1.tsv) records 60 labels prepared before scoring. It contains 15 reviews for each existing theme plus 15 controls. The optional final column narrows the supporting span within the review. The request flag distinguishes explicit or implied requests for a change from theme-only descriptions. The controls include instruction-like text and unrelated observations. The other 440 reviews are neutral context. For a live evaluation, review disputed labels before unblinding the method names and retain the adjudication record. Version and freeze any corrected reference before rerunning either method.

## Methods and scoring

- ARI uses its regular precheck, structured extraction, grouping, and persisted result. The simple baseline asks for a summary with cited claims in one request. Use the same frozen accepted input and the same dated model when the live run is approved. Record the prompt versions, batch counts, token limits, and any context or output budget differences.
- Check every returned ID and excerpt against the submitted text. On the annotated sample, score evidence support as credited distinct review IDs over audited claims and recall as credited distinct review IDs over 45 annotated needs. For the dry run, credit a review when its theme and request status agree with the reference and the verbatim quote contains the annotated supporting span. Final sentence punctuation is optional in that span. Count repeats of the same review and theme as duplicates and separately count claims on controls. Include numerators and denominators.
- Label a quality run successful only after it covers all 500 eligible inputs, passes structural traceability, reaches the proposed 90% supported claims and 80% recall thresholds, and completes within the proposed 30-minute cold limit. For live review, award one point each for a concrete management decision, sufficient evidence, and clear uncertainty. Have a reader blinded to method record the 0–3 score and reasons before comparing methods.
- Record cold runtime, requests, token use, rejected responses and exact external charges for both methods. Report ARI's compatible warm result separately. The one-call baseline has no configured cache. For a paid run, time failures and ambiguous usage remain subject to the budget and reservation rules.

## Implementation notes

Run `make integration-test` and look for the P10 dry-run metrics in `EvaluationIT` output. The loopback substitute uses scripted responses and synthetic token counts. The fixture exercises evidence checks, missed needs, duplicate claims, control false positives and ARI reuse at zero external cost. It establishes how both methods are run and scored. Live model quality, latency, cost and blinded usefulness remain pending.
