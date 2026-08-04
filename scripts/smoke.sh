#!/usr/bin/env bash
set -euo pipefail

API_URL="${API_URL:-http://localhost:8080}"
PROJECT_ID="${PROJECT_ID:-00000000-0000-0000-0000-000000000001}"
ACTOR_ID="${ACTOR_ID:-00000000-0000-0000-0000-000000000101}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
MATERIAL="${MATERIAL:-${SCRIPT_DIR}/../examples/sample-requirements.md}"

for command_name in curl jq; do
    command -v "${command_name}" >/dev/null || {
        echo "缺少命令：${command_name}" >&2
        exit 1
    }
done

request() {
    curl --fail --silent --show-error \
        --retry 5 --retry-all-errors --retry-delay 1 "$@"
}

request "${API_URL}/actuator/health" >/dev/null

artifact_json="$(request \
    -H "X-Actor-Id: ${ACTOR_ID}" \
    -F "projectId=${PROJECT_ID}" \
    -F "file=@${MATERIAL}" \
    "${API_URL}/api/artifacts")"
artifact_id="$(jq -er '.id' <<<"${artifact_json}")"

candidates_json="$(request \
    "${API_URL}/api/artifacts/${artifact_id}/task-candidates")"
if [[ "$(jq 'length' <<<"${candidates_json}")" -eq 0 ]]; then
    request \
        -H "X-Actor-Id: ${ACTOR_ID}" \
        -X POST \
        "${API_URL}/api/artifacts/${artifact_id}/extract" >/dev/null
    candidates_json="$(request \
        "${API_URL}/api/artifacts/${artifact_id}/task-candidates")"
fi
candidate_count="$(jq 'length' <<<"${candidates_json}")"

while IFS= read -r candidate_id; do
    request \
        -H "X-Actor-Id: ${ACTOR_ID}" \
        -X POST \
        "${API_URL}/api/task-candidates/${candidate_id}/confirm" >/dev/null
done < <(jq -r '.[] | select(.status == "NEEDS_REVIEW") | .id' <<<"${candidates_json}")

tasks_json="$(request \
    "${API_URL}/api/tasks?projectId=${PROJECT_ID}")"
if [[ "$(jq 'length' <<<"${tasks_json}")" -eq 0 ]]; then
    echo "候选确认后没有形成正式任务" >&2
    exit 1
fi
task_id="$(jq -er '.[0].id' <<<"${tasks_json}")"
suggestions_json="$(request \
    "${API_URL}/api/tasks/${task_id}/assignee-suggestions")"

plan_json="$(request \
    -H "X-Actor-Id: ${ACTOR_ID}" \
    -H "Content-Type: application/json" \
    -X POST \
    -d "{\"projectId\":\"${PROJECT_ID}\",\"startDate\":\"$(date +%F)\",\"horizonDays\":30}" \
    "${API_URL}/api/schedule-plans/simulate")"
plan_id="$(jq -er '.id' <<<"${plan_json}")"

request \
    -H "X-Actor-Id: ${ACTOR_ID}" \
    -X POST \
    "${API_URL}/api/schedule-plans/${plan_id}/submit" >/dev/null
request \
    -H "X-Actor-Id: ${ACTOR_ID}" \
    -H "Content-Type: application/json" \
    -X POST \
    -d '{"approved":true,"comment":"自动冒烟测试审批"}' \
    "${API_URL}/api/schedule-plans/${plan_id}/decisions" >/dev/null
active_plan_json="$(request \
    -H "X-Actor-Id: ${ACTOR_ID}" \
    -X POST \
    "${API_URL}/api/schedule-plans/${plan_id}/apply")"

person_id="$(jq -er '.blocks[0].personId' <<<"${active_plan_json}")"
work_json="$(request \
    -H "X-Actor-Id: ${ACTOR_ID}" \
    "${API_URL}/api/me/time-blocks?personId=${person_id}")"
graph_json="$(request "${API_URL}/api/governance/graph")"

jq -n \
    --arg artifactId "${artifact_id}" \
    --argjson candidateCount "${candidate_count}" \
    --argjson taskCount "$(jq 'length' <<<"${tasks_json}")" \
    --arg topSuggestion "$(jq -r '.[0].personName' <<<"${suggestions_json}")" \
    --arg planId "${plan_id}" \
    --arg expectedFinish "$(jq -r '.expectedFinish' <<<"${active_plan_json}")" \
    --argjson activeBlockCount "$(jq 'length' <<<"${work_json}")" \
    --argjson graphNodeCount "$(jq '.nodes | length' <<<"${graph_json}")" \
    '{
        artifactId: $artifactId,
        candidateCount: $candidateCount,
        taskCount: $taskCount,
        topSuggestion: $topSuggestion,
        planId: $planId,
        expectedFinish: $expectedFinish,
        activeBlockCount: $activeBlockCount,
        graphNodeCount: $graphNodeCount,
        status: "PASS"
    }'
