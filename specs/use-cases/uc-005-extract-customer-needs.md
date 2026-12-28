# UC-005 Extract customer needs

## User outcome

Extract structured needs with review references after the deterministic gate passes.

## Flow and boundaries

The analyst runs analysis from an existing snapshot. After the requested mode passes its pre-check, ARI extracts structured needs from the accepted evidence set and validates review references.

A failed check blocks extraction. Malformed or out-of-scope model output follows FC-004 and the AI reliability requirements.

## Traceability

- Business rules — [BR-008](../business-rules/br-008-review-volume-threshold.md), [BR-009](../business-rules/br-009-run-specific-review-minimum.md), [BR-010](../business-rules/br-010-pre-check-processing-gate.md), [BR-011](../business-rules/br-011-pre-check-report.md)
- Functional constraints — [FC-004](../functional-constraints/README.md#fc-004-structured-need-extraction), [FC-010](../functional-constraints/README.md#fc-010-analysis-pre-check)
- Acceptance — [AC-03, AC-04](../delivery-plan.md#proposed-pr-stack)
