package com.rdfplatform.capability;

import com.rdfplatform.shared.PlatformException;
import com.rdfplatform.shared.PlatformProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.rdfplatform.capability.CapabilityModels.CapabilityClaim;
import static com.rdfplatform.capability.CapabilityModels.CapabilityTerm;
import static com.rdfplatform.capability.CapabilityModels.CapabilityTermProposal;
import static com.rdfplatform.capability.CapabilityModels.ProfileChangeRequest;

@Repository
public class CapabilityRepository {
    private final JdbcClient jdbc;
    private final PlatformProperties properties;

    public CapabilityRepository(JdbcClient jdbc, PlatformProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    public List<CapabilityTerm> searchTerms(String query) {
        String pattern = "%" + (query == null ? "" : query.trim()) + "%";
        return jdbc.sql("""
                select uri, code, label, definition, status, semantic_revision
                from capability_term_cache
                where workspace_id = :workspaceId and status = 'ACTIVE'
                  and (label ilike :pattern or code ilike :pattern)
                order by label
                limit 50
                """)
                .param("workspaceId", properties.workspaceId())
                .param("pattern", pattern)
                .query((rs, row) -> new CapabilityTerm(
                        rs.getString("uri"),
                        rs.getString("code"),
                        rs.getString("label"),
                        rs.getString("definition"),
                        rs.getString("status"),
                        rs.getLong("semantic_revision"),
                        false
                ))
                .list();
    }

    public Optional<CapabilityTerm> findActiveTerm(String uri) {
        return jdbc.sql("""
                select uri, code, label, definition, status, semantic_revision
                from capability_term_cache
                where workspace_id = :workspaceId and uri = :uri and status = 'ACTIVE'
                """)
                .param("workspaceId", properties.workspaceId())
                .param("uri", uri)
                .query((rs, row) -> new CapabilityTerm(
                        rs.getString("uri"),
                        rs.getString("code"),
                        rs.getString("label"),
                        rs.getString("definition"),
                        rs.getString("status"),
                        rs.getLong("semantic_revision"),
                        false
                ))
                .optional();
    }

    public Optional<CapabilityTerm> findActiveTermByCode(String code) {
        return jdbc.sql("""
                select uri, code, label, definition, status, semantic_revision
                from capability_term_cache
                where workspace_id = :workspaceId and code = :code and status = 'ACTIVE'
                """)
                .param("workspaceId", properties.workspaceId())
                .param("code", code)
                .query((rs, row) -> new CapabilityTerm(
                        rs.getString("uri"),
                        rs.getString("code"),
                        rs.getString("label"),
                        rs.getString("definition"),
                        rs.getString("status"),
                        rs.getLong("semantic_revision"),
                        false
                ))
                .optional();
    }

    public boolean hasOpenProposal(String code) {
        return jdbc.sql("""
                select count(*) from capability_term_proposals
                where workspace_id = :workspaceId and proposed_code = :code
                  and status in (
                    'PENDING_REVIEW', 'APPROVED_PENDING_PUBLICATION', 'PUBLICATION_FAILED'
                  )
                """)
                .param("workspaceId", properties.workspaceId())
                .param("code", code)
                .query(Integer.class)
                .single() > 0;
    }

    public List<CapabilityClaim> claimsForPerson(UUID personId) {
        return jdbc.sql(claimSelect() + """
                where claim.person_id = :personId
                  and claim.workspace_id = :workspaceId
                  and claim.status in ('CONFIRMED', 'PENDING_REVIEW')
                order by term.label, claim.revision desc
                """)
                .param("personId", personId)
                .param("workspaceId", properties.workspaceId())
                .query(CapabilityRepository::mapClaim)
                .list();
    }

    public List<CapabilityClaim> pendingClaims() {
        return jdbc.sql(claimSelect() + """
                where claim.workspace_id = :workspaceId and claim.status = 'PENDING_REVIEW'
                order by claim.submitted_at
                """)
                .param("workspaceId", properties.workspaceId())
                .query(CapabilityRepository::mapClaim)
                .list();
    }

    public CapabilityClaim findClaim(UUID id) {
        return jdbc.sql(claimSelect() + " where claim.id = :id and claim.workspace_id = :workspaceId")
                .param("id", id)
                .param("workspaceId", properties.workspaceId())
                .query(CapabilityRepository::mapClaim)
                .optional()
                .orElseThrow(() -> new PlatformException(404, "CAPABILITY_CLAIM_NOT_FOUND", "能力声明不存在"));
    }

    public Optional<CapabilityClaim> confirmedClaim(UUID personId, String capabilityUri) {
        return jdbc.sql(claimSelect() + """
                where claim.person_id = :personId and claim.capability_uri = :capabilityUri
                  and claim.workspace_id = :workspaceId
                  and claim.status = 'CONFIRMED'
                """)
                .param("personId", personId)
                .param("capabilityUri", capabilityUri)
                .param("workspaceId", properties.workspaceId())
                .query(CapabilityRepository::mapClaim)
                .optional();
    }

    public int nextRevision(UUID personId, String capabilityUri) {
        return jdbc.sql("""
                select coalesce(max(revision), 0) + 1
                from person_capability_claims
                where person_id = :personId and capability_uri = :capabilityUri
                  and workspace_id = :workspaceId
                """)
                .param("personId", personId)
                .param("capabilityUri", capabilityUri)
                .param("workspaceId", properties.workspaceId())
                .query(Integer.class)
                .single();
    }

    public void insertClaim(
            UUID id,
            String uri,
            UUID personId,
            String capabilityUri,
            int level,
            int revision,
            UUID supersedesClaimId,
            UUID actorId,
            String reason
    ) {
        jdbc.sql("""
                insert into person_capability_claims(
                    id, workspace_id, uri, person_id, capability_uri, level, status,
                    revision, supersedes_claim_id, submitted_by, submission_reason
                ) values (
                    :id, :workspaceId, :uri, :personId, :capabilityUri, :level,
                    'PENDING_REVIEW', :revision, :supersedesClaimId, :actorId, :reason
                )
                """)
                .param("id", id)
                .param("workspaceId", properties.workspaceId())
                .param("uri", uri)
                .param("personId", personId)
                .param("capabilityUri", capabilityUri)
                .param("level", level)
                .param("revision", revision)
                .param("supersedesClaimId", supersedesClaimId, java.sql.Types.OTHER)
                .param("actorId", actorId)
                .param("reason", reason == null ? "" : reason.trim())
                .update();
    }

    public boolean claimDecision(
            UUID id,
            int expectedVersion,
            boolean approved,
            UUID reviewerId,
            String comment
    ) {
        int updated = jdbc.sql("""
                update person_capability_claims
                set status = :status, reviewed_by = :reviewerId, reviewed_at = now(),
                    review_comment = :comment, version = version + 1
                where id = :id and workspace_id = :workspaceId
                  and status = 'PENDING_REVIEW' and version = :expectedVersion
                """)
                .param("status", approved ? "CONFIRMED" : "REJECTED")
                .param("reviewerId", reviewerId)
                .param("comment", comment == null ? "" : comment.trim())
                .param("id", id)
                .param("workspaceId", properties.workspaceId())
                .param("expectedVersion", expectedVersion)
                .update();
        return updated == 1;
    }

    public void supersede(UUID id, UUID reviewerId) {
        jdbc.sql("""
                update person_capability_claims
                set status = 'SUPERSEDED', reviewed_by = :reviewerId,
                    reviewed_at = now(), version = version + 1
                where id = :id and workspace_id = :workspaceId and status = 'CONFIRMED'
                """)
                .param("reviewerId", reviewerId)
                .param("id", id)
                .param("workspaceId", properties.workspaceId())
                .update();
    }

    public List<ProfileChangeRequest> profileChangesForPerson(UUID personId) {
        return jdbc.sql(profileSelect() + """
                where request.person_id = :personId
                  and request.workspace_id = :workspaceId
                  and request.status in ('PENDING_REVIEW', 'CONFIRMED')
                order by request.submitted_at desc
                """)
                .param("personId", personId)
                .param("workspaceId", properties.workspaceId())
                .query(CapabilityRepository::mapProfileChange)
                .list();
    }

    public List<ProfileChangeRequest> pendingProfileChanges() {
        return jdbc.sql(profileSelect() + """
                where request.workspace_id = :workspaceId and request.status = 'PENDING_REVIEW'
                order by request.submitted_at
                """)
                .param("workspaceId", properties.workspaceId())
                .query(CapabilityRepository::mapProfileChange)
                .list();
    }

    public ProfileChangeRequest findProfileChange(UUID id) {
        return jdbc.sql(profileSelect() + " where request.id = :id and request.workspace_id = :workspaceId")
                .param("id", id)
                .param("workspaceId", properties.workspaceId())
                .query(CapabilityRepository::mapProfileChange)
                .optional()
                .orElseThrow(() -> new PlatformException(404, "PROFILE_CHANGE_NOT_FOUND", "档案变更不存在"));
    }

    public void insertProfileChange(
            UUID id,
            String uri,
            UUID personId,
            String previousValue,
            String proposedValue,
            UUID actorId,
            String reason
    ) {
        jdbc.sql("""
                insert into profile_change_requests(
                    id, workspace_id, uri, person_id, field_name, previous_value,
                    proposed_value, status, submitted_by, submission_reason
                ) values (
                    :id, :workspaceId, :uri, :personId, 'DAILY_CAPACITY', :previousValue,
                    :proposedValue, 'PENDING_REVIEW', :actorId, :reason
                )
                """)
                .param("id", id)
                .param("workspaceId", properties.workspaceId())
                .param("uri", uri)
                .param("personId", personId)
                .param("previousValue", previousValue)
                .param("proposedValue", proposedValue)
                .param("actorId", actorId)
                .param("reason", reason == null ? "" : reason.trim())
                .update();
    }

    public boolean profileDecision(
            UUID id,
            int expectedVersion,
            boolean approved,
            UUID reviewerId,
            String comment
    ) {
        return jdbc.sql("""
                update profile_change_requests
                set status = :status, reviewed_by = :reviewerId, reviewed_at = now(),
                    review_comment = :comment, version = version + 1
                where id = :id and workspace_id = :workspaceId
                  and status = 'PENDING_REVIEW' and version = :expectedVersion
                """)
                .param("status", approved ? "CONFIRMED" : "REJECTED")
                .param("reviewerId", reviewerId)
                .param("comment", comment == null ? "" : comment.trim())
                .param("id", id)
                .param("workspaceId", properties.workspaceId())
                .param("expectedVersion", expectedVersion)
                .update() == 1;
    }

    public void updateDailyCapacity(UUID personId, String value) {
        jdbc.sql("""
                update people set daily_capacity = cast(:value as numeric)
                where id = :personId and workspace_id = :workspaceId
                """)
                .param("value", value)
                .param("personId", personId)
                .param("workspaceId", properties.workspaceId())
                .update();
    }

    public List<CapabilityTermProposal> pendingTermProposals() {
        return jdbc.sql(proposalSelect() + """
                where proposal.workspace_id = :workspaceId
                  and proposal.status in ('PENDING_REVIEW', 'APPROVED_PENDING_PUBLICATION', 'PUBLICATION_FAILED')
                order by proposal.submitted_at
                """)
                .param("workspaceId", properties.workspaceId())
                .query(CapabilityRepository::mapProposal)
                .list();
    }

    public CapabilityTermProposal findProposal(UUID id) {
        return jdbc.sql(proposalSelect() + " where proposal.id = :id and proposal.workspace_id = :workspaceId")
                .param("id", id)
                .param("workspaceId", properties.workspaceId())
                .query(CapabilityRepository::mapProposal)
                .optional()
                .orElseThrow(() -> new PlatformException(404, "CAPABILITY_PROPOSAL_NOT_FOUND", "能力词条提案不存在"));
    }

    public void insertProposal(
            UUID id,
            String uri,
            String code,
            String label,
            String definition,
            UUID actorId
    ) {
        jdbc.sql("""
                insert into capability_term_proposals(
                    id, workspace_id, uri, proposed_code, proposed_label,
                    definition, status, submitted_by
                ) values (
                    :id, :workspaceId, :uri, :code, :label,
                    :definition, 'PENDING_REVIEW', :actorId
                )
                """)
                .param("id", id)
                .param("workspaceId", properties.workspaceId())
                .param("uri", uri)
                .param("code", code)
                .param("label", label)
                .param("definition", definition == null ? "" : definition.trim())
                .param("actorId", actorId)
                .update();
    }

    public boolean proposalDecision(
            UUID id,
            int expectedVersion,
            boolean approved,
            UUID reviewerId,
            String comment,
            String capabilityUri
    ) {
        return jdbc.sql("""
                update capability_term_proposals
                set status = :status, reviewed_by = :reviewerId, reviewed_at = now(),
                    review_comment = :comment, published_capability_uri = :capabilityUri,
                    version = version + 1
                where id = :id and workspace_id = :workspaceId
                  and status = 'PENDING_REVIEW' and version = :expectedVersion
                """)
                .param("status", approved ? "APPROVED_PENDING_PUBLICATION" : "REJECTED")
                .param("reviewerId", reviewerId)
                .param("comment", comment == null ? "" : comment.trim())
                .param("capabilityUri", capabilityUri, java.sql.Types.VARCHAR)
                .param("id", id)
                .param("workspaceId", properties.workspaceId())
                .param("expectedVersion", expectedVersion)
                .update() == 1;
    }

    public void markProposalPublished(UUID id, String capabilityUri) {
        jdbc.sql("""
                update capability_term_proposals
                set status = 'PUBLISHED', published_capability_uri = :capabilityUri,
                    publication_error = null, version = version + 1
                where id = :id and workspace_id = :workspaceId
                  and status in ('APPROVED_PENDING_PUBLICATION', 'PUBLICATION_FAILED')
                """)
                .param("id", id)
                .param("capabilityUri", capabilityUri)
                .param("workspaceId", properties.workspaceId())
                .update();
    }

    public void markProposalPublicationFailed(UUID id, String error) {
        jdbc.sql("""
                update capability_term_proposals
                set status = 'PUBLICATION_FAILED', publication_error = :error,
                    version = version + 1
                where id = :id and status = 'APPROVED_PENDING_PUBLICATION'
                """)
                .param("id", id)
                .param("error", error)
                .update();
    }

    public void publishTermCache(
            String uri,
            String code,
            String label,
            String definition,
            long semanticRevision
    ) {
        jdbc.sql("""
                insert into capability_term_cache(
                    uri, workspace_id, code, label, definition, status, semantic_revision
                ) values (
                    :uri, :workspaceId, :code, :label, :definition, 'ACTIVE', :semanticRevision
                )
                on conflict (uri) do update set
                    code = excluded.code,
                    label = excluded.label,
                    definition = excluded.definition,
                    status = excluded.status,
                    semantic_revision = excluded.semantic_revision,
                    updated_at = now()
                """)
                .param("uri", uri)
                .param("workspaceId", properties.workspaceId())
                .param("code", code)
                .param("label", label)
                .param("definition", definition)
                .param("semanticRevision", semanticRevision)
                .update();
    }

    private static String claimSelect() {
        return """
                select claim.id, claim.uri, claim.person_id, person.name as person_name,
                       claim.capability_uri, term.code as capability_code,
                       term.label as capability_label, claim.level, claim.status,
                       claim.revision, claim.supersedes_claim_id, claim.submitted_by,
                       claim.submitted_at, claim.reviewed_by, claim.reviewed_at,
                       claim.review_comment, claim.version
                from person_capability_claims claim
                join people person on person.id = claim.person_id
                join capability_term_cache term on term.uri = claim.capability_uri
                """;
    }

    private static CapabilityClaim mapClaim(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new CapabilityClaim(
                rs.getObject("id", UUID.class),
                rs.getString("uri"),
                rs.getObject("person_id", UUID.class),
                rs.getString("person_name"),
                rs.getString("capability_uri"),
                rs.getString("capability_code"),
                rs.getString("capability_label"),
                rs.getInt("level"),
                rs.getString("status"),
                rs.getInt("revision"),
                rs.getObject("supersedes_claim_id", UUID.class),
                rs.getObject("submitted_by", UUID.class),
                rs.getObject("submitted_at", OffsetDateTime.class).toInstant(),
                rs.getObject("reviewed_by", UUID.class),
                instant(rs.getObject("reviewed_at", OffsetDateTime.class)),
                rs.getString("review_comment"),
                rs.getInt("version")
        );
    }

    private static String profileSelect() {
        return """
                select request.id, request.uri, request.person_id, person.name as person_name,
                       request.field_name, request.previous_value, request.proposed_value,
                       request.status, request.submitted_by, request.submitted_at,
                       request.reviewed_by, request.reviewed_at, request.review_comment,
                       request.version
                from profile_change_requests request
                join people person on person.id = request.person_id
                """;
    }

    private static ProfileChangeRequest mapProfileChange(
            java.sql.ResultSet rs,
            int row
    ) throws java.sql.SQLException {
        return new ProfileChangeRequest(
                rs.getObject("id", UUID.class),
                rs.getString("uri"),
                rs.getObject("person_id", UUID.class),
                rs.getString("person_name"),
                rs.getString("field_name"),
                rs.getString("previous_value"),
                rs.getString("proposed_value"),
                rs.getString("status"),
                rs.getObject("submitted_by", UUID.class),
                rs.getObject("submitted_at", OffsetDateTime.class).toInstant(),
                rs.getObject("reviewed_by", UUID.class),
                instant(rs.getObject("reviewed_at", OffsetDateTime.class)),
                rs.getString("review_comment"),
                rs.getInt("version")
        );
    }

    private static String proposalSelect() {
        return """
                select proposal.id, proposal.uri, proposal.proposed_code,
                       proposal.proposed_label, proposal.definition, proposal.status,
                       proposal.submitted_by, proposal.submitted_at, proposal.reviewed_by,
                       proposal.reviewed_at, proposal.review_comment,
                       proposal.published_capability_uri, proposal.publication_error,
                       proposal.version
                from capability_term_proposals proposal
                """;
    }

    private static CapabilityTermProposal mapProposal(
            java.sql.ResultSet rs,
            int row
    ) throws java.sql.SQLException {
        return new CapabilityTermProposal(
                rs.getObject("id", UUID.class),
                rs.getString("uri"),
                rs.getString("proposed_code"),
                rs.getString("proposed_label"),
                rs.getString("definition"),
                rs.getString("status"),
                rs.getObject("submitted_by", UUID.class),
                rs.getObject("submitted_at", OffsetDateTime.class).toInstant(),
                rs.getObject("reviewed_by", UUID.class),
                instant(rs.getObject("reviewed_at", OffsetDateTime.class)),
                rs.getString("review_comment"),
                rs.getString("published_capability_uri"),
                rs.getString("publication_error"),
                rs.getInt("version")
        );
    }

    private static java.time.Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }
}
