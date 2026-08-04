package com.rdfplatform.shared;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

@Component
public class AuditLog {
    private final JdbcClient jdbc;
    private final JsonSupport json;
    private final PlatformProperties properties;

    public AuditLog(JdbcClient jdbc, JsonSupport json, PlatformProperties properties) {
        this.jdbc = jdbc;
        this.json = json;
        this.properties = properties;
    }

    public void append(String aggregateUri, String eventType, UUID actorId, Map<String, ?> details) {
        jdbc.sql("""
                insert into audit_events(id, workspace_id, aggregate_uri, event_type, actor_id, details)
                values (:id, :workspaceId, :uri, :eventType, :actorId, cast(:details as jsonb))
                """)
                .param("id", UUID.randomUUID())
                .param("workspaceId", properties.workspaceId())
                .param("uri", aggregateUri)
                .param("eventType", eventType)
                .param("actorId", actorId)
                .param("details", json.write(details))
                .update();
    }
}
