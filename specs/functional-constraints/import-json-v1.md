# P2 synthetic JSON import contract

**Status** · Validation and normalization implemented. Transactional CLI import follows in P2 for [UC-004](../use-cases/uc-004-import-reviews.md). This profile defines the first synthetic import under [FC-002](README.md#fc-002-import-and-normalization) and [FC-003](README.md#fc-003-snapshots-and-run-inputs). It uses the approved standalone scope and leaves real-data acquisition and source rights under [PRIV-001](../non-functional-constraints/privacy.md).

## Input and scope

The CLI accepts the path of a local UTF-8 JSON file. The Compose wrapper streams the file through standard input. The root object contains `schemaVersion` set to the integer `1` and a `reviews` array. The operator selects the configured synthetic target, review type and language through the import profile. The bundled profile maps `synthetic-store` to `fictitious-target` for merchant reviews in English (`en`). Treat record text and identifiers as input data. Optional fields may be omitted. An explicit JSON null is an unexpected structural type.

| Record field | Proposed contract |
|---|---|
| `sourceId` and `sourceReviewId` | Strings of at most 128 Unicode code points each after trimming. Both are required for an eligible record. The pair is the case-sensitive source record key. |
| `publishedOn` | Optional ISO calendar date in `YYYY-MM-DD` form. Missing or invalid dates make the record ineligible under this synthetic profile. Report these as unknown age. |
| `language` | Optional language tag. Canonicalize it before matching the profile's explicitly configured tag. Missing, invalid and mismatched tags make the record ineligible for this profile. |
| `text` | Optional string. Minimize it before persistence, normalize line endings and trim surrounding whitespace. After minimization, eligible text has at least one Unicode letter. |
| `rating` | Optional integer from 1 to 5 in this synthetic format. A record with a rating and no text is a star-only record. A rating cannot make a record eligible by itself. |
| `sourceUrl` | Optional source reference, up to 2,048 characters. Never resolve it during import. Retain only a permitted HTTP or HTTPS reference with no user information, query string or fragment. Discard invalid or disallowed references. |

First-slice safety limits are 10 MiB per file, 5,000 records and 16,384 Unicode code points per text field before normalization. Reject unsupported versions, malformed JSON, unknown or duplicate property names, unexpected structural types, ratings outside the declared range and exceeded safety limits for the whole file before exposing a snapshot. Missing or invalid source keys and quality failures on otherwise valid record objects are reported as record exclusions.

The synthetic profile removes control characters from text (except normalized line breaks and tabs) and redacts recognizable email addresses and telephone numbers. Source URLs must point to a reserved `.invalid` host. Reject identifiers containing control characters or unpaired UTF-16 surrogate values. This profile is approved for synthetic data.

## Identity, repeat imports and outcomes

- Count each input array element in the raw import count. Every element contributes exactly one primary outcome. For overlapping exclusions, use this precedence: missing or invalid source key, unmapped source or out-of-scope mapping, conflicting identity, duplicate identity, star-only, empty text, unusable text, invalid or missing date, invalid or mismatched language. A valid retained record is counted as eligible.
- Check conflicts across all records with the same source key before selecting a retained entry. Repeated copies with the same canonical review attributes count once. Distinct content, date or language under the same key is a conflict. Quarantine every conflicting incoming occurrence and report the count. If a previously committed source review conflicts with new input, keep the prior review and its snapshots intact. Treat a newly supplied or changed optional rating or URL as a conflict in this first profile so the importer has one deterministic policy. Revisit edits after a source supplies reliable ordering. Matching review text under different source keys alone is insufficient to merge records.
- Make eligible minimized reviews, permitted provenance, snapshot membership and the import report visible only after the database transaction commits. For this profile an equivalent import has the same scope, set of eligible minimized reviews, aggregate primary outcomes and import-profile version. Reuse its snapshot on retry. Build snapshot identity from the profile scope and version, sorted immutable review IDs, and primary outcome counts. Omit rejected raw text, identifiers and hashes from persistence. Maintain database uniqueness for source keys and equivalent snapshots. Report a failed transaction without a visible partial snapshot. A valid file may produce a snapshot with zero eligible reviews and a report that explains why.
- Keep P3's pre-check independent. Scope it to the selected snapshot and [BR-008](../business-rules/br-008-review-volume-threshold.md). Reuse the import report for raw counts and exclusions and check the recorded review set under the effective analysis policy. Record the date used for age bins as part of the pre-check so repeated calculations with the same inputs are reproducible.

## Verification for P2

Cover parsing, attribution, minimization, normalization and exclusion order with unit tests. Through the CLI and PostgreSQL migrated under [FC-013](README.md#fc-013-database-schema-migrations), verify that a repeated valid import reuses its snapshot, conflicting IDs leave stored evidence intact, a malformed file creates no snapshot, and a forced write failure creates no visible partial snapshot. Import fixture data through the application or Spring Data repositories. [AC-02](../delivery-plan.md#proposed-pr-stack) and [AC-15](../delivery-plan.md#database-migration-acceptance) own the acceptance gates.
