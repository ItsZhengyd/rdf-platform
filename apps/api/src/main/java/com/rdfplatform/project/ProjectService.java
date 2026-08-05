package com.rdfplatform.project;

import com.rdfplatform.capability.PeopleRepository;
import com.rdfplatform.ontology.ResourceUri;
import com.rdfplatform.semantic.OutboxService;
import com.rdfplatform.shared.AuditLog;
import com.rdfplatform.shared.PlatformException;
import com.rdfplatform.shared.PlatformProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ProjectService {
    private final JdbcClient jdbc;
    private final PlatformProperties properties;
    private final PeopleRepository people;
    private final ProjectAccessService access;
    private final AuditLog audit;
    private final OutboxService outbox;

    public ProjectService(
            JdbcClient jdbc,
            PlatformProperties properties,
            PeopleRepository people,
            ProjectAccessService access,
            AuditLog audit,
            OutboxService outbox
    ) {
        this.jdbc = jdbc;
        this.properties = properties;
        this.people = people;
        this.access = access;
        this.audit = audit;
        this.outbox = outbox;
    }

    public List<ProjectView> list(UUID actorId) {
        boolean workspaceApprover = people.hasWorkspaceRole(actorId, "RESOURCE_APPROVER");
        return jdbc.sql("""
                select distinct project.id, project.uri, project.name, project.description,
                       project.deadline, project.status, project.created_at
                from projects project
                left join project_memberships membership
                  on membership.project_id = project.id and membership.person_id = :actorId
                 and membership.status = 'ACTIVE'
                where project.workspace_id = :workspaceId
                  and (:workspaceApprover = true or membership.id is not null)
                order by project.created_at
                """)
                .param("actorId", actorId)
                .param("workspaceId", properties.workspaceId())
                .param("workspaceApprover", workspaceApprover)
                .query(ProjectView.class)
                .list();
    }

    public ProjectView find(UUID projectId, UUID actorId) {
        access.requireReadable(projectId, actorId);
        return load(projectId);
    }

    @Transactional
    public ProjectView create(
            String name,
            String description,
            LocalDate deadline,
            UUID actorId
    ) {
        people.findById(actorId);
        UUID id = UUID.randomUUID();
        String uri = ResourceUri.of(
                properties.workspaceId(),
                ResourceUri.ResourceType.PROJECT,
                id
        ).value();
        jdbc.sql("""
                insert into projects(id, workspace_id, uri, name, description, deadline, status)
                values (:id, :workspaceId, :uri, :name, :description, :deadline, 'ACTIVE')
                """)
                .param("id", id)
                .param("workspaceId", properties.workspaceId())
                .param("uri", uri)
                .param("name", name.trim())
                .param("description", description == null ? "" : description.trim())
                .param("deadline", deadline)
                .update();
        createMembership(id, actorId, "PROJECT_MANAGER");
        audit.append(uri, "PROJECT_CREATED", actorId, Map.of("name", name.trim()));
        outbox.append(uri, 1, "PROJECT_CREATED", id, Map.of());
        return load(id);
    }

    public List<ProjectMembershipView> members(UUID projectId, UUID actorId) {
        access.requireReadable(projectId, actorId);
        return jdbc.sql("""
                select membership.id, membership.uri, membership.project_id, membership.person_id,
                       person.name as person_name, membership.role, membership.status,
                       membership.version, membership.created_at
                from project_memberships membership
                join people person on person.id = membership.person_id
                where membership.project_id = :projectId
                order by person.name, membership.role
                """)
                .param("projectId", projectId)
                .query(ProjectMembershipView.class)
                .list();
    }

    @Transactional
    public ProjectMembershipView addMember(
            UUID projectId,
            UUID personId,
            String role,
            UUID actorId
    ) {
        access.requireManager(projectId, actorId);
        people.findById(personId);
        if (!List.of("PROJECT_MANAGER", "PROJECT_MEMBER").contains(role)) {
            throw new PlatformException(400, "INVALID_PROJECT_ROLE", "不支持的项目角色");
        }
        UUID membershipId = createMembership(projectId, personId, role);
        ProjectView project = load(projectId);
        audit.append(
                project.uri(),
                "PROJECT_MEMBER_ADDED",
                actorId,
                Map.of("personId", personId, "role", role)
        );
        outbox.append(project.uri(), System.currentTimeMillis(), "PROJECT_MEMBER_ADDED", projectId,
                Map.of("personId", personId, "role", role));
        return members(projectId, actorId).stream()
                .filter(item -> item.id().equals(membershipId))
                .findFirst()
                .orElseThrow();
    }

    private UUID createMembership(UUID projectId, UUID personId, String role) {
        return jdbc.sql("""
                select id from project_memberships
                where project_id = :projectId and person_id = :personId and role = :role
                """)
                .param("projectId", projectId)
                .param("personId", personId)
                .param("role", role)
                .query(UUID.class)
                .optional()
                .orElseGet(() -> {
                    UUID id = UUID.randomUUID();
                    String uri = ResourceUri.of(
                            properties.workspaceId(),
                            ResourceUri.ResourceType.PROJECT_MEMBERSHIP,
                            id
                    ).value();
                    jdbc.sql("""
                            insert into project_memberships(
                                id, workspace_id, uri, project_id, person_id, role
                            ) values (:id, :workspaceId, :uri, :projectId, :personId, :role)
                            """)
                            .param("id", id)
                            .param("workspaceId", properties.workspaceId())
                            .param("uri", uri)
                            .param("projectId", projectId)
                            .param("personId", personId)
                            .param("role", role)
                            .update();
                    return id;
                });
    }

    private ProjectView load(UUID projectId) {
        return jdbc.sql("""
                select id, uri, name, description, deadline, status, created_at
                from projects where workspace_id = :workspaceId and id = :id
                """)
                .param("workspaceId", properties.workspaceId())
                .param("id", projectId)
                .query(ProjectView.class)
                .optional()
                .orElseThrow(() -> new PlatformException(404, "PROJECT_NOT_FOUND", "项目不存在"));
    }
}
