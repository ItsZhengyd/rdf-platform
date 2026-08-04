package com.rdfplatform.planning;

import com.rdfplatform.ontology.ResourceUri;
import com.rdfplatform.shared.JsonSupport;
import com.rdfplatform.shared.PlatformException;
import com.rdfplatform.shared.PlatformProperties;
import com.rdfplatform.shared.WorkerClient;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.rdfplatform.planning.PlanningModels.SchedulePlan;
import static com.rdfplatform.planning.PlanningModels.TimeBlock;

@Repository
public class PlanRepository {
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final JsonSupport json;
    private final PlatformProperties properties;

    public PlanRepository(JdbcClient jdbc, JsonSupport json, PlatformProperties properties) {
        this.jdbc = jdbc;
        this.json = json;
        this.properties = properties;
    }

    public SchedulePlan create(UUID projectId, WorkerClient.ScheduleResponse response) {
        UUID id = UUID.randomUUID();
        String uri = ResourceUri.of(
                properties.workspaceId(),
                ResourceUri.ResourceType.SCHEDULE_PLAN,
                id
        ).value();
        jdbc.sql("""
                insert into schedule_plans(
                    id, project_id, workspace_id, uri, status, expected_finish,
                    objective_score, score_breakdown, explanation
                ) values (
                    :id, :projectId, :workspaceId, :uri, 'DRAFT', :finish,
                    :score, cast(:breakdown as jsonb), :explanation
                )
                """)
                .param("id", id)
                .param("projectId", projectId)
                .param("workspaceId", properties.workspaceId())
                .param("uri", uri)
                .param("finish", response.expectedFinish())
                .param("score", response.objectiveScore())
                .param("breakdown", json.write(response.scoreBreakdown()))
                .param("explanation", response.explanation())
                .update();
        for (var block : response.blocks()) {
            UUID blockId = UUID.randomUUID();
            String blockUri = ResourceUri.of(
                    properties.workspaceId(),
                    ResourceUri.ResourceType.TIME_BLOCK,
                    blockId
            ).value();
            jdbc.sql("""
                    insert into time_blocks(
                        id, plan_id, workspace_id, uri, person_id, task_id,
                        block_date, hours, status
                    ) values (
                        :id, :planId, :workspaceId, :uri, :personId, :taskId,
                        :blockDate, :hours, 'PROPOSED'
                    )
                    """)
                    .param("id", blockId)
                    .param("planId", id)
                    .param("workspaceId", properties.workspaceId())
                    .param("uri", blockUri)
                    .param("personId", UUID.fromString(block.personId()))
                    .param("taskId", UUID.fromString(block.taskId()))
                    .param("blockDate", block.date())
                    .param("hours", block.hours())
                    .update();
        }
        return find(id);
    }

    public SchedulePlan find(UUID id) {
        var base = jdbc.sql("""
                select id, project_id, uri, status, expected_finish, objective_score,
                       score_breakdown::text as score_breakdown, explanation,
                       submitted_by, approved_by, created_at
                from schedule_plans where id = :id and workspace_id = :workspaceId
                """)
                .param("id", id)
                .param("workspaceId", properties.workspaceId())
                .query((rs, row) -> new PlanBase(
                        rs.getObject("id", UUID.class),
                        rs.getObject("project_id", UUID.class),
                        rs.getString("uri"),
                        rs.getString("status"),
                        rs.getObject("expected_finish", java.time.LocalDate.class),
                        rs.getBigDecimal("objective_score"),
                        json.read(rs.getString("score_breakdown"), MAP),
                        rs.getString("explanation"),
                        rs.getObject("submitted_by", UUID.class),
                        rs.getObject("approved_by", UUID.class),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant()
                ))
                .optional()
                .orElseThrow(() -> new PlatformException(404, "PLAN_NOT_FOUND", "排程计划不存在"));
        return new SchedulePlan(
                base.id(),
                base.projectId(),
                base.uri(),
                base.status(),
                base.expectedFinish(),
                base.objectiveScore(),
                base.scoreBreakdown(),
                base.explanation(),
                base.submittedBy(),
                base.approvedBy(),
                base.createdAt(),
                blocks(id)
        );
    }

