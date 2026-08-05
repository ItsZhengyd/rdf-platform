package com.rdfplatform.capability;

import com.rdfplatform.shared.PlatformException;
import com.rdfplatform.shared.PlatformProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.rdfplatform.capability.CapabilityModels.Capability;
import static com.rdfplatform.capability.CapabilityModels.Person;

@Repository
public class PeopleRepository {
    private final JdbcClient jdbc;
    private final PlatformProperties properties;

    public PeopleRepository(JdbcClient jdbc, PlatformProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    public List<Person> findAll() {
        return jdbc.sql("""
                select id from people
                where workspace_id = :workspaceId
                order by name
                """)
                .param("workspaceId", properties.workspaceId())
                .query(UUID.class)
                .list()
                .stream()
                .map(this::findById)
                .toList();
    }

    public Person findById(UUID id) {
        return jdbc.sql("""
                select id, uri, name, title, active, daily_capacity
                from people
                where workspace_id = :workspaceId and id = :id
                """)
                .param("workspaceId", properties.workspaceId())
                .param("id", id)
                .query((rs, row) -> new Person(
                        rs.getObject("id", UUID.class),
                        rs.getString("uri"),
                        rs.getString("name"),
                        rs.getString("title"),
                        rs.getBoolean("active"),
                        rs.getBigDecimal("daily_capacity"),
                        confirmedCapabilities(id),
                        roleBindings(id),
                        pendingReviewCount(id)
                ))
                .optional()
                .orElseThrow(() -> new PlatformException(404, "PERSON_NOT_FOUND", "人员不存在"));
    }

    public List<Capability> confirmedCapabilities(UUID personId) {
        return jdbc.sql("""
                select term.uri, term.code, term.label, claim.level, claim.revision
                from person_capability_claims claim
                join capability_term_cache term on term.uri = claim.capability_uri
                where claim.workspace_id = :workspaceId
                  and claim.person_id = :personId and claim.status = 'CONFIRMED'
                order by term.label
                """)
                .param("personId", personId)
                .param("workspaceId", properties.workspaceId())
                .query((rs, row) -> new Capability(
                        rs.getString("uri"),
                        rs.getString("code"),
                        rs.getString("label"),
                        rs.getInt("level"),
                        true,
                        rs.getInt("revision")
                ))
                .list();
    }

    public boolean hasWorkspaceRole(UUID personId, String role) {
        return jdbc.sql("""
                select count(*) from workspace_role_assignments
                where workspace_id = :workspaceId and person_id = :personId and role = :role
                """)
                .param("workspaceId", properties.workspaceId())
                .param("personId", personId)
                .param("role", role)
                .query(Integer.class)
                .single() > 0;
    }

    public boolean hasProjectRole(UUID personId, UUID projectId, String role) {
        return jdbc.sql("""
                select count(*) from project_memberships
                where workspace_id = :workspaceId and person_id = :personId
                  and project_id = :projectId and role = :role and status = 'ACTIVE'
                """)
                .param("workspaceId", properties.workspaceId())
                .param("personId", personId)
                .param("projectId", projectId)
                .param("role", role)
                .query(Integer.class)
                .single() > 0;
    }

    public boolean isProjectMember(UUID personId, UUID projectId) {
        return hasWorkspaceRole(personId, "RESOURCE_APPROVER") || jdbc.sql("""
                select count(*) from project_memberships
                where workspace_id = :workspaceId and person_id = :personId
                  and project_id = :projectId and status = 'ACTIVE'
                """)
                .param("workspaceId", properties.workspaceId())
                .param("personId", personId)
                .param("projectId", projectId)
                .query(Integer.class)
                .single() > 0;
    }

    private List<Map<String, Object>> roleBindings(UUID personId) {
        List<Map<String, Object>> bindings = new ArrayList<>();
        jdbc.sql("""
                select role, project_id::text as scope_id
                from project_memberships
                where workspace_id = :workspaceId
                  and person_id = :personId and status = 'ACTIVE'
                order by role, project_id
                """)
                .param("personId", personId)
                .param("workspaceId", properties.workspaceId())
                .query((rs, row) -> Map.<String, Object>of(
                        "role", rs.getString("role"),
                        "scopeType", "PROJECT",
                        "scopeId", rs.getString("scope_id")
                ))
                .list()
                .forEach(bindings::add);
        jdbc.sql("""
                select role from workspace_role_assignments
                where workspace_id = :workspaceId and person_id = :personId
                order by role
                """)
                .param("workspaceId", properties.workspaceId())
                .param("personId", personId)
                .query((rs, row) -> Map.<String, Object>of(
                        "role", rs.getString("role"),
                        "scopeType", "WORKSPACE",
                        "scopeId", properties.workspaceId()
                ))
                .list()
                .forEach(bindings::add);
        return bindings;
    }

    private int pendingReviewCount(UUID personId) {
        return jdbc.sql("""
                select
                    (select count(*) from person_capability_claims
                     where workspace_id = :workspaceId
                       and person_id = :personId and status = 'PENDING_REVIEW')
                  + (select count(*) from profile_change_requests
                     where workspace_id = :workspaceId
                       and person_id = :personId and status = 'PENDING_REVIEW')
                """)
                .param("personId", personId)
                .param("workspaceId", properties.workspaceId())
                .query(Integer.class)
                .single();
    }
}
