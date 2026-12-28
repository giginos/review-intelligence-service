# ARI specifications

[PRODUCT_BRIEF.md](../PRODUCT_BRIEF.md) is the initial product baseline. This directory is the living record of confirmed requirements and pending proposals. Later confirmed requirements supersede historical proposals, including the requirement to use Spring Data access abstractions in place of plain Spring JDBC. Spring Data supplies bound query values. Draft criteria, exact technology choices and delivery boundaries remain proposals until approved. If confirmed requirements or implemented behavior disagree, resolve the conflict with the product owner and update the owning spec before changing behavior. Preserve the baseline brief and link the approved decision and rationale.

| Document | Owns |
|---|---|
| [Product vision](product-vision.md) | Audience, scope and POC success |
| [Domain model](domain-model.md) | Vocabulary and relationships |
| [Use cases](use-cases/README.md) | Index of individual UC specs with user outcomes, flows and acceptance links |
| [Business rules](business-rules/README.md) | Index of individual BR specs with functional constraints and approval status |
| [Functional constraints](functional-constraints/README.md) | Operation contracts and FC IDs |
| [Security](non-functional-constraints/security.md), [privacy](non-functional-constraints/privacy.md), [dependencies](non-functional-constraints/dependencies.md), [cost efficiency](non-functional-constraints/cost-efficiency.md), [AI reliability](non-functional-constraints/ai-reliability.md) | Cross-cutting requirements |
| [Engineering quality](non-functional-constraints/engineering-quality.md) | Current toolchain policy, KIS and SOLID, Spring abstractions, TDD and unit coverage |
| [Delivery plan](delivery-plan.md) | Proposed PR stack, acceptance criteria, pending decisions and risks |

Use the owning file for normative wording. Link each business rule to the functional constraint that realizes it, then trace that constraint to the applicable use cases, acceptance criteria and tests. Keep IDs in numeric order and preserve existing IDs when adding or moving entries. Mark proposed behavior until approved. When a decision changes a requirement, edit its owning file and affected criteria in the relevant PR stack. Use an ADR when alternatives or consequences need a durable explanation. Record delivery status against the relevant criteria only after verification.
