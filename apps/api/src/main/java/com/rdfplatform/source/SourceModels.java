package com.rdfplatform.source;

import com.rdfplatform.shared.WorkerClient;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class SourceModels {
    private SourceModels() {
    }

    public record Artifact(
            UUID id,
            UUID projectId,
            String uri,
            String filename,
            String contentType,
            String sha256,
            String status,
            String errorMessage,
            Instant createdAt,
            UUID uploadedBy
    ) {
    }

    public record Candidate(
            UUID id,
            UUID artifactId,
            String uri,
            String status,
            String title,
            String description,
            String deliverable,
            String acceptanceCriteria,
            BigDecimal effortHours,
            String priority,
            BigDecimal confidence,
            String evidenceLocator,
            String evidenceExcerpt,
            String extractorVersion,
            String modelId,
            String promptVersion,
            List<WorkerClient.Requirement> requirements,
            int version,
            Instant createdAt
    ) {
    }
}
