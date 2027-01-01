# ADR 003 · Reuse and revoke synthetic artifacts in PostgreSQL

[FC-007](../../specs/functional-constraints/README.md#fc-007-stored-results-and-artifact-reuse)
uses the stored standalone result as the reusable artifact. Its optional unique key binds immutable
snapshot identity, effective analysis inputs and the adapter, schema, processing and grouping
versions. A completed result is published with the key in one transaction. Explicit recomputation
writes a separate result without a key. Legacy results remain readable without key backfill.

[FC-009](../../specs/functional-constraints/README.md#fc-009-evidence-updates-and-invalidation)
uses PostgreSQL cascades and a review-delete trigger to remove dependent snapshots, pre-checks and
results atomically. Spring Data performs the application reads and writes. The trigger retains a
digest of the canonical synthetic record key so stale fixture files cannot reintroduce a revoked
review. Import and revocation use serializable transactions for overlapping reads and writes.
Only the migration-owned review-delete trigger can write revocation keys and cascade deletion of
populated snapshots. The application role can delete review rows and has a narrowly scoped view for
deleting empty synthetic snapshots. It can read revocation keys for import filtering.
The profile handles only synthetic reviews. Real source permissions, edited reviews and external
copies require separate policy and implementation.
