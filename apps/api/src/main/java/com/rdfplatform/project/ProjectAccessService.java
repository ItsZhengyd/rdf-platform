package com.rdfplatform.project;

import com.rdfplatform.capability.PeopleRepository;
import com.rdfplatform.shared.PlatformException;
import com.rdfplatform.shared.PlatformProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class ProjectAccessService {
    private final JdbcClient jdbc;
    private final PeopleRepository people;
    private final PlatformProperties properties;

    public ProjectAccessService(
            JdbcClient jdbc,
            PeopleRepository people,
            PlatformProperties properties
    ) {
        this.jdbc = jdbc;
        this.people = people;
        this.properties = properties;
    }

    public void requireReadable(UUID projectId, UUID actorId) {
        requireExists(projectId);
        if (!people.hasWorkspaceRole(actorId, "RESOURCE_APPROVER")
                && !people.isProjectMember(actorId, projectId)) {
            throw new PlatformException(403, "PROJECT_ACCESS_REQUIRED", "当前人员无权访问该项目");
        }
    }

    public void requireActive(UUID projectId, UUID actorId) {
        requireReadable(projectId, actorId);
        String status = jdbc.sql("select status from projects where id = :id")
                .param("id", projectId)
                .query(String.class)
                .single();
        if (!"ACTIVE".equals(status)) {
            throw new PlatformException(422, "PROJECT_NOT_ACTIVE", "当前项目不接受新材料");
        }
    }

    public void requireManager(UUID projectId, UUID actorId) {
        requireReadable(projectId, actorId);
        if (!people.hasWorkspaceRole(actorId, "RESOURCE_APPROVER")
                && !people.hasProjectRole(actorId, projectId, "PROJECT_MANAGER")) {
            throw new PlatformException(403, "PROJECT_MANAGER_REQUIRED", "只有项目负责人可以管理项目成员");
        }
    }

    public void requireResourceApprover(UUID actorId) {
        if (!people.hasWorkspaceRole(actorId, "RESOURCE_APPROVER")) {
            throw new PlatformException(403, "RESOURCE_APPROVER_REQUIRED", "需要工作空间资源负责人权限");
        }
    }

    private void requireExists(UUID projectId) {
        int count = jdbc.sql("""
                select count(*) from projects
                where workspace_id = :workspaceId and id = :id
                """)
                .param("workspaceId", properties.workspaceId())
                .param("id", projectId)
                .query(Integer.class)
                .single();
        if (count == 0) {
            throw new PlatformException(404, "PROJECT_NOT_FOUND", "项目不存在");
        }
    }
}
