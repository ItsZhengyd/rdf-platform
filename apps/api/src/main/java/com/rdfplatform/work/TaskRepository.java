package com.rdfplatform.work;

import com.rdfplatform.ontology.ResourceUri;
import com.rdfplatform.shared.JsonSupport;
import com.rdfplatform.shared.PlatformException;
import com.rdfplatform.shared.PlatformProperties;
import com.rdfplatform.shared.WorkerClient;
import com.rdfplatform.source.SourceModels;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static com.rdfplatform.work.WorkModels.Task;

@Repository
public class TaskRepository {
    private static final TypeReference<List<WorkerClient.Requirement>> REQUIREMENTS =
            new TypeReference<>() {
            };

    private final JdbcClient jdbc;
    private final JsonSupport json;
    private final PlatformProperties properties;

    public TaskRepository(JdbcClient jdbc, JsonSupport json, PlatformProperties properties) {
        this.jdbc = jdbc;
        this.json = json;
        this.properties = properties;
    }

    public Task createFromCandidate(UUID projectId, SourceModels.Candidate candidate) {
        UUID id = UUID.randomUUID();
        String uri = ResourceUri.of(
                properties.workspaceId(),
                ResourceUri.ResourceType.TASK,
                id
        ).value();
        jdbc.sql("""
                insert into tasks(
                    id, project_id, candidate_id, workspace_id, uri, title, description,
                    deliverable, acceptance_criteria, effort_hours, priority, status, requirements
                ) values (
                    :id, :projectId, :candidateId, :workspaceId, :uri, :title, :description,
                    :deliverable, :acceptance, :effort, :priority, 'READY', cast(:requirements as jsonb)
                )
                """)
                .param("id", id)
                .param("projectId", projectId)
                .param("candidateId", candidate.id())
                .param("workspaceId", properties.workspaceId())
                .param("uri", uri)
                .param("title", candidate.title())
                .param("description", candidate.description())
                .param("deliverable", candidate.deliverable())
                .param("acceptance", candidate.acceptanceCriteria())
                .param("effort", candidate.effortHours())
                .param("priority", candidate.priority())
                .param("requirements", json.write(candidate.requirements()))
                .update();
        return find(id);
    }

    public List<Task> findByProject(UUID projectId) {
        return jdbc.sql("""
                select id, project_id, candidate_id, uri, title, description, deliverable,
                       acceptance_criteria, effort_hours, priority, status,
                       requirements::text as requirements, created_at
                from tasks where project_id = :projectId order by created_at
                """)
                .param("projectId", projectId)
                .query((rs, row) -> new Task(
                        rs.getObject("id", UUID.class),
                        rs.getObject("project_id", UUID.class),
                        rs.getObject("candidate_id", UUID.class),
                        rs.getString("uri"),
                        rs.getString("title"),
                        rs.getString("description"),
                        rs.getString("deliverable"),
                        rs.getString("acceptance_criteria"),
                        rs.getBigDecimal("effort_hours"),
                        rs.getString("priority"),
                        rs.getString("status"),
                        json.read(rs.getString("requirements"), REQUIREMENTS),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant()
                ))
                .list();
    }

    public Task find(UUID id) {
        return jdbc.sql("select project_id from tasks where id = :id")
                .param("id", id)
                .query(UUID.class)
                .optional()
                .map(this::findByProject)
                .flatMap(list -> list.stream().filter(task -> task.id().equals(id)).findFirst())
                .orElseThrow(() -> new PlatformException(404, "TASK_NOT_FOUND", "任务不存在"));
    }
}
