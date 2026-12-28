# UC-004 Import reviews

## User outcome

Import authorized review files and inspect the persisted snapshot and import outcomes.

## Flow and boundaries

The analyst provides an authorized review file. ARI validates, minimizes and normalizes records, deduplicates them and persists the snapshot and import report.

JSON is first. The [proposed P2 import contract](../functional-constraints/import-json-v1.md) defines the document shape, limits and identity handling. Import failures surface without exposing a partial snapshot. Retrying the same import follows [FC-002](../functional-constraints/README.md#fc-002-import-and-normalization).

## Traceability

- Business rules — [BR-014](../business-rules/br-014-permitted-review-reuse.md), [BR-016](../business-rules/br-016-incremental-imports.md), [BR-017](../business-rules/br-017-independent-acquisition-and-analysis.md)
- Functional constraints — [FC-002](../functional-constraints/README.md#fc-002-import-and-normalization), [FC-003](../functional-constraints/README.md#fc-003-snapshots-and-run-inputs)
- Acceptance — [AC-02](../delivery-plan.md#proposed-pr-stack)
