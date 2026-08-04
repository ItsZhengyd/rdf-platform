package com.rdfplatform.planning;

import com.rdfplatform.shared.ActorProvider;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static com.rdfplatform.planning.PlanningModels.SchedulePlan;
import static com.rdfplatform.planning.PlanningModels.TimeBlock;

@RestController
public class PlanningController {
    private final PlanningService service;
    private final PlanRepository repository;
    private final ActorProvider actors;

    public PlanningController(
            PlanningService service,
            PlanRepository repository,
            ActorProvider actors
    ) {
        this.service = service;
        this.repository = repository;
        this.actors = actors;
    }

    @PostMapping("/api/schedule-plans/simulate")
    public SchedulePlan simulate(
            @Valid @RequestBody SimulateRequest request,
            @RequestHeader HttpHeaders headers
    ) {
        return service.simulate(
                request.projectId(),
                request.startDate(),
                request.horizonDays(),
                actors.resolve(headers)
        );
    }

    @GetMapping("/api/schedule-plans/{id}")
    public SchedulePlan get(@PathVariable UUID id) {
        return repository.find(id);
    }

    @PostMapping("/api/schedule-plans/{id}/submit")
    public SchedulePlan submit(@PathVariable UUID id, @RequestHeader HttpHeaders headers) {
        return service.submit(id, actors.resolve(headers));
    }

    @PostMapping("/api/schedule-plans/{id}/decisions")
    public SchedulePlan decide(
            @PathVariable UUID id,
            @RequestHeader HttpHeaders headers,
            @RequestBody DecisionRequest request
    ) {
        return service.decide(id, actors.resolve(headers), request.approved(), request.comment());
    }

    @PostMapping("/api/schedule-plans/{id}/apply")
    public SchedulePlan apply(@PathVariable UUID id, @RequestHeader HttpHeaders headers) {
        return service.apply(id, actors.resolve(headers));
    }

    @GetMapping("/api/me/time-blocks")
    public List<TimeBlock> myWork(
            @RequestHeader HttpHeaders headers,
            @RequestParam(required = false) UUID personId
    ) {
        UUID actor = actors.resolve(headers);
        return service.myWork(personId == null ? actor : personId);
    }

    public record SimulateRequest(
            UUID projectId,
            LocalDate startDate,
            @Min(1) @Max(120) int horizonDays
    ) {
    }

    public record DecisionRequest(boolean approved, String comment) {
    }
}
