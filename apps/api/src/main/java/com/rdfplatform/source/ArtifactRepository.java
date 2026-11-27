package com.rdfplatform.source;

import com.rdfplatform.ontology.ResourceUri;
import com.rdfplatform.shared.JsonSupport;
import com.rdfplatform.shared.PlatformException;
import com.rdfplatform.shared.PlatformProperties;
import com.rdfplatform.shared.WorkerClient;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.rdfplatform.source.SourceModels.Artifact;
import static com.rdfplatform.source.SourceModels.Candidate;

@Repository
public class ArtifactRepository {
    private static final TypeReference<List<WorkerClient.Requirement>> REQUIREMENTS =
            new TypeReference<>() {
            };
    private static final String ARTIFACT_SELECT = """
            select a.id, a.project_id, a.uri, a.filename, a.content_type, a.sha256,
                   a.status, a.error_message, a.created_at, a.created_by
            from artifacts a
            where a.workspace_id = :workspaceId
            """;

    private final JdbcClient jdbc;
    private final JsonSupport json;
    private final PlatformProperties properties;

    public ArtifactRepository(JdbcClient jdbc, JsonSupport json, PlatformProperties properties) {
        this.jdbc = jdbc;
        this.json = json;
        this.properties = properties;
    }

    public Optional<Artifact> findByHash(UUID projectId, String sha256) {
        return jdbc.sql(ARTIFACT_SELECT + """
                and a.project_id = :projectId and a.sha256 = :sha256
                """)
                .param("workspaceId", properties.workspaceId())
                .param("projectId", projectId)
                .param("sha256", sha256)
                .query((resultSet, rowNum) -> mapArtifact(resultSet))
                .optional();
    }

    public Optional<Artifact> insertIfAbsent(
            UUID projectId,
            String filename,
            String contentType,
            String sha256,
            Path path,
            UUID actorId
    ) {
        UUID id = UUID.randomUUID();
        String uri = ResourceUri.of(
                properties.workspaceId(),
                ResourceUri.ResourceType.ARTIFACT,
                id
        ).value();
        return jdbc.sql("""
                insert into artifacts(
                    id, project_id, workspace_id, uri, filename, content_type,
                    sha256, storage_path, status, created_by
                )
                values (
                    :id, :projectId, :workspaceId, :uri, :filename, :contentType,
                    :sha256, :path, 'STORED', :actorId
                )
                on conflict (project_id, sha256) do nothing
                returning id, project_id, uri, filename, content_type, sha256,
                          status, error_message, created_at, created_by
                """)
                .param("id", id)
                .param("projectId", projectId)
                .param("workspaceId", properties.workspaceId())
                .param("uri", uri)
                .param("filename", filename)
                .param("contentType", contentType)
                .param("sha256", sha256)
                .param("path", path.toString())
                .param("actorId", actorId)
                .query((resultSet, rowNum) -> mapArtifact(resultSet))
                .optional();
    }

    public Artifact find(UUID id) {
        return jdbc.sql(ARTIFACT_SELECT + """
                and a.id = :id
                """)
                .param("id", id)
                .param("workspaceId", properties.workspaceId())
                .query((resultSet, rowNum) -> mapArtifact(resultSet))
                .optional()
                .orElseThrow(() -> new PlatformException(404, "ARTIFACT_NOT_FOUND", "材料不存在"));
    }

    public Artifact overwrite(UUID id, String filename, String contentType, String sha256, UUID actorId) {
        return jdbc.sql("""
                update artifacts
                set filename = :filename,
                    content_type = :contentType,
                    sha256 = :sha256,
                    status = 'STORED',
                    error_message = null,
                    created_by = :actorId,
                    updated_at = now()
                where id = :id and workspace_id = :workspaceId
                returning id, project_id, uri, filename, content_type, sha256,
                          status, error_message, created_at, created_by
                """)
                .param("id", id)
                .param("filename", filename)
                .param("contentType", contentType)
                .param("sha256", sha256)
                .param("actorId", actorId)
                .param("workspaceId", properties.workspaceId())
                .query((resultSet, rowNum) -> mapArtifact(resultSet))
                .optional()
                .orElseThrow(() -> new PlatformException(500, "ARTIFACT_OVERWRITE_FAILED", "材料更新失败"));
    }

    public Path storagePath(UUID id) {
        return jdbc.sql("select storage_path from artifacts where id = :id")
                .param("id", id)
                .query(String.class)
                .optional()
                .map(Path::of)
                .orElseThrow(() -> new PlatformException(404, "ARTIFACT_NOT_FOUND", "材料不存在"));
    }

