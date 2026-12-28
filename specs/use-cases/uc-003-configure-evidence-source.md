# UC-003 Configure an evidence source

## User outcome

Configure an evidence source and map its identity to the company and review type.

## Flow and boundaries

The analyst supplies a source identity and its company and review-type mapping. ARI uses that mapping during normalization and attribution.

The first slice uses the predefined synthetic source mapping. Unassignable records stay outside the eligible scope.

## Traceability

- Functional constraints — [FC-001](../functional-constraints/README.md#fc-001-market-and-source-configuration), [FC-002](../functional-constraints/README.md#fc-002-import-and-normalization)
- Acceptance — [AC-02](../delivery-plan.md#proposed-pr-stack)
