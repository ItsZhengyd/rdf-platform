package com.rdfplatform.shared;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Component
public class WorkerClient {
    private final RestClient client;

    public WorkerClient(RestClient.Builder builder, PlatformProperties properties) {
        this.client = builder
                .requestFactory(new SimpleClientHttpRequestFactory())
                .baseUrl(properties.workerBaseUrl())
                .build();
    }

    public ExtractResponse extract(ExtractRequest request) {
        try {
            return client.post()
                    .uri("/api/v1/extract-candidates")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(ExtractResponse.class);
        } catch (RestClientException exception) {
            throw new PlatformException(502, "WORKER_UNAVAILABLE", "材料智能 Worker 调用失败");
        }
    }

    public ScheduleResponse schedule(ScheduleRequest request) {
        try {
            return client.post()
                    .uri("/api/v1/schedule")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(ScheduleResponse.class);
        } catch (RestClientException exception) {
            throw new PlatformException(502, "WORKER_UNAVAILABLE", "排程 Worker 调用失败");
        }
    }

    public record Requirement(String code, String label, @JsonProperty("minLevel") int minLevel) {
    }

    public record ExtractRequest(
            @JsonProperty("artifactId") String artifactId,
            String filename,
            String text
    ) {
    }

    public record ExtractedCandidate(
            String title,
            String description,
            String deliverable,
            @JsonProperty("acceptanceCriteria") String acceptanceCriteria,
            @JsonProperty("effortHours") double effortHours,
            String priority,
            double confidence,
            @JsonProperty("evidenceLocator") String evidenceLocator,
            @JsonProperty("evidenceExcerpt") String evidenceExcerpt,
            List<Requirement> requirements
    ) {
    }

    public record ExtractResponse(
            @JsonProperty("extractorVersion") String extractorVersion,
            @JsonProperty("modelId") String modelId,
            @JsonProperty("promptVersion") String promptVersion,
            List<ExtractedCandidate> candidates
    ) {
    }

    public record ScheduleTask(
            String id,
            String title,
            @JsonProperty("effortHours") double effortHours,
            String priority,
            LocalDate deadline,
            List<Requirement> requirements
    ) {
    }

    public record PersonCapability(String code, String label, int level, boolean confirmed) {
    }

    public record SchedulePerson(
            String id,
            String name,
            @JsonProperty("dailyCapacity") double dailyCapacity,
            List<PersonCapability> capabilities
    ) {
    }

    public record ScheduleRequest(
            @JsonProperty("projectId") String projectId,
            @JsonProperty("startDate") LocalDate startDate,
            @JsonProperty("horizonDays") int horizonDays,
            @JsonProperty("slotHours") int slotHours,
            List<ScheduleTask> tasks,
            List<SchedulePerson> people
    ) {
    }

    public record ScheduledBlock(
            @JsonProperty("taskId") String taskId,
            @JsonProperty("personId") String personId,
            LocalDate date,
            double hours,
            @JsonProperty("capabilityMatch") double capabilityMatch,
            String explanation
    ) {
    }

    public record ScheduleResponse(
            String status,
            @JsonProperty("expectedFinish") LocalDate expectedFinish,
            @JsonProperty("objectiveScore") double objectiveScore,
            @JsonProperty("scoreBreakdown") Map<String, Object> scoreBreakdown,
            String explanation,
            List<ScheduledBlock> blocks,
            List<String> conflicts
    ) {
    }
}
