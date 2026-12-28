# Aikanet Review Intelligence (ARI)

**Status:** Initial product brief for Codex · 28 December 2026  
**Scope:** Local proof of concept (POC), with potential future commercial use  
**Repository:** `aikanet-review-intelligence`  
**Proposed Java package:** `de.aikanet.reviews`  
**Proposed Maven artifact:** `review-intelligence`

## 1. Product vision

Turning customer reviews into business opportunities.

ARI transforms customer feedback and competitive market evidence into actionable, evidence-based business hypotheses. It addresses revenue growth and optimization of existing business equally: unmet needs, new products and services, customer retention, conversion, operational friction and avoidable costs.

The initial audience is management of mid-sized e-commerce businesses (CEO, COO, CPO, CMO and Head of E-Commerce). The domain must not be restricted to e-commerce. Reviews are the primary evidence source, not the product's ultimate purpose. Other evidence types may be added later.

ARI is not a review platform, generic chatbot, SEO analyzer or automated decision maker. Its value proposition is systematic, reproducible, traceable analysis beyond a one-off LLM summary. Market demand, willingness to pay and differentiation remain unvalidated.

## 2. POC scope and success criteria

- Local, single-user, on-demand execution. No public deployment is required.
- Demonstrate an end-to-end pipeline: import, normalize, deduplicate, pre-check, extract needs, group evidence, compare companies, derive opportunities and display traceable results.
- Initial validation target: 3,000 reviews, approximately 1,000 per company, across at least two sources if permitted and available. These are targets, not verified availability.
- Demonstrate repeatable analysis of a fixed dataset and compare against a simple LLM-summary baseline. Assess evidence fidelity, usefulness, duplication, unsupported claims, cost and runtime. Use a small manually reviewed reference sample.
- Aim for several genuinely useful opportunities (five is an aspirational target, never a quota). Zero defensible opportunities is a valid result.
- Proposed total external experiment budget: EUR 30. No recurring subscriptions or paid calls without explicit authorization. Budget is a ceiling, not a spending target.
- Out of scope: public hosting, SaaS infrastructure, authentication, multi-tenancy, billing, Kubernetes, microservices, scheduled monitoring, ERP integration, complex UI, multi-agent orchestration and bespoke crawlers.

## 3. Initial validation case

POC-001: German food and snack market. Target company: KoRo. Provisional comparators: Seeberger and mymuesli (partial rather than necessarily direct competitors). Initial candidate sources: Trustpilot and Trusted Shops. Haribo is a possible later validation case for a different distribution model.

Do not seed the analysis with expected findings. Do not present illustrative results as real findings. Do not use employer data, credentials or code. Verify source identities, review availability, comparator relevance, provider terms, privacy and storage/processing rights before collecting real data. Public visibility alone is not permission. If rights are unclear, use synthetic or explicitly authorized data. No claim of affiliation with the analyzed companies.

## 4. Use cases

| ID | Use case |
|---|---|
| UC-001 | Create an analysis target and market context |
| UC-002 | Add and classify comparators |
| UC-003 | Configure evidence sources and source identities |
| UC-004 | Import reviews (JSON/CSV first; provider APIs later) |
| UC-005 | Extract structured customer needs and problems |
| UC-006 | Group semantically related needs and supporting evidence |
| UC-007 | Compare companies using sufficiently comparable evidence |
| UC-008 | Derive evidence-based business opportunity hypotheses |
| UC-009 | Inspect supporting evidence, uncertainty and limitations |
| UC-010 | Simulate economic impact using explicit assumptions |
| UC-011 | Run deterministic data sufficiency pre-check |
| UC-012 | Reuse stored datasets and processing results; inspect previous runs |

## 5. Conceptual domain

Company, Comparator relationship, DataSource, Review/Evidence, Dataset snapshot, CustomerNeed, EvidenceCluster, BusinessOpportunity, AnalysisRun, ProcessingArtifact and CostRecord are candidate concepts, not mandated database tables. Preserve provenance and distinguish merchant, product, app and location reviews. A BusinessOpportunity is a hypothesis linked to evidence, relevant company/market, rationale, uncertainty, proposed validation action and affected KPIs. Separate observed facts from interpretations and assumptions.

## 6. Processing pipeline

1. Import authorized JSON/CSV or explicitly approved provider data. Candidate providers: Apify, Outscraper; DataForSEO deferred. Prefer REST APIs over SDKs. No provider is selected or validated yet.
2. Normalize source identities, review identifiers, dates, language, review type and text. Minimize personal data before persistence and model submission. Deduplicate within and across sources; preserve provenance and avoid merging distinct reviews merely because wording is similar.
3. Persist an eligible dataset snapshot locally. Run the deterministic pre-check before any paid or local LLM analysis or embedding computation.
4. Extract structured customer needs from untrusted text with a schema-validated LLM response. Record evidence identifiers and processing versions.
5. Group needs using a justified simple method; embeddings/pgvector are optional if they demonstrably help. Calculate counts deterministically using unique review identifiers and explicit denominators.
6. Compare like-for-like evidence and identify possible gaps. Existing company offerings must be verified before asserting an unmet need; reviews alone do not prove an offering is absent. Mark unverified gaps as hypotheses. Do not equate frequency with commercial impact or extrapolate to all customers.
7. Generate evidence-linked opportunities and validation suggestions. Economic simulations use deterministic code and user-supplied assumptions; no fabricated business metrics or guaranteed savings.
8. Persist results and render a simple dashboard with source references, coverage, limitations and costs.

