package com.rdfplatform.semantic;

import com.rdfplatform.shared.PlatformProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
public class SemanticProjector {
    private final JdbcClient jdbc;
    private final PlatformProperties properties;
    private final SemanticGraphBuilder graphs;
    private final SemanticValidator validator;
    private final FusekiClient fuseki;
    private final TransactionTemplate transactions;
    private final AtomicBoolean running = new AtomicBoolean();

    public SemanticProjector(
            JdbcClient jdbc,
            PlatformProperties properties,
            SemanticGraphBuilder graphs,
            SemanticValidator validator,
            FusekiClient fuseki,
            TransactionTemplate transactions
    ) {
        this.jdbc = jdbc;
        this.properties = properties;
        this.graphs = graphs;
        this.validator = validator;
        this.fuseki = fuseki;
        this.transactions = transactions;
    }

    @Scheduled(fixedDelayString = "${rdf-platform.semantic.projection-delay-ms:1500}")
    public void projectPending() {
        if (!properties.semantic().enabled() || !running.compareAndSet(false, true)) {
            return;
        }
        try {
            processClaimed(claimBatch());
        } finally {
            running.set(false);
        }
    }

    protected List<OutboxEvent> claimBatch() {
        jdbc.sql("""
                update outbox_events
                set status = 'PENDING', next_attempt_at = now(),
                    last_error = 'Projection lease expired; retrying'
                where workspace_id = :workspaceId
                  and status = 'PROCESSING' and next_attempt_at <= now()
                """)
                .param("workspaceId", properties.workspaceId())
                .update();
        List<OutboxEvent> candidates = jdbc.sql("""
                select id, project_id, attempts
                from outbox_events
                where workspace_id = :workspaceId
                  and status = 'PENDING' and next_attempt_at <= now()
                order by occurred_at
                limit 50
                """)
                .param("workspaceId", properties.workspaceId())
                .query((rs, row) -> new OutboxEvent(
                        rs.getObject("id", UUID.class),
                        rs.getObject("project_id", UUID.class),
                        rs.getInt("attempts")
                ))
                .list();
        return candidates.stream().filter(event -> jdbc.sql("""
                    update outbox_events
                    set status = 'PROCESSING', next_attempt_at = now() + interval '5 minutes'
                    where id = :id and workspace_id = :workspaceId and status = 'PENDING'
                    """)
                    .param("id", event.id())
                    .param("workspaceId", properties.workspaceId())
                    .update() == 1)
                .toList();
    }

    private void processClaimed(List<OutboxEvent> events) {
        Map<String, List<OutboxEvent>> scopes = new LinkedHashMap<>();
        for (OutboxEvent event : events) {
            String scope = event.projectId() == null ? "workspace" : event.projectId().toString();
            scopes.computeIfAbsent(scope, ignored -> new ArrayList<>()).add(event);
        }
        scopes.values().forEach(this::projectScope);
    }

    private void projectScope(List<OutboxEvent> events) {
        UUID projectId = events.getFirst().projectId();
        String scopeUri = projectId == null
                ? graphs.vocabularyGraphUri()
                : graphs.projectGraphUri(projectId);
        try {
            long revision = System.currentTimeMillis();
            if (projectId == null) {
                SemanticGraphBuilder.VocabularyProjection projection = graphs.buildVocabulary();
                validator.validate(projection.model());
                fuseki.replaceGraph(scopeUri, projection.model());
                projection.publications().forEach(proposal -> {
                    publishTermCache(
                            proposal.capabilityUri(),
                            proposal.code(),
                            proposal.label(),
                            proposal.definition(),
                            projection.semanticRevision()
                    );
                    markProposalPublished(proposal.id(), proposal.capabilityUri());
                });
            } else {
                var model = graphs.buildProject(projectId);
                validator.validate(model);
                fuseki.replaceGraph(scopeUri, model);
            }
            markProjected(events, scopeUri, projectId, revision);
        } catch (RuntimeException exception) {
            if (projectId == null) {
                jdbc.sql("""
                        update capability_term_proposals
                        set status = 'PUBLICATION_FAILED', publication_error = :error,
                            version = version + 1
                        where workspace_id = :workspaceId and status = 'APPROVED_PENDING_PUBLICATION'
                        """)
                        .param("workspaceId", properties.workspaceId())
                        .param("error", shortMessage(exception))
                        .update();
            }
            markFailed(events, scopeUri, projectId, exception);
        }
    }

    protected void markProjected(
            List<OutboxEvent> events,
            String scopeUri,
            UUID projectId,
            long revision
    ) {
        transactions.executeWithoutResult(status -> {
            events.forEach(event -> jdbc.sql("""
                    update outbox_events
                    set status = 'PROJECTED', projected_at = now(), last_error = null
                    where id = :id and workspace_id = :workspaceId
                    """)
                    .param("id", event.id())
                    .param("workspaceId", properties.workspaceId())
                    .update());
            jdbc.sql("""
                    insert into semantic_projection_state(
                        scope_uri, workspace_id, project_id, semantic_revision,
                        status, last_projected_at, last_error, updated_at
                    ) values (
                        :scopeUri, :workspaceId, :projectId, :revision,
                        'HEALTHY', now(), null, now()
                    )
                    on conflict (scope_uri) do update set
                        semantic_revision = excluded.semantic_revision,
                        status = excluded.status,
                        last_projected_at = excluded.last_projected_at,
                        last_error = null,
                        updated_at = now()
                    """)
                    .param("scopeUri", scopeUri)
                    .param("workspaceId", properties.workspaceId())
                    .param("projectId", projectId, java.sql.Types.OTHER)
                    .param("revision", revision)
                    .update();
        });
    }

