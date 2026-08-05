package com.rdfplatform.project;

import java.time.Instant;
import java.util.UUID;

public record ProjectMembershipView(
        UUID id,
        String uri,
        UUID projectId,
        UUID personId,
        String personName,
        String role,
        String status,
        int version,
        Instant createdAt
) {
}
