package com.rdfplatform.capability;

import com.rdfplatform.shared.ActorProvider;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static com.rdfplatform.capability.CapabilityModels.CapabilityClaim;
import static com.rdfplatform.capability.CapabilityModels.CapabilityTerm;
import static com.rdfplatform.capability.CapabilityModels.CapabilityTermProposal;
import static com.rdfplatform.capability.CapabilityModels.Person;
import static com.rdfplatform.capability.CapabilityModels.ProfileChangeRequest;
import static com.rdfplatform.capability.CapabilityModels.ReviewQueue;

@RestController
@RequestMapping("/api")
public class CapabilityController {
    private final CapabilityService service;
    private final ActorProvider actors;

    public CapabilityController(CapabilityService service, ActorProvider actors) {
        this.service = service;
        this.actors = actors;
    }

    @GetMapping("/capability-terms")
    public List<CapabilityTerm> terms(@RequestParam(defaultValue = "") String q) {
        return service.searchTerms(q);
    }

    @GetMapping("/people/{personId}/profile")
    public Person profile(@PathVariable UUID personId) {
        return service.profile(personId);
    }

    @GetMapping("/people/{personId}/capability-claims")
    public List<CapabilityClaim> claims(@PathVariable UUID personId) {
        return service.claims(personId);
    }

    @PostMapping("/people/{personId}/capability-claims")
    public CapabilityClaim submitClaim(
            @PathVariable UUID personId,
            @Valid @RequestBody ClaimRequest request,
            @RequestHeader HttpHeaders headers
    ) {
        return service.submitClaim(
                personId,
                request.capabilityUri(),
                request.level(),
                request.reason(),
                actors.resolve(headers)
        );
    }

    @GetMapping("/people/{personId}/profile-change-requests")
    public List<ProfileChangeRequest> profileChanges(@PathVariable UUID personId) {
        return service.profileChanges(personId);
    }

    @PostMapping("/people/{personId}/daily-capacity-requests")
    public ProfileChangeRequest submitCapacity(
            @PathVariable UUID personId,
            @Valid @RequestBody CapacityRequest request,
            @RequestHeader HttpHeaders headers
    ) {
        return service.submitDailyCapacity(
                personId,
                request.value(),
                request.reason(),
                actors.resolve(headers)
        );
    }

    @PostMapping("/capability-term-proposals")
    public CapabilityTermProposal proposeTerm(
            @Valid @RequestBody TermProposalRequest request,
            @RequestHeader HttpHeaders headers
    ) {
        return service.proposeTerm(
                request.code(),
                request.label(),
                request.definition(),
                actors.resolve(headers)
        );
    }

    @GetMapping("/capability-reviews")
    public ReviewQueue reviewQueue(@RequestHeader HttpHeaders headers) {
        return service.reviewQueue(actors.resolve(headers));
    }

    @PostMapping("/capability-claims/{id}/decision")
    public CapabilityClaim decideClaim(
            @PathVariable UUID id,
            @Valid @RequestBody Decision request,
            @RequestHeader HttpHeaders headers
    ) {
        return service.decideClaim(
                id,
                request.expectedVersion(),
                request.approved(),
                request.comment(),
                actors.resolve(headers)
        );
    }

    @PostMapping("/profile-change-requests/{id}/decision")
    public ProfileChangeRequest decideProfileChange(
            @PathVariable UUID id,
            @Valid @RequestBody Decision request,
            @RequestHeader HttpHeaders headers
    ) {
        return service.decideProfileChange(
                id,
                request.expectedVersion(),
                request.approved(),
                request.comment(),
                actors.resolve(headers)
        );
    }

    @PostMapping("/capability-term-proposals/{id}/decision")
    public CapabilityTermProposal decideProposal(
            @PathVariable UUID id,
            @Valid @RequestBody Decision request,
            @RequestHeader HttpHeaders headers
    ) {
        return service.decideProposal(
                id,
                request.expectedVersion(),
                request.approved(),
                request.comment(),
                actors.resolve(headers)
        );
    }

    public record ClaimRequest(
            @NotBlank String capabilityUri,
            @Min(1) @Max(5) int level,
            String reason
    ) {
    }

    public record CapacityRequest(@NotNull BigDecimal value, String reason) {
    }

    public record TermProposalRequest(
            @NotBlank String code,
            @NotBlank String label,
            String definition
    ) {
    }

    public record Decision(
            @NotNull Boolean approved,
            @Min(0) int expectedVersion,
            String comment
    ) {
    }
}
