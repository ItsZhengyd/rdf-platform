package com.rdfplatform.ontology;

import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable semantic identity shared by PostgreSQL projections and RDF resources.
 */
public record ResourceUri(String value) {
    private static final String PREFIX = "urn:rdf-platform:workspace:";

    public ResourceUri {
        Objects.requireNonNull(value, "value");
        if (!value.startsWith(PREFIX)) {
            throw new IllegalArgumentException("Resource URI must use the RDF Platform URN namespace");
        }
    }

    public static ResourceUri of(String workspaceId, ResourceType type, UUID id) {
        return new ResourceUri("%s%s:%s:%s".formatted(
                PREFIX,
                normalize(workspaceId),
                type.segment,
                id.toString().toLowerCase(Locale.ROOT)
        ));
    }

    private static String normalize(String value) {
        String normalized = Objects.requireNonNull(value, "workspaceId")
                .trim()
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9-]", "-")
                .replaceAll("-+", "-");
        if (normalized.isBlank()) {
            throw new IllegalArgumentException("workspaceId must not be blank");
        }
        return normalized;
    }

    public enum ResourceType {
        PROJECT("project"),
        PERSON("person"),
        ARTIFACT("artifact"),
        TASK_CANDIDATE("task-candidate"),
        TASK("task"),
        CAPABILITY("capability"),
        CAPABILITY_CLAIM("capability-claim"),
        CAPABILITY_TERM_PROPOSAL("capability-term-proposal"),
        PROFILE_CHANGE_REQUEST("profile-change-request"),
        PROJECT_MEMBERSHIP("project-membership"),
        SCHEDULE_PLAN("schedule-plan"),
        TIME_BLOCK("time-block"),
        DECISION("decision");

        private final String segment;

        ResourceType(String segment) {
            this.segment = segment;
        }
    }
}
