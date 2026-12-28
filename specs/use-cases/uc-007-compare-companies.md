# UC-007 Compare companies

## User outcome

Compare companies across eligible like-for-like evidence and see when comparisons are blocked.

## Flow and boundaries

The analyst requests a comparison. ARI verifies the applicable evidence scope, checks each company under the approved comparison policy and shows the analyzed groups and limitations.

ARI reports an explicit blocked comparison when the evidence is insufficient. A standalone request requires its own passing check.

## Traceability

- Business rules — [BR-012](../business-rules/br-012-comparable-evidence.md), [BR-013](../business-rules/br-013-visible-quality-limitations.md), [BR-020](../business-rules/br-020-offering-verification.md), [BR-021](../business-rules/br-021-sample-scope.md)
- Functional constraints — [FC-005](../functional-constraints/README.md#fc-005-evidence-grouping-and-comparison), [FC-010](../functional-constraints/README.md#fc-010-analysis-pre-check)
- Acceptance — [AC-09](../delivery-plan.md#proposed-pr-stack)
