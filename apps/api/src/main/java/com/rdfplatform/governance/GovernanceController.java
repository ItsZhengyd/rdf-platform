package com.rdfplatform.governance;

import com.rdfplatform.shared.JsonSupport;
import com.rdfplatform.shared.PlatformProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.type.TypeReference;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/governance")
public class GovernanceController {
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    private final JdbcClient jdbc;
    private final JsonSupport json;
    private final PlatformProperties properties;

    public GovernanceController(JdbcClient jdbc, JsonSupport json, PlatformProperties properties) {
        this.jdbc = jdbc;
        this.json = json;
        this.properties = properties;
    }

    @GetMapping("/graph")
    public Graph graph() {
        List<Node> nodes = new ArrayList<>();
        List<Edge> edges = new ArrayList<>();

        jdbc.sql("""
                select id::text, uri, name as label from projects
                where workspace_id = :workspaceId
                """)
                .param("workspaceId", properties.workspaceId())
                .query((rs, row) -> new Node(
                        rs.getString("id"), rs.getString("uri"), "Project", rs.getString("label")
                ))
                .list()
                .forEach(nodes::add);
        jdbc.sql("""
                select id::text, uri, name as label from people
                where workspace_id = :workspaceId
                """)
                .param("workspaceId", properties.workspaceId())
                .query((rs, row) -> new Node(
                        rs.getString("id"), rs.getString("uri"), "Person", rs.getString("label")
                ))
                .list()
                .forEach(nodes::add);
        jdbc.sql("""
                select id::text, uri, filename as label, project_id::text from artifacts
                where workspace_id = :workspaceId
                """)
                .param("workspaceId", properties.workspaceId())
                .query((rs, row) -> {
                    var node = new Node(
                            rs.getString("id"),
                            rs.getString("uri"),
                            "Artifact",
                            rs.getString("label")
                    );
                    edges.add(new Edge(
                            "artifact-project-" + node.id(),
                            node.id(),
                            rs.getString("project_id"),
                            "BELONGS_TO"
                    ));
                    return node;
                })
                .list()
                .forEach(nodes::add);
        jdbc.sql("""
                select id::text, uri, title as label, project_id::text, candidate_id::text
                from tasks where workspace_id = :workspaceId
                """)
                .param("workspaceId", properties.workspaceId())
                .query((rs, row) -> {
                    var node = new Node(
                            rs.getString("id"), rs.getString("uri"), "Task", rs.getString("label")
                    );
                    edges.add(new Edge(
                            "task-project-" + node.id(),
                            node.id(),
                            rs.getString("project_id"),
                            "BELONGS_TO"
                    ));
                    edges.add(new Edge(
                            "task-candidate-" + node.id(),
                            node.id(),
                            rs.getString("candidate_id"),
                            "CONFIRMED_FROM"
                    ));
                    return node;
                })
                .list()
                .forEach(nodes::add);
        jdbc.sql("""
                select id::text, uri, title as label, artifact_id::text
                from task_candidates where workspace_id = :workspaceId
                """)
                .param("workspaceId", properties.workspaceId())
                .query((rs, row) -> {
                    var node = new Node(
                            rs.getString("id"),
                            rs.getString("uri"),
                            "TaskCandidate",
                            rs.getString("label")
                    );
                    edges.add(new Edge(
                            "candidate-artifact-" + node.id(),
                            node.id(),
                            rs.getString("artifact_id"),
                            "DERIVED_FROM"
                    ));
                    return node;
                })
                .list()
                .forEach(nodes::add);
        jdbc.sql("""
                select id::text, uri, '排程计划' as label, project_id::text
                from schedule_plans where workspace_id = :workspaceId
                """)
                .param("workspaceId", properties.workspaceId())
                .query((rs, row) -> {
                    var node = new Node(
                            rs.getString("id"),
                            rs.getString("uri"),
                            "SchedulePlan",
                            rs.getString("label")
                    );
                    edges.add(new Edge(
                            "plan-project-" + node.id(),
                            node.id(),
                            rs.getString("project_id"),
                            "PLANS"
                    ));
                    return node;
                })
                .list()
                .forEach(nodes::add);
        jdbc.sql("""
                select id::text, uri, person_id::text, task_id::text, plan_id::text
                from time_blocks where workspace_id = :workspaceId
                """)
                .param("workspaceId", properties.workspaceId())
                .query((rs, row) -> {
                    String id = rs.getString("id");
                    var node = new Node(id, rs.getString("uri"), "TimeBlock", "时间块");
                    edges.add(new Edge("block-plan-" + id, id, rs.getString("plan_id"), "PART_OF"));
                    edges.add(new Edge("block-person-" + id, id, rs.getString("person_id"), "ALLOCATES"));
                    edges.add(new Edge("block-task-" + id, id, rs.getString("task_id"), "WORKS_ON"));
                    return node;
                })
                .list()
                .forEach(nodes::add);
        return new Graph(nodes, edges);
    }

    @GetMapping("/audit-events")
    public List<AuditEvent> auditEvents() {
        return jdbc.sql("""
                select id, aggregate_uri, event_type, actor_id,
                       details::text as details, created_at
                from audit_events where workspace_id = :workspaceId
                order by created_at desc limit 100
                """)
                .param("workspaceId", properties.workspaceId())
                .query((rs, row) -> new AuditEvent(
                        rs.getObject("id", UUID.class),
                        rs.getString("aggregate_uri"),
                        rs.getString("event_type"),
                        rs.getObject("actor_id", UUID.class),
                        json.read(rs.getString("details"), MAP),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant()
                ))
                .list();
    }

    public record Graph(List<Node> nodes, List<Edge> edges) {
    }

    public record Node(String id, String uri, String type, String label) {
    }

    public record Edge(String id, String source, String target, String relation) {
    }

    public record AuditEvent(
            UUID id,
            String aggregateUri,
            String eventType,
            UUID actorId,
            Map<String, Object> details,
            Instant createdAt
    ) {
    }
}
