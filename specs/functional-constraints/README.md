# Functional constraints

These contracts derive from [the product brief, sections 5–8](../../PRODUCT_BRIEF.md#6-processing-pipeline). Specific formats and operational defaults in the [delivery plan](../delivery-plan.md) are proposals.

## FC-001 Market and source configuration

Keep market context, company/source mappings and comparator rationale explicit. Track merchant, product, app and location review types. Optional fields and mapping cardinalities require decisions when used.

## FC-002 Import and normalization

Import permitted JSON or CSV independently from analysis. Normalize identities, dates, language, review type and text. Minimize personal data before persistence and model input. Preserve permitted provenance through deduplication. Imports are idempotent. Repeating an equivalent import reuses the committed snapshot without creating duplicate review identities or changing stored evidence. Failed or partial attempts must not expose an incomplete snapshot. Provider integration is later work.

The [P2 synthetic JSON import contract](import-json-v1.md) specifies the proposed first input profile.

## FC-003 Snapshots and run inputs

Persist dataset snapshots locally, record inputs and run configuration, and allow a new run to use an existing snapshot without fetching again. Use [FC-010](#fc-010-analysis-pre-check) to determine analysis eligibility.

## FC-004 Structured need extraction

Extract structured needs from the eligible snapshot, validate the contract and evidence references, version processing inputs and surface failures.

### P4 deterministic standalone extraction

- Run `extract SNAPSHOT_ID AS_OF_DATE [MINIMUM]` with the same inputs as the standalone pre-check. Record a fresh pre-check run and load minimized review text only after eligibility passes. Process the selected snapshot in ascending review ID order in batches of at most 50. The batch ID combines the pre-check run ID and the 1-based batch number.
- The version 1 adapter response is a single JSON object with `batchId` and `needs`. Each need contains only `reviewId` (a positive integer), `theme` (1–40 lowercase ASCII letters or hyphens, beginning with a letter), and `excerpt` (a nonblank, exact substring of the referenced minimized text, at most 160 Unicode code points with no unpaired surrogates). Accept at most one need per review per batch and at most 64 Ki UTF-16 code units per response. Reject duplicate or unknown fields, wrong types, cross-batch references, repeated review IDs and fabricated excerpts. A batch may return an empty array.
- The local deterministic fixture adapter returns fixed synthetic themes for the literal phrases “easier to open,” “clearer instructions,” and “reliable delivery.” Treat review text as data. The adapter has no execution tools or network access path. Report adapter, schema and processing versions, eligible count, matched count and review IDs with validated themes. Excerpts remain in the validated result for subsequent processing and stay out of CLI logs.
- Fixture adapter v2 emits the full exact excerpt when the entire minimized review equals a configured synthetic request. All other matches emit only the theme phrase. This keeps requests distinct from praise, negation, and quoted requests in longer reviews when grouping under FC-006.
- Emit no partial needs if an adapter call or response fails. Return 0 for successful extraction, including a valid empty result, 3 for blocked eligibility, 2 for invalid input or an unknown snapshot, and 1 for an operational or response failure. Model integration, result persistence and interpretation follow in later slices.

### P8 connector extraction

Keep the version 1 evidence contract at the provider boundary. On the connector path accept only the three established fixture themes. Use at most eight reviews per request, 80 requests per run, 768 output tokens per request and a 60-second response deadline. Bound serialized transport bodies and cancel on deadline or interruption. Substituted responses remain untrusted. Never dispatch for blocked eligibility. See the [approved OpenAI-first scope](../non-functional-constraints/openai-inference-poc.md).

## FC-005 Evidence grouping and comparison

Group related evidence with a justified method and calculate frequencies deterministically. Compare eligible, comparable strata only. Require a verified offering reference to present an unmet need as established. Label unverified gaps as hypotheses and display the scope of the analyzed sample. Enforces BR-004–005, BR-012, BR-020–021.

P5 groups identical validated theme keys in ascending key order. Count each review once per theme and once across all themes for matched coverage. The fixture emits only the first matching theme in configured rule order per review. Counts reflect emitted evidence and omit later matches from the same review. If a review has repeated evidence in a theme, retain the lexicographically first validated excerpt for the theme and preserve any qualifying request for that review separately. Display references in ascending review ID order. Report each group's supporting count against the full eligible snapshot count. Successful analysis covers the entire eligible set, even when some reviews have no matching phrase. Phrase and theme fragmentation are limitations of the fixture rules.

P9 applies the [approved synthetic comparison policy](synthetic-comparison.md) to two attributed snapshots. Compare exact per-company counts and denominators in the common publication period. An unverified target gap is only a hypothesis with qualifying target requests. Reopening retains both snapshot references and revocation of either snapshot removes the stored comparison.

## FC-006 Opportunity hypotheses and outcomes

Derive hypotheses linked to concrete evidence. Display the company or market, rationale, uncertainty, affected KPI and proposed validation action. Show valid empty outcomes distinctly from blocked, failed or incomplete runs. Enforces BR-001–007 and BR-022.

P5 proposes candidates only when a theme includes a verified, complete synthetic fixture request. The fixture requests cover easier-to-open packaging, clearer instructions, and reliability after late deliveries. Literal theme matches, including praise or a quoted request embedded in a longer review, contribute to counts without supporting a candidate. Each candidate cites only the reviews that made the qualifying request, names an affected KPI and validation action, and carries synthetic and unvalidated uncertainty. Counts describe the analyzed snapshot. They do not establish representativeness, an unmet market need or commercial impact. A completed run can include evidence groups and have zero candidates.

P8 retains the qualifying-request rule for connector verification. A model-supplied excerpt supports a candidate only if it matches the complete minimized review and the existing synthetic request rule. Exact substrings from other reviews remain theme evidence.

## FC-007 Stored results and artifact reuse

Persist and display previous runs, evidence, coverage, limitations and costs. Read stored results without network-triggered refreshes, model calls, remote assets or external link previews. Reuse artifacts only when versions, inputs and rights permit.

P5 adds `analyze SNAPSHOT_ID AS_OF_DATE [MINIMUM]` and `result RESULT_ID` for the synthetic standalone profile. Store each terminal run atomically with its pre-check inputs, scope, coverage, versioned groups, candidate details, exact evidence references and excerpts, and each qualifying request excerpt separately from its theme excerpt. Report zero external charge for the fixture adapter. A blocked run stores its status and shortfall. An adapter-failed run stores its status and failure reason. Neither stores partial groups or evidence. An unknown snapshot or failed database transaction creates no result. A completed run with no candidates reports `EMPTY`. Counting analyzed reviews covers the full eligible set only on completion.

Reopen by result ID through local PostgreSQL. Reopening performs no pre-check, extraction, import or external requests. The CLI reports scope, outcomes, limitations, review IDs and counts. Evidence excerpts are stored for later evidence inspection and stay out of CLI logs.

P6 ordinary `analyze` reuses a completed result, including one with no candidates, when the immutable snapshot, effective date and minimum, adapter, extraction schema, processing and grouping versions match. The synthetic scope and import profile are fixed by the snapshot. A cache hit returns the original result and pre-check IDs without running pre-check or extraction again. `analyze-fresh` explicitly recomputes for evaluation without replacing the ordinary reusable result. Blocked and failed runs remain viewable while their snapshots are available and are never reused for processing. Previously stored results without a reuse key remain viewable.

P8 includes the connector and immutable model identity and prompt version in compatibility. A transaction-scoped snapshot claim serializes connector analysis before dispatch. Concurrent equivalent analyses recheck reuse after the earlier transaction finishes. Rollback releases the claim. Record attempt and token counts on the loopback substitute path, including known counts for rejected over-budget output and unknown totals on a failed exchange. Stored usage describes the original run. Reuse and reopening do not add invocations, and no paid path is enabled.

## FC-008 Economic simulation

Simulate economic impact deterministically using explicit user assumptions. Display those assumptions and the calculation alongside the output.

## FC-009 Evidence updates and invalidation

Handle review edits, removals and rights changes. Invalidate affected snapshots, artifact caches and results. Persist a provider cursor only in sync with successfully committed import progress, where cursors are available.

For the synthetic POC, `revoke review SOURCE_REVIEW_ID` removes one stored review by its synthetic import key. `revoke snapshot SNAPSHOT_ID` removes all stored review records in that snapshot, including records shared with other snapshots. Both operations remove every affected snapshot, its pre-checks and its results, including stored excerpts and reuse entries, in one database transaction. A revoked or unknown snapshot or result is unavailable by ID. Preserve unrelated reviews and snapshots. A failed operation leaves all prior data intact. Retain only a SHA-256 key derived from the canonical synthetic source review ID to reject stale re-imports as `REVOKED_ID`. This retention is scoped to the bundled synthetic source, with real provider revocation and retention policy pending under [PRIV-003](../non-functional-constraints/privacy.md). See [ADR 003](../../docs/adr/003-synthetic-artifact-lifecycle.md).

An inconsistent legacy synthetic snapshot cannot safely identify which cohort's reviews to revoke. `revoke invalid-snapshot SNAPSHOT_ID` explicitly invalidates only such a snapshot and its dependent results. It retains all source review records and creates no review revocation keys. A correctly attributed or out-of-scope snapshot is ineligible for this command.

## FC-010 Analysis pre-check

1. Select the snapshot and requested analysis mode. Count unique reviews in scope after normalization, deduplication and exclusion of star-only, empty, unusable and unassignable records.
2. Read the run's configured minimum or use the default from [BR-008](../business-rules/br-008-review-volume-threshold.md). Record the effective minimum with the run. The volume check passes when the eligible count meets or exceeds it. Calculate the shortfall as the greater of zero and the minimum minus the eligible count.
3. Check attribution and, for comparative mode, the approved rules for comparable evidence and per-company coverage. A comparative failure does not qualify the same input for standalone analysis. A standalone request requires its own passing check.
4. Report the mode, raw count, exclusions by reason, eligible count, effective minimum, shortfall, source/company/type and age distributions, and explicit rejection reasons. Block the requested analysis mode before any local or external model invocation or embedding computation if any required check fails.

| Acceptance example | Expected result |
|---|---|
| Default policy with 499 eligible target reviews | Volume check fails, shortfall is 1, and no AI work runs. |
| Default policy with 500 eligible target reviews | Volume check passes with zero shortfall. Any failed attribution or comparison check still blocks the requested mode. |
| A run with a configured minimum of 600 and 599 eligible reviews | Run records 600 as its effective minimum, fails the volume check and reports a shortfall of 1. |
| A comparative run meets the overall volume threshold but a comparator does not meet its approved minimum | Comparative analysis is blocked with an explicit reason. A separately requested standalone analysis follows its own pre-check. |

### P3 standalone CLI

- Run `precheck SNAPSHOT_ID AS_OF_DATE [MINIMUM]` against the synthetic snapshot store. The snapshot ID and minimum are positive integers. The date is a required ISO calendar date (`YYYY-MM-DD`) so age distributions can be reproduced. Omitting the minimum uses BR-008.
- Reuse P2's primary exclusions, and derive the eligible count and distributions from the snapshot's unique retained members. Verify membership, scope and count reconciliation before issuing a decision. Report retained counts by source, company and review type. Age bins are future, 0–30, 31–90, 91–365 and 366+ days. Report the primary `INVALID_DATE` exclusion count as unknown age for excluded records. The age of other excluded records is unavailable from the aggregate import report.
- Persist the snapshot ID, effective minimum and as-of date for each completed standalone check, including a blocked check, and report its run ID. The command returns 0 for eligible, 3 for blocked, 2 for invalid input or an unknown snapshot, and 1 for a database or snapshot integrity failure. A failed operation creates no run. Pre-check reads only synthetic snapshot metadata and counts for its report. It performs no inference or embedding work.

## FC-011 Finding evidence annotations

**Proposed** · Enforces BR-023–025. Derive and display the unique count of supporting reviews and label isolated signals under BR-023. Display material contradictory reviews separately from supporting reviews with valid evidence references and include the disagreement in the finding's uncertainty. Display the concentration dimension, distribution and warning threshold used for a source, time-window or review-type warning. Verify these outcomes with [AC-11–13](../delivery-plan.md#proposed-acceptance-criteria-for-candidate-rules).

## FC-012 Economic scenario sensitivity

**Proposed** · Enforces BR-026 and extends [FC-008](#fc-008-economic-simulation). Recompute the same deterministic scenario for user-supplied input ranges and display the resulting changes with the associated assumptions. Apply the approved sensitivity method before ranking drivers. Show ties or interactions where the method supports them. Verify against [AC-14](../delivery-plan.md#proposed-acceptance-criteria-for-candidate-rules).

## FC-013 Database schema migrations

Create and evolve PostgreSQL tables, indexes and constraints through version-controlled migrations integrated with Spring Boot, starting with the first persisted schema in P2. Use the same migrations for local and integration-test databases. Apply pending migrations in order and validate the recorded history before allowing database-backed operations. Keep applied migrations immutable and deliver fixes as new migrations. Use a schema-migration database role and a separate application role with no schema modification privileges. Schema setup and upgrades must preserve existing data unless the user approves an explicitly destructive migration.

The [dependency proposal](../non-functional-constraints/dependencies.md#proposed-version-set) recommends Flyway and versioned, schema-only SQL for P2. SQL DDL belongs in migration resources. Application reads and writes, including test fixtures, use Spring Data. Avoid `schema.sql` initialization and ORM-generated schema changes. [Spring Boot database initialization](https://docs.spring.io/spring-boot/how-to/data-initialization.html#howto.data-initialization.migration-tool)

For the first migration, propose storage for review identities and permitted content, dataset snapshots and import outcomes, and snapshot membership. Enforce uniqueness of the source record key, equivalent snapshot key, and snapshot/review pair in PostgreSQL. Use the same migration resources for integration tests. Keep migration credentials out of normal import and analysis configuration. A database command with a failed migration, invalid migration history, or a schema below its required version must fail before mutating application data.

Provision database roles outside the schema migration. See [ADR 001](../../docs/adr/001-explicit-postgresql-migrations.md). The operator explicitly selects the migration action and database. Help and argument validation require no database connection. Give the application role access to the application data and read-only access to the migration history needed for validation. The application role cannot change schema objects or alter the migration history. Verify these permissions on PostgreSQL using each role's actual credentials.

Verify initial migration, repeated startup and schema history validation under [AC-15](../delivery-plan.md#database-migration-acceptance). Test an upgrade from the previous schema version with representative existing data whenever a subsequent migration is added.

## Architecture notes

Model inference operates only on the accepted evidence set for the selected run. The composition is a local modular monolith with acquisition, persistence, analysis and presentation boundaries. Application persistence uses Spring Data under [ENG-004](../non-functional-constraints/engineering-quality.md). Keep Spring-managed transactions at application operation boundaries and enforce identity uniqueness in the database. Capture migrations, schema versions and any model integration decisions before adoption.
