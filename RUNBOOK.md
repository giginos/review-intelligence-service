# ARI local runbook

The Make targets use this checkout’s `compose.yaml` and an empty Compose environment file. The scripts supply the generated database credential for each project.

## Requirements

Start Docker Desktop or a local Docker Engine with Docker Compose v2. Install GNU Make and OpenSSL on the host. The Compose workflow uses published image digests for Maven 3.10.3 with Corretto 25, the Corretto 25 runtime and PostgreSQL 18.7. Host Java and Maven are only needed for the non-Docker build. The local Git hook additionally requires Python 3.8 or newer on a POSIX system.

## Run the service

```sh
make run
make status
make logs
make stop
```

`make run` creates the local database credential on first use, starts PostgreSQL, waits for it to be healthy, builds the executable JAR image, and runs the CLI. With no command it prints CLI help and exits. PostgreSQL stays available in the background.

Use `make run ARGS=--help` to pass CLI arguments. Compose keeps the database port private. The explicit `dashboard` command publishes the UI on host loopback. `make status` shows the local project containers, `make logs` shows recent PostgreSQL logs, and `make stop` removes local containers and the project network while preserving database data in its named volume.

The generated database credential lives under the ignored `.ari-local/` directory. The Make workflow passes it to Compose for the duration of the relevant command. PostgreSQL receives it as a file in `/run/secrets`. Keep the local directory private and retain the credential alongside its database volume. The CLI container does not receive the database owner credential.

Each physical checkout uses its own Compose project and database volume. The former shared `ari-local_postgres_data` volume stays in Docker. If it contains data you need, back it up and explicitly restore it into the intended checkout before using that checkout for persistent work.

## Initialize the database schema

Run `make run` once to start PostgreSQL. Use `make status` to identify this checkout's PostgreSQL container. Open an administrator session with `docker exec -it <postgres-container> psql -U ari_owner -d ari` and provision the roles once. Select a different password for each role at the interactive prompts.

```sql
CREATE ROLE ari_migrator LOGIN;
CREATE ROLE ari_app LOGIN;
\password ari_migrator
\password ari_app
CREATE SCHEMA ari AUTHORIZATION ari_migrator;
GRANT USAGE ON SCHEMA ari TO ari_app;
```

