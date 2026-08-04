package com.rdfplatform.project;

import com.rdfplatform.ontology.ResourceUri;
import com.rdfplatform.shared.PlatformProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/projects")
public class ProjectController {
    private final JdbcClient jdbc;
    private final PlatformProperties properties;

    public ProjectController(JdbcClient jdbc, PlatformProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    @GetMapping
    public List<ProjectView> list() {
        return jdbc.sql("""
                select id, uri, name, description, deadline, status, created_at
                from projects where workspace_id = :workspaceId order by created_at
                """)
                .param("workspaceId", properties.workspaceId())
                .query(ProjectView.class)
                .list();
    }

    @PostMapping
    public ProjectView create(@Valid @RequestBody CreateProject request) {
        UUID id = UUID.randomUUID();
        String uri = ResourceUri.of(
                properties.workspaceId(),
                ResourceUri.ResourceType.PROJECT,
                id
        ).value();
        return jdbc.sql("""
                insert into projects(id, workspace_id, uri, name, description, deadline, status)
                values (:id, :workspaceId, :uri, :name, :description, :deadline, 'ACTIVE')
                returning id, uri, name, description, deadline, status, created_at
                """)
                .param("id", id)
                .param("workspaceId", properties.workspaceId())
                .param("uri", uri)
                .param("name", request.name())
                .param("description", request.description() == null ? "" : request.description())
                .param("deadline", request.deadline())
                .query(ProjectView.class)
                .single();
    }

    public record CreateProject(
            @NotBlank String name,
            String description,
            LocalDate deadline
    ) {
    }
}
