package com.rdfplatform.source;

import com.rdfplatform.shared.ActorProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

import static com.rdfplatform.source.SourceModels.Candidate;

@RestController
@RequestMapping("/api/task-candidates")
public class CandidateController {
    private final ArtifactService service;
    private final ActorProvider actors;

    public CandidateController(ArtifactService service, ActorProvider actors) {
        this.service = service;
        this.actors = actors;
    }

    @PatchMapping("/{id}")
    public Candidate update(
            @PathVariable UUID id,
            @RequestBody ArtifactRepository.UpdateCandidate request,
            @RequestHeader HttpHeaders headers
    ) {
        return service.updateCandidate(id, request, actors.resolve(headers));
    }
}
