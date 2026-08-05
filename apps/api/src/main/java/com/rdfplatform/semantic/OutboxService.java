package com.rdfplatform.semantic;

import com.rdfplatform.shared.JsonSupport;
import com.rdfplatform.shared.PlatformProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.sql.Types;
import java.util.Map;
import java.util.UUID;

@Component
public class OutboxService {
    private final JdbcClient jdbc;
    private final JsonSupport json;
    private final PlatformProperties properties;

    public OutboxService(JdbcClient jdbc, JsonSupport json, PlatformProperties properties) {
        this.jdbc = jdbc;
        this.json = json;
        this.properties = properties;
    }

    public void append(
            String aggregateUri,
            long aggregateVersion,
            String eventType,
            UUID projectId,
            Map<String, ?> payload
    ) {
        jdbc.sql("""
                insert into outbox_events(
                    id, workspace_id, aggregate_uri, aggregate_version,
                    event_type, project_id, payload
                )
                values (
                    :id, :workspaceId, :aggregateUri, :aggregateVersion,
                    :eventType, :projectId, cast(:payload as jsonb)
                )
                """)
                .param("id", UUID.randomUUID())
                .param("workspaceId", properties.workspaceId())
                .param("aggregateUri", aggregateUri)
                .param("aggregateVersion", aggregateVersion)
                .param("eventType", eventType)
                .param("projectId", projectId, Types.OTHER)
                .param("payload", json.write(payload))
                .update();
        String scopeUri = projectId == null
                ? "urn:rdf-platform:semantic:workspace:" + properties.workspaceId() + ":vocabulary"
                : SemanticGraphBuilder.PROJECT_GRAPH_PREFIX + projectId;
        jdbc.sql("""
                insert into semantic_projection_state(
                    scope_uri, workspace_id, project_id, semantic_revision,
                    status, last_error, updated_at
                ) values (
                    :scopeUri, :workspaceId, :projectId, 0,
                    'LAGGING', null, now()
                )
                on conflict (scope_uri) do update set
                    status = 'LAGGING', last_error = null, updated_at = now()
                """)
                .param("scopeUri", scopeUri)
                .param("workspaceId", properties.workspaceId())
                .param("projectId", projectId, Types.OTHER)
                .update();
    }

    public void requestWorkspaceProjection(String eventType, Map<String, ?> payload) {
        append(
                "urn:rdf-platform:workspace:" + properties.workspaceId() + ":semantic:vocabulary",
                System.currentTimeMillis(),
                eventType,
                null,
                payload
        );
    }
}
