package com.rdfplatform.project;

import com.rdfplatform.shared.ActorProvider;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/projects")
public class ProjectController {
    private final ProjectService service;
    private final ActorProvider actors;

    public ProjectController(ProjectService service, ActorProvider actors) {
        this.service = service;
        this.actors = actors;
    }

    @GetMapping
    public List<ProjectView> list(@RequestHeader HttpHeaders headers) {
        return service.list(actors.resolve(headers));
    }

    @GetMapping("/{id}")
    public ProjectView find(@PathVariable UUID id, @RequestHeader HttpHeaders headers) {
        return service.find(id, actors.resolve(headers));
    }

    @PostMapping
    public ProjectView create(
            @Valid @RequestBody CreateProject request,
            @RequestHeader HttpHeaders headers
    ) {
        return service.create(
                request.name(),
                request.description(),
                request.deadline(),
                actors.resolve(headers)
        );
    }

    @GetMapping("/{id}/members")
    public List<ProjectMembershipView> members(
            @PathVariable UUID id,
            @RequestHeader HttpHeaders headers
    ) {
        return service.members(id, actors.resolve(headers));
    }

    @PostMapping("/{id}/members")
    public ProjectMembershipView addMember(
            @PathVariable UUID id,
            @Valid @RequestBody AddMember request,
            @RequestHeader HttpHeaders headers
    ) {
        return service.addMember(id, request.personId(), request.role(), actors.resolve(headers));
    }

    public record CreateProject(
            @NotBlank String name,
            String description,
            LocalDate deadline
    ) {
    }

    public record AddMember(@NotNull UUID personId, @NotBlank String role) {
    }
}
