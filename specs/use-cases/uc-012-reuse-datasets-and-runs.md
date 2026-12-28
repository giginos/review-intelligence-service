# UC-012 Reuse datasets and runs

## User outcome

Reanalyze a stored snapshot, reuse compatible artifacts and view previous runs.

## Flow and boundaries

The analyst opens a previous run or starts analysis from an existing snapshot. ARI reads stored results or reuses compatible processing artifacts when relevant inputs and rights permit.

A changed input or revoked permission invalidates the affected reuse path. Viewing results causes zero external API calls.

## Traceability

- Business rules — [BR-014](../business-rules/br-014-permitted-review-reuse.md), [BR-017](../business-rules/br-017-independent-acquisition-and-analysis.md), [BR-018](../business-rules/br-018-processing-artifact-reuse.md), [BR-019](../business-rules/br-019-offline-results-viewing.md)
- Functional constraints — [FC-007](../functional-constraints/README.md#fc-007-stored-results-and-artifact-reuse)
- Acceptance — [AC-06, AC-07](../delivery-plan.md#proposed-pr-stack)