Set `ARI_MIGRATION_URL` to `jdbc:postgresql://postgres:5432/ari` and inject `ARI_MIGRATION_PASSWORD` through private local configuration. In that environment, run `make run ARGS=migrate`. The migration command uses the `ari_migrator` role, checks the recorded history, and applies pending migrations. Rerunning the command validates the same history. Keep the migration credential out of normal application configuration. [FC-013](specs/functional-constraints/README.md#fc-013-database-schema-migrations)

## Import synthetic reviews

After migrating, set `ARI_DATABASE_URL` to `jdbc:postgresql://postgres:5432/ari` and inject `ARI_APP_PASSWORD` through private local configuration. The CLI uses the restricted `ari_app` role. Supply a UTF-8 file matching the [synthetic JSON profile](specs/functional-constraints/import-json-v1.md):

```sh
sh ops/compose.sh run import "/path/to/synthetic-reviews.json"
```

The Compose wrapper reads the file on the host and streams it to the CLI. The CLI logs the snapshot ID, raw and eligible counts, and nonzero exclusion counts through Java Util Logging. The default console handler writes to standard error. Repeating an equivalent import reuses its snapshot ID. A transaction conflict can be retried with the same input.

Import only synthetic feedback. The local filters cover ordinary email addresses and valid US national or supported international phone numbers. Remove unsupported contact details when preparing fixtures. Import profile version 2 produces new snapshots while existing snapshots stay readable. A re-import that changes normalized text for an existing source ID records `CONFLICTING_ID` and preserves the committed review and its snapshots. Use a disposable database when verifying changed fixture rules. Snapshot invalidation is planned under [P6](specs/delivery-plan.md#proposed-pr-stack).

## Check standalone analysis eligibility

Run `make run ARGS=migrate` to update an existing P2 database. Then use the application database configuration from the import step and a snapshot ID returned by import.

```sh
sh ops/compose.sh run precheck 42 2026-12-30
sh ops/compose.sh run precheck 42 2026-12-30 600
```

The date anchors the age distribution. Omit the minimum to use 500 eligible reviews. The command records the effective inputs with a run ID and logs the counts, exclusions, distributions and shortfall. Exit status 3 means the check completed and blocked analysis. Exit status 2 means invalid input or an unknown snapshot. Exit status 1 means the check could not complete. [FC-010](specs/functional-constraints/README.md#fc-010-analysis-pre-check)

## Extract structured needs

Use the same application database configuration and snapshot arguments. The command runs and records the standalone pre-check before it reads review text.

```sh
sh ops/compose.sh run extract 42 2026-12-30
```

The local fixture adapter recognizes a few fixed phrases. A successful run logs the adapter and schema versions and lists validated themes with review IDs. A result with zero needs is a success. The command logs neither review text nor excerpts. Exit status 3 reports blocked eligibility. Exit status 2 reports invalid input or an unknown snapshot. Exit status 1 reports an operational or adapter failure. [FC-004](specs/functional-constraints/README.md#fc-004-structured-need-extraction)

## Run and reopen standalone analysis

Apply the current schema with `make run ARGS=migrate`, then use the application database configuration from import.

```sh
sh ops/compose.sh run analyze 42 2026-12-30
sh ops/compose.sh run analyze-fresh 42 2026-12-30
sh ops/compose.sh run result 17
```

Use the result ID returned by analysis with `result`. The report lists coverage, evidence IDs, hypotheses, KPIs, validation actions and limitations. Reopening reads PostgreSQL without rerunning analysis. Equivalent `analyze` calls reuse a compatible completed result. Use `analyze-fresh` for a deliberate recomputation. Both analysis commands return 0 for completed or empty results, 3 for blocked eligibility, 2 for invalid input or an unavailable snapshot, and 1 for an adapter or database failure. `result` returns 0 for any available stored outcome, including blocked or failed runs, and 2 for invalid input or an unavailable result ID. [FC-007](specs/functional-constraints/README.md#fc-007-stored-results-and-artifact-reuse)

## View stored results in the dashboard

After migrating, provision the viewer once in the same administrator session described above.

```sql
CREATE ROLE ari_viewer LOGIN;
\password ari_viewer
GRANT USAGE ON SCHEMA ari TO ari_viewer;
```

Apply the restricted [viewer grants](src/main/resources/db/dashboard-grants.sql) as the database administrator.

```sh
docker exec -i <postgres-container> psql -U ari_owner -d ari -v ON_ERROR_STOP=1 < src/main/resources/db/dashboard-grants.sql
```

Set `ARI_DATABASE_URL` and inject `ARI_DASHBOARD_PASSWORD` through private local configuration. Start the dashboard in the foreground.

```sh
make run ARGS=dashboard
```

Open `http://127.0.0.1:8080/` and enter the result ID printed by analysis. The viewer reads stored results and evidence after restart using its own read-only database role. Use Docker Engine 28 or newer for host loopback publishing. When running the JAR directly, `dashboard` binds the process to loopback. In Compose, Docker handles the loopback publication to the dashboard container. [AC-07](specs/delivery-plan.md#proposed-pr-stack)

## Compare the fictional cohorts

Apply the current schema with `make run ARGS=migrate`. Import the fictional target as usual and import the fictional comparator from a separate version 1 file. Use distinct source review IDs across the files.

```sh
sh ops/compose.sh run import target-fixture.json
sh ops/compose.sh run import-comparator comparator-fixture.json
make run ARGS='compare 42 43 2026-12-30'
make run ARGS='comparison 7'
```

Use the snapshot IDs printed by the imports and the comparison ID printed by `compare`. Select **Comparison** in the dashboard to reopen that ID. The default minimum is 500 per company within their shared publication period. An optional final argument can raise that minimum. A blocked comparison records the reason and returns 3. Use a separate standalone command to analyze the target alone. [P9 comparison policy](specs/functional-constraints/synthetic-comparison.md)

## Revoke synthetic evidence

Use the application database configuration from import. Use the source review ID from the synthetic input file for individual revocation. Snapshot revocation removes every member review even when another snapshot shares it. Review revocation removes only the chosen review.

```sh
sh ops/compose.sh run revoke review synthetic-record-12
sh ops/compose.sh run revoke snapshot 42
```

Affected snapshots, pre-checks and results become unavailable. Stale input using a revoked synthetic identity reports `REVOKED_ID`. Revocation returns 0 on success, 2 for invalid input or missing evidence, 75 for a retryable database conflict, and 1 for an operational failure. [FC-009](specs/functional-constraints/README.md#fc-009-evidence-updates-and-invalidation)

For a legacy synthetic snapshot with misattributed members, `make run ARGS='revoke invalid-snapshot 42'` removes the snapshot and its dependent results while retaining the review records. Use the existing review command to revoke an individual review by its source ID.

## Integration tests in Docker

```sh
make integration-test
```

The target creates a unique Compose project and a temporary database credential for each run. It starts and waits for PostgreSQL, confirms a password-authenticated connection, then runs `mvn clean verify` in the Maven/Corretto container. That runs the unit suite, the packaged CLI integration suite, and the unit-only line coverage gate. The exit code reflects the verification result. The target removes its temporary project, data volume, and project-built test images on both success and failure and does not touch the persistent local database.

The Java integration suite exercises the packaged CLI and uses independently authenticated migration and application roles to verify repository persistence and schema permissions. It checks repeat migration after restart and rejection of an invalid migration checksum.

The P8 connector integration test uses a credential-free OpenAI Responses substitute on loopback. It imports 500 synthetic reviews and checks precheck, provider batching, stored evidence and usage, cache reuse, and reopening through the packaged CLI and dashboard HTTP endpoint. Run this with the same `make integration-test` target. No OpenAI key is needed. The regular analysis CLI still runs the deterministic fixture. [AC-08](specs/delivery-plan.md#proposed-pr-stack)

The [local Git hook](README.md#local-commit-checks) runs this target against a temporary copy of the staged files. Docker must be running when committing with the hook enabled.

## Troubleshooting

- If Docker is unreachable, start Docker Desktop and verify `docker compose version` and `docker info`.
- If PostgreSQL fails its startup check, run `make logs`. The PostgreSQL 18 volume is mounted at `/var/lib/postgresql`. Use a reviewed upgrade procedure when moving an existing database across major versions.
- If tests fail, inspect the Maven output before rerunning `make integration-test`. Each retry provisions a clean database.
- Review the image links and update pinned digests through dependency review when a patch is available. [Maven image](https://hub.docker.com/_/maven) · [Corretto image](https://hub.docker.com/_/amazoncorretto) · [PostgreSQL image](https://hub.docker.com/_/postgres)
