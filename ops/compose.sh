#!/bin/sh
set -eu

# Preserve trailing newlines in checkout paths.
path_end='
.'
invocation_with_sentinel=$(pwd -P && printf .)
invocation_directory=${invocation_with_sentinel%"$path_end"}
script_directory=$(dirname "$0" && printf .)
CDPATH= cd "${script_directory%"$path_end"}/.."
root_with_sentinel=$(pwd -P && printf .)
root=${root_with_sentinel%"$path_end"}
umask 077

compose() {
    set -- --project-name "$project" --project-directory "$root" --file "$root/compose.yaml" --env-file /dev/null "$@"
    if [ -f "$ARI_DB_PASS_FILE" ]; then
        ARI_DB_PASS="$(cat "$ARI_DB_PASS_FILE")" docker compose "$@"
    else
        docker compose "$@"
    fi
}

local_state_directory() {
    directory="$root/.ari-local"
    if [ -L "$directory" ]; then
        printf '%s\n' 'Refusing to use a symlink for local Docker state.' >&2
        return 1
    fi
    mkdir -p "$directory"
    chmod 700 "$directory"
}

prepare_local_secret() {
    local_state_directory
    if [ -L "$ARI_DB_PASS_FILE" ]; then
        printf '%s\n' 'Refusing to use a symlink for local database credentials.' >&2
        return 1
    fi
    if [ ! -s "$ARI_DB_PASS_FILE" ]; then
        temporary=$(mktemp "$directory/postgres-pass.XXXXXX")
        trap 'rm -f "$temporary"' EXIT
        openssl rand -hex 32 > "$temporary"
        ln "$temporary" "$ARI_DB_PASS_FILE" 2>/dev/null || test -s "$ARI_DB_PASS_FILE"
        rm -f "$temporary"
        trap - EXIT
    fi
}

start_postgres() {
    compose up -d --wait --wait-timeout 60 postgres
}

cleanup_test_project() {
    result=$?
    trap - EXIT
    if ! compose down --volumes --remove-orphans --rmi local >&2 && [ "$result" -eq 0 ]; then
        result=1
    fi
    rm -rf "$test_directory"
    exit "$result"
}

action=$1
shift
checkout_digest=$(printf '%s' "$root" | openssl dgst -sha256 -r)
project="ari-local-$(printf '%.16s' "$checkout_digest")"
ARI_DB_PASS_FILE="$root/.ari-local/postgres-password"
export ARI_DB_PASS_FILE

case "$action" in
    run)
        prepare_local_secret
        start_postgres
        if [ "$#" -eq 1 ] && [ "$1" = migrate ]; then
            compose run --build --no-deps --rm -e ARI_MIGRATION_URL -e ARI_MIGRATION_PASSWORD service "$@"
        elif [ "$#" -eq 1 ] && [ "$1" = dashboard ]; then
            compose run -T --build --no-deps --rm --publish 127.0.0.1:8080:8080 \
                -e ARI_DATABASE_URL -e ARI_DASHBOARD_PASSWORD service dashboard --container
        elif [ "$#" -eq 2 ] && { [ "$1" = import ] || [ "$1" = import-comparator ]; }; then
            input_file="$2"
            case "$input_file" in
                /*) ;;
                *) input_file="$invocation_directory/$input_file" ;;
            esac
            if [ ! -f "$input_file" ]; then
                printf '%s\n' 'Import requires a regular JSON file.' >&2
                exit 2
            fi
            compose run -T --build --no-deps --rm -e ARI_DATABASE_URL -e ARI_APP_PASSWORD \
                service "$1" - < "$input_file"
        elif [ "$#" -gt 0 ] && { [ "$1" = precheck ] || [ "$1" = extract ] ||
                                [ "$1" = analyze ] || [ "$1" = analyze-fresh ] ||
                                [ "$1" = result ] || [ "$1" = revoke ] ||
                                [ "$1" = compare ] || [ "$1" = comparison ]; }; then
            compose run -T --build --no-deps --rm -e ARI_DATABASE_URL -e ARI_APP_PASSWORD service "$@"
        else
            compose run --build --no-deps --rm service "$@"
        fi
        ;;
    integration-test)
        project="ari-test-$(openssl rand -hex 8)"
        local_state_directory
        test_directory=$(mktemp -d "$directory/test.XXXXXX")
        ARI_DB_PASS_FILE="$test_directory/postgres-password"
        trap cleanup_test_project EXIT
        trap 'exit 1' HUP INT TERM
        openssl rand -hex 32 > "$ARI_DB_PASS_FILE"
        start_postgres
        ARI_TEST_MIGRATOR_PASS=$(openssl rand -hex 32)
        ARI_TEST_APP_PASS=$(openssl rand -hex 32)
        ARI_TEST_VIEWER_PASS=$(openssl rand -hex 32)
        export ARI_TEST_MIGRATOR_PASS ARI_TEST_APP_PASS ARI_TEST_VIEWER_PASS
        compose exec -T -e ARI_TEST_MIGRATOR_PASS -e ARI_TEST_APP_PASS -e ARI_TEST_VIEWER_PASS postgres sh -ec '
            PGPASSWORD=$(cat "$POSTGRES_PASSWORD_FILE")
            export PGPASSWORD
            exec psql -h postgres -U "$POSTGRES_USER" -d "$POSTGRES_DB" -w -v ON_ERROR_STOP=1
        ' < "$root/ops/test-db-roles.sql"
        compose run --build --no-deps --rm -e ARI_TEST_MIGRATOR_PASS -e ARI_TEST_APP_PASS -e ARI_TEST_VIEWER_PASS tests
        ;;
    stop) compose down ;;
    status) compose ps --all ;;
    logs) compose logs --tail 100 postgres ;;
    *)
        printf 'Unknown Compose action: %s\n' "$action" >&2
        exit 2
        ;;
esac