    public List<TimeBlock> blocks(UUID planId) {
        return jdbc.sql("""
                select b.id, b.person_id, p.name as person_name, b.task_id,
                       t.title as task_title, b.block_date as date, b.hours, b.status,
                       b.actual_hours, '' as explanation
                from time_blocks b
                join people p on p.id = b.person_id
                join tasks t on t.id = b.task_id
                where b.plan_id = :planId
                order by b.block_date, p.name, t.title
                """)
                .param("planId", planId)
                .query(TimeBlock.class)
                .list();
    }

    public List<TimeBlock> activeBlocks(UUID personId) {
        return jdbc.sql("""
                select b.id, b.person_id, p.name as person_name, b.task_id,
                       t.title as task_title, b.block_date as date, b.hours, b.status,
                       b.actual_hours, '' as explanation
                from time_blocks b
                join people p on p.id = b.person_id
                join tasks t on t.id = b.task_id
                where b.person_id = :personId and b.status = 'ACTIVE'
                order by b.block_date, t.title
                """)
                .param("personId", personId)
                .query(TimeBlock.class)
                .list();
    }

    public void submit(UUID id, UUID actorId) {
        changeStatus(id, "DRAFT", "SUBMITTED", "submitted_by", actorId, "submitted_at");
    }

    public void approve(UUID id, UUID actorId) {
        changeStatus(id, "SUBMITTED", "APPROVED", "approved_by", actorId, "approved_at");
    }

    public void reject(UUID id, UUID actorId) {
        int changed = jdbc.sql("""
                update schedule_plans set status = 'REJECTED', approved_by = :actorId,
                       approved_at = now()
                where id = :id and status = 'SUBMITTED'
                """).param("id", id).param("actorId", actorId).update();
        if (changed == 0) {
            throw new PlatformException(409, "PLAN_STATE_CONFLICT", "计划状态已变化");
        }
    }

    public void apply(UUID id) {
        jdbc.sql("""
                update time_blocks set status = 'SUPERSEDED'
                where plan_id in (
                    select prior.id from schedule_plans prior
                    join schedule_plans current on current.project_id = prior.project_id
                    where current.id = :id and prior.status = 'ACTIVE' and prior.id <> :id
                )
                """).param("id", id).update();
        jdbc.sql("""
                update schedule_plans set status = 'SUPERSEDED'
                where project_id = (select project_id from schedule_plans where id = :id)
                  and status = 'ACTIVE' and id <> :id
                """).param("id", id).update();
        int changed = jdbc.sql("""
                update schedule_plans set status = 'ACTIVE'
                where id = :id and status = 'APPROVED'
                """).param("id", id).update();
        if (changed == 0) {
            throw new PlatformException(409, "PLAN_STATE_CONFLICT", "只有已审批计划可以应用");
        }
        jdbc.sql("""
                update time_blocks set status = 'ACTIVE' where plan_id = :id
                """).param("id", id).update();
    }

    private void changeStatus(
            UUID id,
            String expected,
            String next,
            String actorColumn,
            UUID actorId,
            String timestampColumn
    ) {
        String sql = "update schedule_plans set status = :next, " + actorColumn
                + " = :actorId, " + timestampColumn
                + " = now() where id = :id and status = :expected";
        int changed = jdbc.sql(sql)
                .param("next", next)
                .param("actorId", actorId)
                .param("id", id)
                .param("expected", expected)
                .update();
        if (changed == 0) {
            throw new PlatformException(409, "PLAN_STATE_CONFLICT", "计划状态已变化");
        }
    }

    private record PlanBase(
            UUID id,
            UUID projectId,
            String uri,
            String status,
            java.time.LocalDate expectedFinish,
            BigDecimal objectiveScore,
            Map<String, Object> scoreBreakdown,
            String explanation,
            UUID submittedBy,
            UUID approvedBy,
            Instant createdAt
    ) {
    }
}
