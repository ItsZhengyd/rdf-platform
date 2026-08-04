package com.rdfplatform.project;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record ProjectView(
        UUID id,
        String uri,
        String name,
        String description,
        LocalDate deadline,
        String status,
        Instant createdAt
) {
}
