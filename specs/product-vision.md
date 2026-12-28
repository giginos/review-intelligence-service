# Product vision

ARI helps management turn customer reviews and competitive evidence into testable business hypotheses. It treats revenue growth and improvement of existing operations as equally important. The initial audience is management of mid-sized e-commerce businesses. The domain can accommodate other industries and evidence types. The product supports decisions through traceable, repeatable analysis.

## POC scope

- Local, single-user, on-demand operation on a Mac mini M4 with 16 GB RAM. Demonstrate import, normalization, deduplication, deterministic pre-check, need extraction, evidence grouping, company comparison, opportunity hypotheses and traceable results.
- POC-001 targets KoRo in the German food and snack market. Seeberger and mymuesli are provisional partial comparators. Trustpilot and Trusted Shops are candidate sources. Source mapping, comparator relevance, availability and usage rights are open. Haribo is a possible later validation case.
- Aim for approximately 3,000 reviews, around 1,000 per company and at least two sources where permitted and available. See [BR-008](business-rules/br-008-review-volume-threshold.md) for the actual analysis gate. Five useful opportunities is aspirational. No defensible opportunity is a valid outcome.
- Assess a fixed dataset against a simple LLM-summary baseline using a manually reviewed reference sample. Measure evidence fidelity, usefulness, duplication, unsupported claims, cost and runtime. Market demand, willingness to pay and differentiation remain unvalidated.
- Public hosting, SaaS infrastructure, authentication, multi-tenancy, billing, Kubernetes, microservices, scheduled monitoring, ERP integration, complex UI, multi-agent orchestration and bespoke crawlers are outside the POC. ARI has no affiliation with the analyzed companies. Its working name, trademark and subdomain availability remain unverified.

The [delivery plan](delivery-plan.md) proposes a synthetic first slice before the comparative POC.
