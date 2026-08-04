package com.rdfplatform.work;

import com.rdfplatform.shared.WorkerClient;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class WorkModels {
    private WorkModels() {
    }

    public record Task(
            UUID id,
            UUID projectId,
            UUID candidateId,
            String uri,
            String title,
            String description,
            String deliverable,
            String acceptanceCriteria,
            BigDecimal effortHours,
            String priority,
            String status,
            List<WorkerClient.Requirement> requirements,
            Instant createdAt
    ) {
    }

    public record AssigneeSuggestion(
            UUID personId,
            String personName,
            String jobTitle,
            BigDecimal score,
            BigDecimal capabilityMatch,
            BigDecimal availableCapacity,
            List<String> gaps,
            Map<String, Object> explanation
    ) {
    }
}
