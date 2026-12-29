# ADR 001 · Apply PostgreSQL migrations explicitly

P2 uses Flyway's Spring Boot initializer and versioned SQL for [FC-013](../../specs/functional-constraints/README.md#fc-013-database-schema-migrations). The operator runs `migrate` with a dedicated role that owns the `ari` schema. The application role reads the migration history and reads or inserts data as needed for P2. It has no schema or migration-history write access.

Automatic migration from the normal CLI startup path would require an elevated credential in that process or couple application startup to privilege escalation. An explicit command keeps help usable offline and isolates the migration credential. The importer will check schema history using the application role before it starts a transaction.

Each physical checkout uses a separate Compose project. The shared legacy volume stays available for an explicit backup and restore, since the old project name does not identify which checkout owns its data.
