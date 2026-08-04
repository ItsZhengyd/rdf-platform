package com.rdfplatform.planning;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class PlanningModels {
    private PlanningModels() {
    }

    public record TimeBlock(
            UUID id,
            UUID personId,
            String personName,
            UUID taskId,
            String taskTitle,
            LocalDate date,
            BigDecimal hours,
            String status,
            BigDecimal actualHours,
            String explanation
    ) {
    }

    public record SchedulePlan(
            UUID id,
            UUID projectId,
            String uri,
            String status,
            LocalDate expectedFinish,
            BigDecimal objectiveScore,
            Map<String, Object> scoreBreakdown,
            String explanation,
            UUID submittedBy,
            UUID approvedBy,
            Instant createdAt,
            List<TimeBlock> blocks
    ) {
    }
}
