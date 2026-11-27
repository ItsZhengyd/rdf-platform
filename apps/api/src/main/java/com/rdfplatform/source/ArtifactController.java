package com.rdfplatform.source;

import com.rdfplatform.shared.ActorProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

import static com.rdfplatform.source.SourceModels.Artifact;
import static com.rdfplatform.source.SourceModels.Candidate;

@RestController
public class ArtifactController {
    private final ArtifactService service;
    private final ActorProvider actors;

    public ArtifactController(ArtifactService service, ActorProvider actors) {
        this.service = service;
        this.actors = actors;
    }

    @PostMapping("/api/projects/{projectId}/artifacts")
    public Artifact upload(
            @PathVariable UUID projectId,
            @RequestParam MultipartFile file,
            @RequestHeader HttpHeaders headers
    ) {
        return service.upload(projectId, file, actors.resolve(headers));
    }

    @PostMapping("/api/artifacts/{id}/replace")
    public Artifact replace(
            @PathVariable UUID id,
            @RequestParam MultipartFile file,
            @RequestParam(defaultValue = "false") boolean forceRename,
            @RequestHeader HttpHeaders headers
    ) {
        return service.replace(id, file, forceRename, actors.resolve(headers));
    }

    @PostMapping("/api/artifacts/{id}/extract")
    public Artifact extract(@PathVariable UUID id, @RequestHeader HttpHeaders headers) {
        return service.extract(id, actors.resolve(headers));
    }

    @GetMapping("/api/artifacts/{id}/task-candidates")
    public List<Candidate> candidates(@PathVariable UUID id, @RequestHeader HttpHeaders headers) {
        return service.candidates(id, actors.resolve(headers));
    }
}
