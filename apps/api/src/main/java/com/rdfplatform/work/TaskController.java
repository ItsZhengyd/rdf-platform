package com.rdfplatform.work;

import com.rdfplatform.shared.ActorProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

import static com.rdfplatform.work.WorkModels.AssigneeSuggestion;
import static com.rdfplatform.work.WorkModels.Task;

@RestController
public class TaskController {
    private final TaskRepository repository;
    private final TaskService service;
    private final ActorProvider actors;

    public TaskController(TaskRepository repository, TaskService service, ActorProvider actors) {
        this.repository = repository;
        this.service = service;
        this.actors = actors;
    }

    @GetMapping("/api/tasks")
    public List<Task> tasks(@RequestParam UUID projectId) {
        return repository.findByProject(projectId);
    }

    @GetMapping("/api/tasks/{id}/assignee-suggestions")
    public List<AssigneeSuggestion> suggestions(@PathVariable UUID id) {
        return service.suggestions(id);
    }

    @PostMapping("/api/task-candidates/{id}/confirm")
    public Task confirm(@PathVariable UUID id, @RequestHeader HttpHeaders headers) {
        return service.confirm(id, actors.resolve(headers));
    }

    @PostMapping("/api/task-candidates/{id}/reject")
    public ResponseEntity<Void> reject(@PathVariable UUID id, @RequestHeader HttpHeaders headers) {
        service.reject(id, actors.resolve(headers));
        return ResponseEntity.noContent().build();
    }
}
