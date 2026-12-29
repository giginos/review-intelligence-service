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

`make run` creates the local database credential on first use, starts PostgreSQL, waits for it to be healthy, builds the executable JAR image, and runs the CLI. This bootstrap slice prints CLI help and exits. PostgreSQL stays available in the background. Later persistence work will connect the CLI to PostgreSQL and apply [versioned migrations](specs/functional-constraints/README.md#fc-013-database-schema-migrations).

Use `make run ARGS=--help` to pass CLI arguments. Compose does not publish an application or database port. `make status` shows the local project containers, `make logs` shows recent PostgreSQL logs, and `make stop` removes local containers and the project network while preserving database data in its named volume.

The generated database credential lives under the ignored `.ari-local/` directory. The Make workflow passes it to Compose for the duration of the relevant command. PostgreSQL receives it as a file in `/run/secrets`. Keep the local directory private and retain the credential alongside its database volume. The CLI container does not receive the database owner credential. The first persistence slice will configure separate application and migration roles.

## Integration tests in Docker

```sh
make integration-test
```

The target creates a unique Compose project and a temporary database credential for each run. It starts and waits for PostgreSQL, confirms a password-authenticated connection, then runs `mvn clean verify` in the Maven/Corretto container. That runs the unit suite, the packaged CLI integration suite, and the unit-only line coverage gate. The exit code reflects the verification result. The target removes its temporary project, data volume, and project-built test images on both success and failure and does not touch the persistent local database.

The current Java integration tests exercise the packaged CLI. Database repository and migration tests are planned for P2 and will use the same Docker workflow.

The [local Git hook](README.md#local-commit-checks) runs this target against a temporary copy of the staged files. Docker must be running when committing with the hook enabled.

## Troubleshooting

- If Docker is unreachable, start Docker Desktop and verify `docker compose version` and `docker info`.
- If PostgreSQL fails its startup check, run `make logs`. The PostgreSQL 18 volume is mounted at `/var/lib/postgresql`. Use a reviewed upgrade procedure when moving an existing database across major versions.
- If tests fail, inspect the Maven output before rerunning `make integration-test`. Each retry provisions a clean database.
- Review the image links and update pinned digests through dependency review when a patch is available. [Maven image](https://hub.docker.com/_/maven) · [Corretto image](https://hub.docker.com/_/amazoncorretto) · [PostgreSQL image](https://hub.docker.com/_/postgres)