    protected void markFailed(
            List<OutboxEvent> events,
            String scopeUri,
            UUID projectId,
            RuntimeException exception
    ) {
        String error = shortMessage(exception);
        boolean terminal = events.stream().allMatch(
                event -> event.attempts() + 1 >= properties.semantic().maxAttempts()
        );
        transactions.executeWithoutResult(status -> {
            events.forEach(event -> {
                int attempts = event.attempts() + 1;
                int delaySeconds = Math.min(300, (int) Math.pow(2, Math.min(attempts, 8)));
                jdbc.sql("""
                        update outbox_events
                        set status = :status, attempts = :attempts, last_error = :error,
                            next_attempt_at = now() + make_interval(secs => :delaySeconds)
                        where id = :id and workspace_id = :workspaceId
                        """)
                        .param("status", attempts >= properties.semantic().maxAttempts() ? "FAILED" : "PENDING")
                        .param("attempts", attempts)
                        .param("error", error)
                        .param("delaySeconds", delaySeconds)
                        .param("id", event.id())
                        .param("workspaceId", properties.workspaceId())
                        .update();
            });
            jdbc.sql("""
                    insert into semantic_projection_state(
                        scope_uri, workspace_id, project_id, semantic_revision,
                        status, last_error, updated_at
                    ) values (
                        :scopeUri, :workspaceId, :projectId, 0,
                        :status, :error, now()
                    )
                    on conflict (scope_uri) do update set
                        status = excluded.status,
                        last_error = excluded.last_error,
                        updated_at = now()
                    """)
                    .param("scopeUri", scopeUri)
                    .param("workspaceId", properties.workspaceId())
                    .param("projectId", projectId, java.sql.Types.OTHER)
                    .param("status", terminal ? "FAILED" : "LAGGING")
                    .param("error", error)
                    .update();
        });
    }

    public ProjectionHealth health(UUID projectId) {
        String scope = projectId == null ? graphs.vocabularyGraphUri() : graphs.projectGraphUri(projectId);
        return jdbc.sql("""
                select scope_uri, semantic_revision, status, last_projected_at, last_error
                from semantic_projection_state where scope_uri = :scope
                """)
                .param("scope", scope)
                .query((rs, row) -> new ProjectionHealth(
                        rs.getString("scope_uri"),
                        rs.getLong("semantic_revision"),
                        rs.getString("status"),
                        rs.getObject("last_projected_at", OffsetDateTime.class),
                        rs.getString("last_error"),
                        fuseki.available()
                ))
                .optional()
                .orElse(new ProjectionHealth(scope, 0, "PENDING", null, null, fuseki.available()));
    }

    private static String shortMessage(Throwable throwable) {
        String value = throwable.getMessage();
        if (value == null || value.isBlank()) {
            value = throwable.getClass().getSimpleName();
        }
        return value.length() > 1800 ? value.substring(0, 1800) : value;
    }

    private void publishTermCache(
            String uri,
            String code,
            String label,
            String definition,
            long semanticRevision
    ) {
        jdbc.sql("""
                insert into capability_term_cache(
                    uri, workspace_id, code, label, definition, status, semantic_revision
                ) values (
                    :uri, :workspaceId, :code, :label, :definition, 'ACTIVE', :semanticRevision
                )
                on conflict (uri) do update set
                    code = excluded.code,
                    label = excluded.label,
                    definition = excluded.definition,
                    status = excluded.status,
                    semantic_revision = excluded.semantic_revision,
                    updated_at = now()
                """)
                .param("uri", uri)
                .param("workspaceId", properties.workspaceId())
                .param("code", code)
                .param("label", label)
                .param("definition", definition)
                .param("semanticRevision", semanticRevision)
                .update();
    }

    private void markProposalPublished(UUID id, String capabilityUri) {
        jdbc.sql("""
                update capability_term_proposals
                set status = 'PUBLISHED', published_capability_uri = :capabilityUri,
                    publication_error = null, version = version + 1
                where id = :id and status in ('APPROVED_PENDING_PUBLICATION', 'PUBLICATION_FAILED')
                """)
                .param("id", id)
                .param("capabilityUri", capabilityUri)
                .update();
    }

    private record OutboxEvent(UUID id, UUID projectId, int attempts) {
    }

    public record ProjectionHealth(
            String scopeUri,
            long semanticRevision,
            String status,
            OffsetDateTime lastProjectedAt,
            String lastError,
            boolean fusekiAvailable
    ) {
    }
}
