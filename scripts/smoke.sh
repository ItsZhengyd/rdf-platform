#!/usr/bin/env bash
set -euo pipefail

API_URL="${API_URL:-http://localhost:8080}"
PROJECT_ID="${PROJECT_ID:-}"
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

if [[ -z "${PROJECT_ID}" ]]; then
    project_json="$(request \
        -H "X-Actor-Id: ${ACTOR_ID}" \
        -H "Content-Type: application/json" \
        -X POST \
        -d "{\"name\":\"Smoke $(date +%Y%m%d-%H%M%S)\",\"description\":\"端到端自动验收项目\"}" \
        "${API_URL}/api/projects")"
    PROJECT_ID="$(jq -er '.id' <<<"${project_json}")"
    project_uri="$(jq -er '.uri' <<<"${project_json}")"
else
    project_json="$(request -H "X-Actor-Id: ${ACTOR_ID}" "${API_URL}/api/projects/${PROJECT_ID}")"
    project_uri="$(jq -er '.uri' <<<"${project_json}")"
fi

artifact_json="$(request \
    -H "X-Actor-Id: ${ACTOR_ID}" \
    -F "file=@${MATERIAL}" \
    "${API_URL}/api/projects/${PROJECT_ID}/artifacts")"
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

work_json="$(request \
    -H "X-Actor-Id: ${ACTOR_ID}" \
    "${API_URL}/api/me/time-blocks")"

term_uri="$(request -H "X-Actor-Id: ${ACTOR_ID}" "${API_URL}/api/capability-terms?q=" | jq -er '.[0].uri')"
pending_claim="$(request -H "X-Actor-Id: ${ACTOR_ID}" \
    "${API_URL}/api/people/${ACTOR_ID}/capability-claims" \
    | jq -c --arg uri "${term_uri}" '.[] | select(.capabilityUri == $uri and .status == "PENDING_REVIEW")' \
    | head -n 1)"
if [[ -z "${pending_claim}" ]]; then
    pending_claim="$(request \
        -H "X-Actor-Id: ${ACTOR_ID}" \
        -H "Content-Type: application/json" \
        -X POST \
        -d "{\"capabilityUri\":\"${term_uri}\",\"level\":3,\"reason\":\"冒烟测试本人维护\"}" \
        "${API_URL}/api/people/${ACTOR_ID}/capability-claims")"
fi
claim_id="$(jq -er '.id' <<<"${pending_claim}")"
claim_version="$(jq -er '.version' <<<"${pending_claim}")"
request \
    -H "X-Actor-Id: ${ACTOR_ID}" \
    -H "Content-Type: application/json" \
    -X POST \
    -d "{\"approved\":true,\"expectedVersion\":${claim_version},\"comment\":\"冒烟测试资源确认\"}" \
    "${API_URL}/api/capability-claims/${claim_id}/decision" >/dev/null

projection_status=""
for _ in {1..30}; do
    summary_json="$(request \
        -H "X-Actor-Id: ${ACTOR_ID}" \
        "${API_URL}/api/governance/projects/${PROJECT_ID}/summary")"
    projection_status="$(jq -r '.projection.status' <<<"${summary_json}")"
    [[ "${projection_status}" == "HEALTHY" ]] && break
    sleep 1
done
if [[ "${projection_status}" != "HEALTHY" ]]; then
    echo "语义投影未在时限内恢复健康：${projection_status}" >&2
    exit 1
fi
graph_json="$(request \
    -H "X-Actor-Id: ${ACTOR_ID}" \
    --get \
    --data-urlencode "focusUri=${project_uri}" \
    --data-urlencode "limit=60" \
    "${API_URL}/api/governance/projects/${PROJECT_ID}/graph")"
graph_node_count="$(jq '.nodes | length' <<<"${graph_json}")"
if [[ "$(jq -r '.available' <<<"${graph_json}")" != "true" || "${graph_node_count}" -eq 0 ]]; then
    echo "项目关系图不可用或为空" >&2
    exit 1
fi

jq -n \
    --arg artifactId "${artifact_id}" \
    --arg projectId "${PROJECT_ID}" \
    --argjson candidateCount "${candidate_count}" \
    --argjson taskCount "$(jq 'length' <<<"${tasks_json}")" \
    --arg topSuggestion "$(jq -r '.[0].personName' <<<"${suggestions_json}")" \
    --arg planId "${plan_id}" \
    --arg expectedFinish "$(jq -r '.expectedFinish' <<<"${active_plan_json}")" \
    --argjson activeBlockCount "$(jq 'length' <<<"${work_json}")" \
    --argjson graphNodeCount "${graph_node_count}" \
    --arg projectionStatus "${projection_status}" \
    '{
        projectId: $projectId,
        artifactId: $artifactId,
        candidateCount: $candidateCount,
        taskCount: $taskCount,
        topSuggestion: $topSuggestion,
        planId: $planId,
        expectedFinish: $expectedFinish,
        activeBlockCount: $activeBlockCount,
        graphNodeCount: $graphNodeCount,
        projectionStatus: $projectionStatus,
        status: "PASS"
    }'
