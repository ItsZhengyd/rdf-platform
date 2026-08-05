package com.rdfplatform.capability;

import com.rdfplatform.ontology.ResourceUri;
import com.rdfplatform.semantic.OutboxService;
import com.rdfplatform.shared.AuditLog;
import com.rdfplatform.shared.PlatformException;
import com.rdfplatform.shared.PlatformProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static com.rdfplatform.capability.CapabilityModels.CapabilityClaim;
import static com.rdfplatform.capability.CapabilityModels.CapabilityTerm;
import static com.rdfplatform.capability.CapabilityModels.CapabilityTermProposal;
import static com.rdfplatform.capability.CapabilityModels.Person;
import static com.rdfplatform.capability.CapabilityModels.ProfileChangeRequest;
import static com.rdfplatform.capability.CapabilityModels.ReviewQueue;

@Service
public class CapabilityService {
    private final CapabilityRepository capabilities;
    private final PeopleRepository people;
    private final PlatformProperties properties;
    private final AuditLog audit;
    private final OutboxService outbox;

    public CapabilityService(
            CapabilityRepository capabilities,
            PeopleRepository people,
            PlatformProperties properties,
            AuditLog audit,
            OutboxService outbox
    ) {
        this.capabilities = capabilities;
        this.people = people;
        this.properties = properties;
        this.audit = audit;
        this.outbox = outbox;
    }

    public List<CapabilityTerm> searchTerms(String query) {
        return capabilities.searchTerms(query);
    }

    public Person profile(UUID personId) {
        return people.findById(personId);
    }

    public List<CapabilityClaim> claims(UUID personId) {
        people.findById(personId);
        return capabilities.claimsForPerson(personId);
    }

    public List<ProfileChangeRequest> profileChanges(UUID personId) {
        people.findById(personId);
        return capabilities.profileChangesForPerson(personId);
    }

    @Transactional
    public CapabilityClaim submitClaim(
            UUID personId,
            String capabilityUri,
            int level,
            String reason,
            UUID actorId
    ) {
        requireSelf(personId, actorId);
        if (level < 1 || level > 5) {
            throw new PlatformException(400, "INVALID_CAPABILITY_LEVEL", "能力等级必须在 1 到 5 之间");
        }
        CapabilityTerm term = capabilities.findActiveTerm(capabilityUri)
                .orElseThrow(() -> new PlatformException(
                        400,
                        "CAPABILITY_TERM_NOT_FOUND",
                        "能力词条不在受控词表中，请先提交新增提案"
                ));
        boolean alreadyPending = capabilities.claimsForPerson(personId).stream()
                .anyMatch(claim -> claim.capabilityUri().equals(capabilityUri)
                        && claim.status().equals("PENDING_REVIEW"));
        if (alreadyPending) {
            throw new PlatformException(409, "CAPABILITY_CLAIM_PENDING", "该能力已有待确认变更");
        }

        UUID id = UUID.randomUUID();
        int revision = capabilities.nextRevision(personId, capabilityUri);
        UUID supersedes = capabilities.confirmedClaim(personId, capabilityUri)
                .map(CapabilityClaim::id)
                .orElse(null);
        String uri = resourceUri(ResourceUri.ResourceType.CAPABILITY_CLAIM, id);
        capabilities.insertClaim(
                id,
                uri,
                personId,
                capabilityUri,
                level,
                revision,
                supersedes,
                actorId,
                reason
        );
        audit.append(uri, "CAPABILITY_CLAIM_SUBMITTED", actorId, Map.of(
                "personId", personId,
                "capability", term.code(),
                "level", level,
                "revision", revision
        ));
        return capabilities.findClaim(id);
    }

