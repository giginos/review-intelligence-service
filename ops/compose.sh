#!/bin/sh
set -eu

CDPATH= cd "$(dirname "$0")/.."
root=$(pwd -P)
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
project=ari-local
ARI_DB_PASS_FILE="$root/.ari-local/postgres-password"
export ARI_DB_PASS_FILE

case "$action" in
    run)
        prepare_local_secret
        start_postgres
        compose run --build --no-deps --rm service "$@"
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
        compose exec -T postgres sh -ec '
            PGPASSWORD=$(cat "$POSTGRES_PASSWORD_FILE")
            export PGPASSWORD
            exec psql -h postgres -U "$POSTGRES_USER" -d "$POSTGRES_DB" -w -c "\conninfo"
        '
        compose run --build --no-deps --rm tests
        ;;
    stop) compose down ;;
    status) compose ps --all ;;
    logs) compose logs --tail 100 postgres ;;
    *)
        printf 'Unknown Compose action: %s\n' "$action" >&2
        exit 2
        ;;
esac