    public void markExtracting(UUID id) {
        jdbc.sql("""
                update artifacts set status = 'EXTRACTING', error_message = null, updated_at = now()
                where id = :id
                """).param("id", id).update();
    }

    public void markReady(UUID id, String text) {
        jdbc.sql("""
                update artifacts
                set status = 'REVIEW_READY', extracted_text = :text, updated_at = now()
                where id = :id
                """).param("id", id).param("text", text).update();
    }

    public void markFailed(UUID id, String message) {
        jdbc.sql("""
                update artifacts
                set status = 'FAILED_INPUT', error_message = :message, updated_at = now()
                where id = :id
                """).param("id", id).param("message", message).update();
    }

    public void replaceCandidates(UUID artifactId, WorkerClient.ExtractResponse response) {
        jdbc.sql("""
                delete from task_candidates
                where artifact_id = :artifactId and status in ('DRAFT', 'NEEDS_REVIEW')
                """).param("artifactId", artifactId).update();
        for (var item : response.candidates()) {
            UUID id = UUID.randomUUID();
            String uri = ResourceUri.of(
                    properties.workspaceId(),
                    ResourceUri.ResourceType.TASK_CANDIDATE,
                    id
            ).value();
            jdbc.sql("""
                    insert into task_candidates(
                        id, artifact_id, workspace_id, uri, status, title, description,
                        deliverable, acceptance_criteria, effort_hours, priority, confidence,
                        evidence_locator, evidence_excerpt, extractor_version, model_id,
                        prompt_version, requirements
                    ) values (
                        :id, :artifactId, :workspaceId, :uri, 'NEEDS_REVIEW', :title, :description,
                        :deliverable, :acceptance, :effort, :priority, :confidence,
                        :locator, :excerpt, :extractorVersion, :modelId,
                        :promptVersion, cast(:requirements as jsonb)
                    )
                    """)
                    .param("id", id)
                    .param("artifactId", artifactId)
                    .param("workspaceId", properties.workspaceId())
                    .param("uri", uri)
                    .param("title", item.title())
                    .param("description", item.description())
                    .param("deliverable", item.deliverable())
                    .param("acceptance", item.acceptanceCriteria())
                    .param("effort", item.effortHours())
                    .param("priority", item.priority())
                    .param("confidence", item.confidence())
                    .param("locator", item.evidenceLocator())
                    .param("excerpt", item.evidenceExcerpt())
                    .param("extractorVersion", response.extractorVersion())
                    .param("modelId", response.modelId())
                    .param("promptVersion", response.promptVersion())
                    .param("requirements", json.write(item.requirements()))
                    .update();
        }
    }