    @Transactional
    public ProfileChangeRequest submitDailyCapacity(
            UUID personId,
            BigDecimal value,
            String reason,
            UUID actorId
    ) {
        requireSelf(personId, actorId);
        if (value == null || value.compareTo(new BigDecimal("0.5")) < 0
                || value.compareTo(new BigDecimal("24")) > 0) {
            throw new PlatformException(400, "INVALID_DAILY_CAPACITY", "每日容量必须在 0.5 到 24 小时之间");
        }
        boolean pending = capabilities.profileChangesForPerson(personId).stream()
                .anyMatch(change -> change.status().equals("PENDING_REVIEW")
                        && change.fieldName().equals("DAILY_CAPACITY"));
        if (pending) {
            throw new PlatformException(409, "PROFILE_CHANGE_PENDING", "每日容量已有待确认变更");
        }
        Person person = people.findById(personId);
        UUID id = UUID.randomUUID();
        String uri = resourceUri(ResourceUri.ResourceType.PROFILE_CHANGE_REQUEST, id);
        capabilities.insertProfileChange(
                id,
                uri,
                personId,
                person.dailyCapacity().stripTrailingZeros().toPlainString(),
                value.stripTrailingZeros().toPlainString(),
                actorId,
                reason
        );
        audit.append(uri, "DAILY_CAPACITY_CHANGE_SUBMITTED", actorId, Map.of(
                "personId", personId,
                "value", value
        ));
        return capabilities.findProfileChange(id);
    }

    @Transactional
    public CapabilityTermProposal proposeTerm(
            String code,
            String label,
            String definition,
            UUID actorId
    ) {
        people.findById(actorId);
        String normalizedCode = normalizeCode(code);
        if (label == null || label.isBlank()) {
            throw new PlatformException(400, "CAPABILITY_LABEL_REQUIRED", "能力名称不能为空");
        }
        String capabilityUri = proposedCapabilityUri(normalizedCode);
        if (capabilities.findActiveTermByCode(normalizedCode).isPresent()) {
            throw new PlatformException(409, "CAPABILITY_TERM_EXISTS", "受控词表中已存在该能力");
        }
        if (capabilities.hasOpenProposal(normalizedCode)) {
            throw new PlatformException(409, "CAPABILITY_PROPOSAL_EXISTS", "该能力已有待处理提案");
        }
        UUID id = UUID.randomUUID();
        String uri = resourceUri(ResourceUri.ResourceType.CAPABILITY_TERM_PROPOSAL, id);
        capabilities.insertProposal(id, uri, normalizedCode, label.trim(), definition, actorId);
        audit.append(uri, "CAPABILITY_TERM_PROPOSED", actorId, Map.of(
                "code", normalizedCode,
                "label", label.trim()
        ));
        return capabilities.findProposal(id);
    }

    public ReviewQueue reviewQueue(UUID actorId) {
        requireApprover(actorId);
        return new ReviewQueue(
                capabilities.pendingClaims(),
                capabilities.pendingProfileChanges(),
                capabilities.pendingTermProposals()
        );
    }

    @Transactional
    public CapabilityClaim decideClaim(
            UUID id,
            int expectedVersion,
            boolean approved,
            String comment,
            UUID actorId
    ) {
        requireApprover(actorId);
        CapabilityClaim claim = capabilities.findClaim(id);
        if (!claim.status().equals("PENDING_REVIEW")) {
            if ((approved && claim.status().equals("CONFIRMED"))
                    || (!approved && claim.status().equals("REJECTED"))) {
                return claim;
            }
            throw conflict();
        }
        if (approved && claim.supersedesClaimId() != null) {
            capabilities.supersede(claim.supersedesClaimId(), actorId);
        }
        if (!capabilities.claimDecision(id, expectedVersion, approved, actorId, comment)) {
            throw conflict();
        }
        audit.append(claim.uri(), approved ? "CAPABILITY_CLAIM_CONFIRMED" : "CAPABILITY_CLAIM_REJECTED",
                actorId, Map.of("comment", safe(comment)));
        if (approved) {
            outbox.requestWorkspaceProjection("CAPABILITY_CLAIM_CONFIRMED", Map.of("claimId", id));
        }
        return capabilities.findClaim(id);
    }

