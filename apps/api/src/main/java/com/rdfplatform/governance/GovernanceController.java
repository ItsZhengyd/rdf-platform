package com.rdfplatform.governance;

import com.rdfplatform.project.ProjectAccessService;
import com.rdfplatform.project.ProjectService;
import com.rdfplatform.semantic.FusekiClient;
import com.rdfplatform.semantic.SemanticGraphBuilder;
import com.rdfplatform.semantic.SemanticProjector;
import com.rdfplatform.shared.ActorProvider;
import com.rdfplatform.shared.JsonSupport;
import com.rdfplatform.shared.PlatformException;
import com.rdfplatform.shared.PlatformProperties;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.rdf.model.Statement;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.type.TypeReference;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/governance")
public class GovernanceController {
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };
    private static final String FDE = SemanticGraphBuilder.FDE;

    private final JdbcClient jdbc;
    private final JsonSupport json;
    private final PlatformProperties properties;
    private final ProjectAccessService projectAccess;
    private final ProjectService projects;
    private final ActorProvider actors;
    private final FusekiClient fuseki;
    private final SemanticGraphBuilder graphBuilder;
    private final SemanticProjector projector;

    public GovernanceController(
            JdbcClient jdbc,
            JsonSupport json,
            PlatformProperties properties,
            ProjectAccessService projectAccess,
            ProjectService projects,
            ActorProvider actors,
            FusekiClient fuseki,
            SemanticGraphBuilder graphBuilder,
            SemanticProjector projector
    ) {
        this.jdbc = jdbc;
        this.json = json;
        this.properties = properties;
        this.projectAccess = projectAccess;
        this.projects = projects;
        this.actors = actors;
        this.fuseki = fuseki;
        this.graphBuilder = graphBuilder;
        this.projector = projector;
    }

    @GetMapping("/projects/{projectId}/summary")
    public ProjectEvidenceSummary summary(
            @PathVariable UUID projectId,
            @RequestHeader HttpHeaders headers
    ) {
        UUID actorId = actors.resolve(headers);
        projectAccess.requireReadable(projectId, actorId);
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("artifacts", count("select count(*) from artifacts where project_id = :projectId", projectId));
        counts.put("candidates", count("""
                select count(*) from task_candidates candidate
                join artifacts artifact on artifact.id = candidate.artifact_id
                where artifact.project_id = :projectId
                """, projectId));
        counts.put("tasks", count("select count(*) from tasks where project_id = :projectId", projectId));
        counts.put("plans", count("select count(*) from schedule_plans where project_id = :projectId", projectId));
        counts.put("members", count("""
                select count(*) from project_memberships
                where project_id = :projectId and status = 'ACTIVE'
                """, projectId));
        List<EvidenceItem> evidence = jdbc.sql("""
                select artifact.uri, 'Artifact' as type, artifact.filename as label,
                       artifact.status, artifact.created_at
                from artifacts artifact where artifact.project_id = :projectId
                union all
                select task.uri, 'Task' as type, task.title as label,
                       task.status, task.created_at
                from tasks task where task.project_id = :projectId
                order by created_at desc limit 20
                """)
                .param("projectId", projectId)
                .query((rs, row) -> new EvidenceItem(
                        rs.getString("uri"),
                        rs.getString("type"),
                        rs.getString("label"),
                        rs.getString("status"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant()
                ))
                .list();
        return new ProjectEvidenceSummary(counts, evidence, projector.health(projectId));
    }

    @GetMapping("/projects/{projectId}/graph")
    public Graph projectGraph(
            @PathVariable UUID projectId,
            @RequestParam(required = false) String focusUri,
            @RequestParam(defaultValue = "1") int depth,
            @RequestParam(defaultValue = "") String types,
            @RequestParam(defaultValue = "false") boolean includeTimeBlocks,
            @RequestParam(defaultValue = "60") int limit,
            @RequestParam(defaultValue = "0") int cursor,
            @RequestHeader HttpHeaders headers
    ) {
        projectAccess.requireReadable(projectId, actors.resolve(headers));
        return readGraph(
                graphBuilder.projectGraphUri(projectId),
                focusUri,
                depth,
                parseTypes(types),
                includeTimeBlocks,
                limit,
                cursor,
                projector.health(projectId)
        );
    }

    @GetMapping("/expert/graph")
    public Graph expertGraph(
            @RequestParam(defaultValue = "workspace") String scope,
            @RequestParam(required = false) UUID projectId,
            @RequestParam(required = false) String focusUri,
            @RequestParam(defaultValue = "2") int depth,
            @RequestParam(defaultValue = "") String types,
            @RequestParam(defaultValue = "false") boolean includeTimeBlocks,
            @RequestParam(defaultValue = "150") int limit,
            @RequestParam(defaultValue = "0") int cursor,
            @RequestHeader HttpHeaders headers
    ) {
        UUID actorId = actors.resolve(headers);
        projectAccess.requireResourceApprover(actorId);
        if (scope.equals("project")) {
            if (projectId == null) {
                throw new PlatformException(400, "PROJECT_REQUIRED", "项目图需要 projectId");
            }
            projectAccess.requireReadable(projectId, actorId);
            return readGraph(
                    graphBuilder.projectGraphUri(projectId), focusUri, depth, parseTypes(types),
                    includeTimeBlocks, limit, cursor, projector.health(projectId)
            );
        }

        Model combined = ModelFactory.createDefaultModel();
        boolean available = true;
        String warning = null;
        try {
            combined.add(fuseki.readGraph(graphBuilder.vocabularyGraphUri()));
            for (var project : projects.list(actorId)) {
                combined.add(fuseki.readGraph(graphBuilder.projectGraphUri(project.id())));
            }
        } catch (RuntimeException exception) {
            available = false;
            warning = "语义库暂不可用；业务事实仍可在项目证据页查看";
        }
        return available
                ? toGraph(combined, focusUri, depth, parseTypes(types), includeTimeBlocks, limit, cursor, true, null)
                : new Graph(false, warning, List.of(), List.of(), Map.of());
    }

    @GetMapping("/audit-events")
    public List<AuditEvent> auditEvents(@RequestHeader HttpHeaders headers) {
        projectAccess.requireResourceApprover(actors.resolve(headers));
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

    private Graph readGraph(
            String graphUri,
            String focusUri,
            int depth,
            Set<String> types,
            boolean includeTimeBlocks,
            int limit,
            int cursor,
            SemanticProjector.ProjectionHealth health
    ) {
        try {
            Model model = fuseki.readGraph(graphUri);
            Graph graph = toGraph(
                    model, focusUri, depth, types, includeTimeBlocks, limit, cursor, true, null
            );
            Map<String, Object> meta = new LinkedHashMap<>(graph.meta());
            meta.put("projectionStatus", health.status());
            meta.put("semanticRevision", health.semanticRevision());
            meta.put("lastProjectedAt", health.lastProjectedAt() == null
                    ? ""
                    : health.lastProjectedAt().toString());
            return new Graph(graph.available(), graph.warning(), graph.nodes(), graph.edges(), meta);
        } catch (RuntimeException exception) {
            String warning = "语义投影暂不可用（" + health.status() + "）；PostgreSQL 业务事实未受影响";
            return new Graph(false, warning, List.of(), List.of(), Map.of(
                    "projectionStatus", health.status(),
                    "lastError", health.lastError() == null ? "" : health.lastError()
            ));
        }
    }

    private Graph toGraph(
            Model model,
            String focusUri,
            int requestedDepth,
            Set<String> types,
            boolean includeTimeBlocks,
            int requestedLimit,
            int requestedCursor,
            boolean available,
            String warning
    ) {
        int limit = Math.max(10, Math.min(requestedLimit, 200));
        int cursor = Math.max(0, requestedCursor);
        int depth = Math.max(1, Math.min(requestedDepth, 3));
        Map<String, Node> candidates = new LinkedHashMap<>();
        model.listStatements(null, RDF.type, (RDFNode) null).forEachRemaining(statement -> {
            if (!statement.getSubject().isURIResource() || !statement.getObject().isURIResource()) {
                return;
            }
            Resource subject = statement.getSubject();
            String type = localName(statement.getResource().getURI());
            if ((!includeTimeBlocks && type.equals("TimeBlock"))
                    || (!types.isEmpty() && !types.contains(type))) {
                return;
            }
            candidates.putIfAbsent(subject.getURI(), new Node(
                    subject.getURI(),
                    subject.getURI(),
                    type,
                    nodeLabel(subject, type),
                    properties(subject)
            ));
        });

        List<Edge> allEdges = new ArrayList<>();
        model.listStatements().forEachRemaining(statement -> {
            if (!statement.getSubject().isURIResource() || !statement.getObject().isURIResource()) {
                return;
            }
            String predicate = statement.getPredicate().getURI();
            if (predicate.equals(RDF.type.getURI())) {
                return;
            }
            String source = statement.getSubject().getURI();
            String target = statement.getResource().getURI();
            if (candidates.containsKey(source) && candidates.containsKey(target)) {
                allEdges.add(new Edge(
                        source + "|" + predicate + "|" + target,
                        source,
                        target,
                        localName(predicate)
                ));
            }
        });

        Set<String> selected = focusUri == null || !candidates.containsKey(focusUri)
                ? new LinkedHashSet<>(candidates.keySet())
                : neighborhood(focusUri, depth, allEdges);
        List<Node> nodes = selected.stream()
                .map(candidates::get)
                .filter(java.util.Objects::nonNull)
                .sorted(Comparator.comparing(Node::type).thenComparing(Node::label))
                .skip(cursor)
                .limit(limit)
                .toList();
        Set<String> nodeIds = nodes.stream().map(Node::id).collect(java.util.stream.Collectors.toSet());
        List<Edge> edges = allEdges.stream()
                .filter(edge -> nodeIds.contains(edge.source()) && nodeIds.contains(edge.target()))
                .limit(limit * 3L)
                .toList();
        boolean truncated = cursor + nodes.size() < selected.size();
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("totalNodes", candidates.size());
        meta.put("returnedNodes", nodes.size());
        meta.put("depth", depth);
        meta.put("cursor", cursor);
        meta.put("truncated", truncated);
        meta.put("nextCursor", truncated ? cursor + nodes.size() : "");
        return new Graph(available, warning, nodes, edges, meta);
    }

    private static Set<String> neighborhood(String focus, int depth, List<Edge> edges) {
        Set<String> seen = new LinkedHashSet<>();
        ArrayDeque<Hop> queue = new ArrayDeque<>();
        seen.add(focus);
        queue.add(new Hop(focus, 0));
        while (!queue.isEmpty()) {
            Hop hop = queue.removeFirst();
            if (hop.depth() >= depth) {
                continue;
            }
            for (Edge edge : edges) {
                String neighbor = edge.source().equals(hop.uri()) ? edge.target()
                        : edge.target().equals(hop.uri()) ? edge.source() : null;
                if (neighbor != null && seen.add(neighbor)) {
                    queue.addLast(new Hop(neighbor, hop.depth() + 1));
                }
            }
        }
        return seen;
    }

    private static String nodeLabel(Resource resource, String fallback) {
        Statement fdeLabel = resource.getProperty(resource.getModel().createProperty(FDE, "label"));
        if (fdeLabel != null && fdeLabel.getObject().isLiteral()) {
            return fdeLabel.getString();
        }
        Statement rdfsLabel = resource.getProperty(RDFS.label);
        return rdfsLabel != null && rdfsLabel.getObject().isLiteral()
                ? rdfsLabel.getString()
                : fallback;
    }

    private static Map<String, Object> properties(Resource resource) {
        Map<String, Object> values = new LinkedHashMap<>();
        resource.listProperties().forEachRemaining(statement -> {
            if (statement.getObject().isLiteral()) {
                values.put(localName(statement.getPredicate().getURI()), statement.getLiteral().getValue());
            }
        });
        return values;
    }

    private static Set<String> parseTypes(String types) {
        if (types == null || types.isBlank()) {
            return Set.of();
        }
        Set<String> result = new HashSet<>();
        for (String value : types.split(",")) {
            if (!value.isBlank()) {
                result.add(value.trim());
            }
        }
        return result;
    }

    private int count(String sql, UUID projectId) {
        return jdbc.sql(sql).param("projectId", projectId).query(Integer.class).single();
    }

    private static String localName(String uri) {
        int split = Math.max(uri.lastIndexOf('#'), Math.max(uri.lastIndexOf('/'), uri.lastIndexOf(':')));
        return split >= 0 ? uri.substring(split + 1) : uri;
    }

    private record Hop(String uri, int depth) {
    }

    public record ProjectEvidenceSummary(
            Map<String, Integer> counts,
            List<EvidenceItem> recentEvidence,
            SemanticProjector.ProjectionHealth projection
    ) {
    }

    public record EvidenceItem(String uri, String type, String label, String status, Instant createdAt) {
    }

    public record Graph(
            boolean available,
            String warning,
            List<Node> nodes,
            List<Edge> edges,
            Map<String, Object> meta
    ) {
    }

    public record Node(String id, String uri, String type, String label, Map<String, Object> properties) {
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