    public List<Candidate> candidates(UUID artifactId) {
        return jdbc.sql("""
                select id, artifact_id, uri, status, title, description, deliverable,
                       acceptance_criteria, effort_hours, priority, confidence,
                       evidence_locator, evidence_excerpt, extractor_version, model_id,
                       prompt_version, requirements::text as requirements, version, created_at
                from task_candidates where artifact_id = :artifactId order by created_at
                """)
                .param("artifactId", artifactId)
                .query((rs, row) -> new Candidate(
                        rs.getObject("id", UUID.class),
                        rs.getObject("artifact_id", UUID.class),
                        rs.getString("uri"),
                        rs.getString("status"),
                        rs.getString("title"),
                        rs.getString("description"),
                        rs.getString("deliverable"),
                        rs.getString("acceptance_criteria"),
                        rs.getBigDecimal("effort_hours"),
                        rs.getString("priority"),
                        rs.getBigDecimal("confidence"),
                        rs.getString("evidence_locator"),
                        rs.getString("evidence_excerpt"),
                        rs.getString("extractor_version"),
                        rs.getString("model_id"),
                        rs.getString("prompt_version"),
                        json.read(rs.getString("requirements"), REQUIREMENTS),
                        rs.getInt("version"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant()
                ))
                .list();
    }

    public Candidate candidate(UUID id) {
        return jdbc.sql("""
                select artifact_id from task_candidates where id = :id
                """)
                .param("id", id)
                .query(UUID.class)
                .optional()
                .map(this::candidates)
                .flatMap(list -> list.stream().filter(candidate -> candidate.id().equals(id)).findFirst())
                .orElseThrow(() -> new PlatformException(404, "CANDIDATE_NOT_FOUND", "候选任务不存在"));
    }

    public void reject(UUID id, UUID actorId) {
        int changed = jdbc.sql("""
                update task_candidates
                set status = 'REJECTED', reviewed_by = :actorId, reviewed_at = now(), version = version + 1
                where id = :id and status = 'NEEDS_REVIEW'
                """).param("id", id).param("actorId", actorId).update();
        if (changed == 0) {
            throw new PlatformException(409, "CANDIDATE_STATE_CONFLICT", "候选任务已被处理");
        }
    }

    public Candidate update(UUID id, UpdateCandidate update) {
        Candidate current = candidate(id);
        if (!"NEEDS_REVIEW".equals(current.status())) {
            throw new PlatformException(409, "CANDIDATE_STATE_CONFLICT", "只有待审阅候选可以修改");
        }
        String title = update.title() == null ? current.title() : update.title().trim();
        String description = update.description() == null ? current.description() : update.description().trim();
        String deliverable = update.deliverable() == null ? current.deliverable() : update.deliverable().trim();
        String acceptance = update.acceptanceCriteria() == null
                ? current.acceptanceCriteria()
                : update.acceptanceCriteria().trim();
        var effort = update.effortHours() == null ? current.effortHours() : update.effortHours();
        String priority = update.priority() == null ? current.priority() : update.priority();
        var requirements = update.requirements() == null ? current.requirements() : update.requirements();
        if (title.isBlank() || description.isBlank() || deliverable.isBlank() || acceptance.isBlank()) {
            throw new PlatformException(400, "CANDIDATE_INVALID", "候选任务关键字段不能为空");
        }
        if (effort.signum() <= 0 || requirements.isEmpty()) {
            throw new PlatformException(400, "CANDIDATE_INVALID", "工时必须大于零且至少需要一项能力");
        }
        int changed = jdbc.sql("""
                update task_candidates
                set title = :title, description = :description, deliverable = :deliverable,
                    acceptance_criteria = :acceptance, effort_hours = :effort,
                    priority = :priority, requirements = cast(:requirements as jsonb),
                    version = version + 1
                where id = :id and status = 'NEEDS_REVIEW' and version = :version
                """)
                .param("title", title)
                .param("description", description)
                .param("deliverable", deliverable)
                .param("acceptance", acceptance)
                .param("effort", effort)
                .param("priority", priority)
                .param("requirements", json.write(requirements))
                .param("id", id)
                .param("version", update.version())
                .update();
        if (changed == 0) {
            throw new PlatformException(409, "CANDIDATE_VERSION_CONFLICT", "候选任务已被他人修改，请刷新后重试");
        }
        return candidate(id);
    }

    public UUID projectIdForArtifact(UUID artifactId) {
        return jdbc.sql("select project_id from artifacts where id = :id")
                .param("id", artifactId)
                .query(UUID.class)
                .optional()
                .orElseThrow(() -> new PlatformException(404, "ARTIFACT_NOT_FOUND", "材料不存在"));
    }

    public UUID projectIdForCandidate(UUID candidateId) {
        return jdbc.sql("""
                select artifact.project_id
                from task_candidates candidate
                join artifacts artifact on artifact.id = candidate.artifact_id
                where candidate.id = :candidateId
                  and candidate.workspace_id = :workspaceId
                """)
                .param("candidateId", candidateId)
                .param("workspaceId", properties.workspaceId())
                .query(UUID.class)
                .optional()
                .orElseThrow(() -> new PlatformException(404, "CANDIDATE_NOT_FOUND", "候选任务不存在"));
    }

    public void markConfirmed(UUID id, UUID actorId) {
        int changed = jdbc.sql("""
                update task_candidates
                set status = 'CONFIRMED', reviewed_by = :actorId, reviewed_at = now(), version = version + 1
                where id = :id and status = 'NEEDS_REVIEW'
                """).param("id", id).param("actorId", actorId).update();
        if (changed == 0) {
            throw new PlatformException(409, "CANDIDATE_STATE_CONFLICT", "候选任务已被处理");
        }
    }

    private Artifact mapArtifact(ResultSet resultSet) throws SQLException {
        return new Artifact(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("project_id", UUID.class),
                resultSet.getString("uri"),
                resultSet.getString("filename"),
                resultSet.getString("content_type"),
                resultSet.getString("sha256"),
                resultSet.getString("status"),
                resultSet.getString("error_message"),
                resultSet.getObject("created_at", OffsetDateTime.class).toInstant(),
                resultSet.getObject("created_by", UUID.class)
        );
    }

    public record UpdateCandidate(
            String title,
            String description,
            String deliverable,
            String acceptanceCriteria,
            java.math.BigDecimal effortHours,
            String priority,
            List<WorkerClient.Requirement> requirements,
            int version
    ) {
    }
}