    @Transactional
    public ProfileChangeRequest decideProfileChange(
            UUID id,
            int expectedVersion,
            boolean approved,
            String comment,
            UUID actorId
    ) {
        requireApprover(actorId);
        ProfileChangeRequest change = capabilities.findProfileChange(id);
        if (!change.status().equals("PENDING_REVIEW")) {
            if ((approved && change.status().equals("CONFIRMED"))
                    || (!approved && change.status().equals("REJECTED"))) {
                return change;
            }
            throw conflict();
        }
        if (!capabilities.profileDecision(id, expectedVersion, approved, actorId, comment)) {
            throw conflict();
        }
        if (approved) {
            capabilities.updateDailyCapacity(change.personId(), change.proposedValue());
            outbox.requestWorkspaceProjection("PERSON_PROFILE_CONFIRMED", Map.of("personId", change.personId()));
        }
        audit.append(change.uri(), approved ? "PROFILE_CHANGE_CONFIRMED" : "PROFILE_CHANGE_REJECTED",
                actorId, Map.of("comment", safe(comment)));
        return capabilities.findProfileChange(id);
    }

    @Transactional
    public CapabilityTermProposal decideProposal(
            UUID id,
            int expectedVersion,
            boolean approved,
            String comment,
            UUID actorId
    ) {
        requireApprover(actorId);
        CapabilityTermProposal proposal = capabilities.findProposal(id);
        if (!proposal.status().equals("PENDING_REVIEW")) {
            boolean alreadyApproved = List.of(
                    "APPROVED_PENDING_PUBLICATION", "PUBLICATION_FAILED", "PUBLISHED"
            ).contains(proposal.status());
            if ((approved && alreadyApproved) || (!approved && proposal.status().equals("REJECTED"))) {
                return proposal;
            }
            throw conflict();
        }
        String capabilityUri = approved ? proposedCapabilityUri(proposal.proposedCode()) : null;
        if (!capabilities.proposalDecision(
                id,
                expectedVersion,
                approved,
                actorId,
                comment,
                capabilityUri
        )) {
            throw conflict();
        }
        audit.append(proposal.uri(), approved ? "CAPABILITY_TERM_APPROVED" : "CAPABILITY_TERM_REJECTED",
                actorId, Map.of("comment", safe(comment)));
        if (approved) {
            outbox.requestWorkspaceProjection("CAPABILITY_TERM_PUBLICATION_REQUESTED", Map.of("proposalId", id));
        }
        return capabilities.findProposal(id);
    }

    private void requireSelf(UUID personId, UUID actorId) {
        people.findById(actorId);
        if (!personId.equals(actorId)) {
            throw new PlatformException(403, "SELF_MAINTENANCE_REQUIRED", "只能维护本人的能力与容量档案");
        }
    }

    private void requireApprover(UUID actorId) {
        people.findById(actorId);
        if (!people.hasWorkspaceRole(actorId, "RESOURCE_APPROVER")) {
            throw new PlatformException(403, "RESOURCE_APPROVER_REQUIRED", "需要工作空间资源负责人权限");
        }
    }

    private String resourceUri(ResourceUri.ResourceType type, UUID id) {
        return ResourceUri.of(properties.workspaceId(), type, id).value();
    }

    private String proposedCapabilityUri(String code) {
        UUID stableId = UUID.nameUUIDFromBytes(
                (properties.workspaceId() + ":capability:" + code).getBytes(StandardCharsets.UTF_8)
        );
        return resourceUri(ResourceUri.ResourceType.CAPABILITY, stableId);
    }

    private static String normalizeCode(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-|-$)", "");
        if (normalized.length() < 2 || normalized.length() > 80) {
            throw new PlatformException(400, "INVALID_CAPABILITY_CODE", "能力编码需为 2 到 80 位英文、数字或连字符");
        }
        return normalized;
    }

    private static PlatformException conflict() {
        return new PlatformException(409, "STALE_REVIEW", "内容已被其他人处理，请刷新后重试");
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
