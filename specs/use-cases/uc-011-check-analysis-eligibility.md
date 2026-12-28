# UC-011 Check analysis eligibility

## User outcome

Run a deterministic pre-check and inspect rejection reasons and shortfall.

## Flow and boundaries

The analyst selects a snapshot and analysis mode. ARI applies the mode-specific eligibility rules and reports the result, effective minimum, counts, shortfall and rejection reasons.

Volume sufficiency alone does not authorize comparison. A failed gate blocks AI for the requested mode.

## Traceability

- Business rules — [BR-008](../business-rules/br-008-review-volume-threshold.md), [BR-009](../business-rules/br-009-run-specific-review-minimum.md), [BR-010](../business-rules/br-010-pre-check-processing-gate.md), [BR-011](../business-rules/br-011-pre-check-report.md), [BR-012](../business-rules/br-012-comparable-evidence.md)
- Functional constraints — [FC-010](../functional-constraints/README.md#fc-010-analysis-pre-check)
- Acceptance — [AC-03, AC-09](../delivery-plan.md#proposed-pr-stack)
