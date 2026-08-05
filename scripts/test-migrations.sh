#!/usr/bin/env bash
set -euo pipefail

REPOSITORY_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DOCKER_CONTEXT="${DOCKER_CONTEXT:-default}"
POSTGRES_IMAGE="${POSTGRES_IMAGE:-postgres:15-alpine}"
TEST_SUFFIX="$$"
TEST_NETWORK="rdf-migration-test-${TEST_SUFFIX}"
TEST_DATABASE_CONTAINER="rdf-migration-db-${TEST_SUFFIX}"
MIGRATION_DIRECTORY="${REPOSITORY_ROOT}/apps/api/src/main/resources/db/migration"

cleanup() {
    docker --context "${DOCKER_CONTEXT}" stop "${TEST_DATABASE_CONTAINER}" >/dev/null 2>&1 || true
    docker --context "${DOCKER_CONTEXT}" network rm "${TEST_NETWORK}" >/dev/null 2>&1 || true
}
trap cleanup EXIT

docker --context "${DOCKER_CONTEXT}" network create "${TEST_NETWORK}" >/dev/null
docker --context "${DOCKER_CONTEXT}" run --rm -d \
    --name "${TEST_DATABASE_CONTAINER}" \
    --network "${TEST_NETWORK}" \
    -e POSTGRES_DB=postgres \
    -e POSTGRES_USER=rdf \
    -e POSTGRES_PASSWORD=rdf-local \
    "${POSTGRES_IMAGE}" >/dev/null

for _ in {1..30}; do
    if docker --context "${DOCKER_CONTEXT}" exec "${TEST_DATABASE_CONTAINER}" \
        pg_isready -U rdf -d postgres >/dev/null 2>&1; then
        break
    fi
    sleep 1
done
docker --context "${DOCKER_CONTEXT}" exec "${TEST_DATABASE_CONTAINER}" \
    pg_isready -U rdf -d postgres >/dev/null

for migration in V1__initial_schema.sql V2__seed_local_workspace.sql \
    V3__semantic_governance_rearchitecture.sql V4__semantic_governance_constraints.sql; do
    docker --context "${DOCKER_CONTEXT}" cp \
        "${MIGRATION_DIRECTORY}/${migration}" \
        "${TEST_DATABASE_CONTAINER}:/tmp/${migration}"
done

apply_sql() {
    local database_name="$1"
    shift
    docker --context "${DOCKER_CONTEXT}" exec "${TEST_DATABASE_CONTAINER}" \
        psql -U rdf -d "${database_name}" -v ON_ERROR_STOP=1 -1 "$@" >/dev/null
}

create_database() {
    docker --context "${DOCKER_CONTEXT}" exec "${TEST_DATABASE_CONTAINER}" \
        createdb -U rdf "$1"
}

assert_legacy_columns_preserved() {
    local database_name="$1"
    local legacy_column_count
    legacy_column_count="$(docker --context "${DOCKER_CONTEXT}" exec "${TEST_DATABASE_CONTAINER}" \
        psql -U rdf -d "${database_name}" -Atc \
        "select count(*) from information_schema.columns where table_name='people' and column_name in ('capabilities','role_bindings');")"
    [[ "${legacy_column_count}" == "2" ]]
}

create_database rdf_valid
apply_sql rdf_valid \
    -f /tmp/V1__initial_schema.sql \
    -f /tmp/V2__seed_local_workspace.sql \
    -f /tmp/V3__semantic_governance_rearchitecture.sql \
    -f /tmp/V4__semantic_governance_constraints.sql
valid_result="$(docker --context "${DOCKER_CONTEXT}" exec "${TEST_DATABASE_CONTAINER}" \
    psql -U rdf -d rdf_valid -Atc \
    "select (select count(*) from project_memberships) || ':' || (select count(*) from person_capability_claims) || ':' || (select count(*) from information_schema.columns where table_name='people' and column_name in ('capabilities','role_bindings'));")"
[[ "${valid_result}" == "3:12:0" ]]

create_database rdf_invalid_project
apply_sql rdf_invalid_project -f /tmp/V1__initial_schema.sql -f /tmp/V2__seed_local_workspace.sql
docker --context "${DOCKER_CONTEXT}" exec "${TEST_DATABASE_CONTAINER}" \
    psql -U rdf -d rdf_invalid_project -v ON_ERROR_STOP=1 -c \
    "update people set role_bindings = role_bindings || '[{\"role\":\"PROJECT_MEMBER\",\"scopeType\":\"PROJECT\",\"scopeId\":\"11111111-1111-1111-1111-111111111111\"}]'::jsonb where id='00000000-0000-0000-0000-000000000101';" >/dev/null
if apply_sql rdf_invalid_project -f /tmp/V3__semantic_governance_rearchitecture.sql; then
    echo "invalid project role unexpectedly migrated" >&2
    exit 1
fi
assert_legacy_columns_preserved rdf_invalid_project

create_database rdf_invalid_workspace
apply_sql rdf_invalid_workspace -f /tmp/V1__initial_schema.sql -f /tmp/V2__seed_local_workspace.sql
docker --context "${DOCKER_CONTEXT}" exec "${TEST_DATABASE_CONTAINER}" \
    psql -U rdf -d rdf_invalid_workspace -v ON_ERROR_STOP=1 -c \
    "update people set role_bindings = jsonb_set(role_bindings, '{1,scopeId}', '\"another-workspace\"') where id='00000000-0000-0000-0000-000000000101';" >/dev/null
if apply_sql rdf_invalid_workspace -f /tmp/V3__semantic_governance_rearchitecture.sql; then
    echo "invalid workspace role unexpectedly migrated" >&2
    exit 1
fi
assert_legacy_columns_preserved rdf_invalid_workspace

create_database rdf_missing_scope
apply_sql rdf_missing_scope -f /tmp/V1__initial_schema.sql -f /tmp/V2__seed_local_workspace.sql
docker --context "${DOCKER_CONTEXT}" exec "${TEST_DATABASE_CONTAINER}" \
    psql -U rdf -d rdf_missing_scope -v ON_ERROR_STOP=1 -c \
    "update people set role_bindings = role_bindings || '[{\"role\":\"PROJECT_MEMBER\",\"scopeId\":\"00000000-0000-0000-0000-000000000001\"}]'::jsonb where id='00000000-0000-0000-0000-000000000101';" >/dev/null
if apply_sql rdf_missing_scope -f /tmp/V3__semantic_governance_rearchitecture.sql; then
    echo "missing role scope unexpectedly migrated" >&2
    exit 1
fi
assert_legacy_columns_preserved rdf_missing_scope

echo "migration tests passed"
