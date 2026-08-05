package com.rdfplatform.capability;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class CapabilityModels {
    private CapabilityModels() {
    }

    public record Capability(
            String uri,
            String code,
            String label,
            int level,
            boolean confirmed,
            int revision
    ) {
    }

    public record Person(
            UUID id,
            String uri,
            String name,
            String title,
            boolean active,
            BigDecimal dailyCapacity,
            List<Capability> capabilities,
            List<Map<String, Object>> roleBindings,
            int pendingReviewCount
    ) {
    }

    public record CapabilityTerm(
            String uri,
            String code,
            String label,
            String definition,
            String status,
            long semanticRevision,
            boolean stale
    ) {
    }

    public record CapabilityClaim(
            UUID id,
            String uri,
            UUID personId,
            String personName,
            String capabilityUri,
            String capabilityCode,
            String capabilityLabel,
            int level,
            String status,
            int revision,
            UUID supersedesClaimId,
            UUID submittedBy,
            Instant submittedAt,
            UUID reviewedBy,
            Instant reviewedAt,
            String reviewComment,
            int version
    ) {
    }

    public record ProfileChangeRequest(
            UUID id,
            String uri,
            UUID personId,
            String personName,
            String fieldName,
            String previousValue,
            String proposedValue,
            String status,
            UUID submittedBy,
            Instant submittedAt,
            UUID reviewedBy,
            Instant reviewedAt,
            String reviewComment,
            int version
    ) {
    }

    public record CapabilityTermProposal(
            UUID id,
            String uri,
            String proposedCode,
            String proposedLabel,
            String definition,
            String status,
            UUID submittedBy,
            Instant submittedAt,
            UUID reviewedBy,
            Instant reviewedAt,
            String reviewComment,
            String publishedCapabilityUri,
            String publicationError,
            int version
    ) {
    }

    public record ReviewQueue(
            List<CapabilityClaim> capabilityClaims,
            List<ProfileChangeRequest> profileChanges,
            List<CapabilityTermProposal> termProposals
    ) {
    }
}