## 7. Business rules

| ID | Rule |
|---|---|
| BR-001 | Every opportunity must link to concrete supporting evidence. |
| BR-002 | Distinguish facts, assumptions and hypotheses. |
| BR-003 | Never invent economic metrics. |
| BR-004 | Duplicate reviews must not distort counts. |
| BR-005 | Frequency is not automatically economic relevance. |
| BR-006 | Never manufacture opportunities to meet a quota. |
| BR-007 | No defensible opportunity is a valid outcome. |
| BR-008 | Full analysis requires at least 500 unique usable text reviews in total by default. |
| BR-009 | The minimum is configurable and recorded per run. |
| BR-010 | Failed pre-check blocks AI analysis. |
| BR-011 | Pre-check provides explicit rejection reasons and counts. |
| BR-012 | Comparative claims require sufficient comparable evidence per company. |
| BR-013 | Quality limitations must be visible in results. |
| BR-014 | Reuse previously imported reviews where storage rights permit. |
| BR-015 (retired) | Import idempotency is owned by [FC-002](specs/functional-constraints/README.md#fc-002-import-and-normalization). |
| BR-016 | Prefer incremental imports where supported and permitted. |
| BR-017 | Data acquisition and analysis must be independently executable. |
| BR-018 | Reuse valid processing artifacts when relevant inputs are unchanged. |
| BR-019 | Viewing stored results must not trigger external API calls. |

### Data sufficiency pre-check

Count only unique, usable text reviews after normalization and deduplication. Exclude star-only, empty, unusable or unassignable records. Report raw count, exclusions by reason, eligible count, shortfall, source/company/type distribution and age distribution. Check target attribution and comparability. Define explicit deterministic quality criteria in specs; per-company minimums and freshness rules remain open and must not be silently invented. If comparative evidence is insufficient, block comparative analysis; any standalone analysis requires its own passing check. The 500 threshold is a product rule, not statistical proof of representativeness. A cheap availability/volume check before paid retrieval is optional, dependent on provider metadata. No paid retrieval merely to satisfy a quota without approval.

## 8. Persistence and cost efficiency

Use local persistent storage, subject to source-specific retention, deletion and licensing obligations. Candidate fields: source and external ID, permitted original/minimized text, normalized text, rating, publication and retrieval dates, source URL, content hash, company/product association, provenance and dataset membership. Store extracted needs, embeddings if used, run metadata, evidence links and results. Do not retain prohibited data. Define deletion and cache invalidation behavior.

Keep three operations separate: Fetch Reviews (provider costs possible), Run Analysis (LLM costs possible), View Results (no external calls). Explicitly support reanalysis of an existing snapshot without fetching again. Track last successful import and provider cursor where supported. Handle edits, deletions, retries and partial failures without double-counting or unnecessary paid requests.

Cache processing artifacts using all relevant inputs: content/dataset hash, model/provider and model version, prompt version, schema version, processing configuration and relevant algorithm version. Invalidate when inputs change; do not assume a model alias is immutable. Record token usage and provider usage where available, with estimated vs actual cost distinguished.

| ID | Constraint |
|---|---|
| COST-001 | Reuse acquired data within permitted retention limits. |
| COST-002 | Avoid redundant LLM calls. |
| COST-003 | Reuse compatible embeddings. |
| COST-004 | External calls and estimated costs must be traceable. |
| COST-005 | Prefer deterministic algorithms where sufficient. |
| COST-006 | Configurable external-service budget limits; fail closed when cost cannot be bounded without approval. |
| COST-007 | Paid operations require explicit authorization; no hidden automatic paid retries. |
| COST-008 | Support local processing where technically appropriate. |

## 9. Architecture and technology guardrails

Modular monolith, local first, minimal dependencies, simple boundaries between acquisition, persistence, analysis and presentation. Prefer standard Java and official Spring components. Proposed stack: Java, Spring Boot, Spring Web MVC, Spring Validation, Spring JDBC, RestClient, Jackson, Spring AI, PostgreSQL, Thymeleaf and native JavaScript, Docker Compose, Spring Boot Test. pgvector and Actuator only when justified. Ollama locally and OpenAI API optionally via replaceable model integration; API billing is separate from ChatGPT. No specific versions selected: verify supported compatible releases and security status before proposing them. JDBC vs JPA and exact frontend/storage details are proposals, not final decisions. Avoid Lombok, MapStruct, additional orchestration frameworks, vendor SDKs and frontend frameworks unless justified and approved. Do not introduce speculative abstractions.

## 10. Security, privacy and AI reliability

| ID | Constraint |
|---|---|
| SEC-001 | Document justification for new dependencies. |
| SEC-002 | Never execute LLM-generated code dynamically. |
| SEC-003 | Treat external text as untrusted data; defend against prompt injection. |
| SEC-004 | Validate structured LLM output and evidence references; reject unsupported or malformed output. |
| SEC-005 | Never expose secrets to LLMs, logs or version control. |
| SEC-006 | Analysis LLM has no executable tools or network privileges. |
| SEC-007 | Bound external HTTP access, timeouts, response sizes and retries; prevent SSRF and unsafe redirects. |
| SEC-008 | Minimize personal data before processing; avoid sensitive data; assess lawful basis, retention and provider transfers. |
| SEC-009 | Check direct/transitive dependencies for known CVEs regularly. |
| SEC-010 | Coding agents must not add dependencies without explicit approval. |

Use local-only binding by default; no public exposure. Escape untrusted content in UI, use parameterized SQL, keep credentials outside repository and use least privilege. Treat model output as untrusted. Do not send unnecessary raw review data to external LLMs. Record limitations and model failures; never silently fabricate missing results. Test prompt-injection attempts, malformed imports and outputs, invalid evidence links, pre-check boundaries and cost guards.

## 11. Dependency and license management

| ID | Constraint |
|---|---|
| DEP-001 | Prefer standard Java and official Spring components. |
| DEP-002 | Document rationale and alternatives for each new dependency. |
| DEP-003 | Verify license obligations before integration. |
| DEP-004 | Include transitive dependencies and build/Maven plugins. |
| DEP-005 | Assess commercial use, distribution, notices and compatibility. |
| DEP-006 | Review maintenance status and known vulnerabilities. |
| DEP-007 | Obtain explicit user approval before introducing dependencies. |
| DEP-008 | Make an SBOM producible using an approved approach. |

Prefer Apache-2.0, MIT and BSD; assess MPL/LGPL individually, GPL/AGPL particularly carefully, and proprietary licenses individually. Unknown license: do not integrate. These are screening preferences, not legal conclusions. Verify exact artifact/version and license texts, including model weights, container images and provider/data terms where relevant. Document evidence, obligations and unresolved questions. Do not claim that a vulnerability scan or permissive license guarantees safety. Consider Dependabot if hosted on GitHub; no extra runtime dependency required. No dependency or plugin versions have been approved yet.

## 12. Spec-driven development (SDD)

Proposed repository structure:

```text
PRODUCT_BRIEF.md
README.md
AGENTS.md
specs/
  product-vision.md
  domain-model.md
  use-cases/
  business-rules/
  functional-constraints/
  non-functional-constraints/
    security.md
    privacy.md
    dependencies.md
    cost-efficiency.md
    ai-reliability.md
docs/adr/
src/
```

Specs are maintained alongside code. Use stable IDs and trace acceptance criteria/tests to rules. Clarify material ambiguity before implementation; update specs before changing behavior and keep specs, tests and implementation synchronized. Use small independently reviewable changes (stacked PRs where useful). No unrelated refactoring. Document decisions and alternatives in ADRs when warranted. Test deterministic rules, including 499/500 eligible reviews, duplicate/star-only exclusion, insufficient comparator data, idempotency, cache invalidation, no AI calls after failed pre-check and no external calls when viewing results. Small synthetic fixtures are acceptable for unit tests; do not weaken the production threshold for a demo.

## 13. Initial assignment to Codex — planning only

1. Inspect the repository and existing instructions without overwriting user work. Read this brief in full.
2. Propose a minimal SDD structure and draft `AGENTS.md`, product vision, use cases, business rules and functional/non-functional constraints. Preserve confirmed requirements and explicitly mark proposals/open questions. Ask for clarification where necessary.
3. Propose a minimal compatible dependency set with exact versions, license/security evidence and alternatives. Do not add dependencies or initialize a build before explicit approval. Do not assume network access or verified current versions.
4. Propose the smallest vertical slice using synthetic/authorized JSON or CSV, local persistence, deterministic pre-check, structured analysis and simple results. Include test strategy, cost guardrails and acceptance criteria. Separate provider integration into a later spike.
5. Present a staged implementation plan and reviewable change boundaries. Stop for user approval before implementation, paid API calls, account creation, external data collection or deployment. Do not create credentials or commit secrets.

## 14. Open decisions and validation blockers

- Verify review access, source/provider terms, storage rights, privacy and commercial reuse before real collection. Confirm data-provider pricing and delta support; no subscriptions assumed.
- Confirm target/comparator source mappings and actual eligible review volumes; define per-company minimums, age/source quality thresholds and language scope.
- Decide exact Java/Spring versions, approved dependencies, database migration approach, whether embeddings/pgvector are needed, model choice and evaluation method.
- Define cost estimation and hard-stop behavior, cache retention and deletion policies, and safe handling of model/provider errors.
- Validate actual business usefulness and baseline comparison; no commercial demand or revenue claims yet.
- Product name Aikanet Review Intelligence is an internal working name; trademark clearance and subdomain availability are not verified.

**End of brief.**
