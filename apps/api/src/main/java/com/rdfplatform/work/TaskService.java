package com.rdfplatform.work;

import com.rdfplatform.capability.CapabilityModels;
import com.rdfplatform.capability.PeopleRepository;
import com.rdfplatform.shared.AuditLog;
import com.rdfplatform.shared.PlatformException;
import com.rdfplatform.source.ArtifactRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.rdfplatform.work.WorkModels.AssigneeSuggestion;
import static com.rdfplatform.work.WorkModels.Task;

@Service
public class TaskService {
    private final ArtifactRepository artifacts;
    private final TaskRepository tasks;
    private final PeopleRepository people;
    private final AuditLog audit;

    public TaskService(
            ArtifactRepository artifacts,
            TaskRepository tasks,
            PeopleRepository people,
            AuditLog audit
    ) {
        this.artifacts = artifacts;
        this.tasks = tasks;
        this.people = people;
        this.audit = audit;
    }

    @Transactional
    public Task confirm(UUID candidateId, UUID actorId) {
        var candidate = artifacts.candidate(candidateId);
        if (!"NEEDS_REVIEW".equals(candidate.status())) {
            throw new PlatformException(409, "CANDIDATE_STATE_CONFLICT", "候选任务已被处理");
        }
        UUID projectId = artifacts.projectIdForArtifact(candidate.artifactId());
        Task task = tasks.createFromCandidate(projectId, candidate);
        artifacts.markConfirmed(candidateId, actorId);
        audit.append(
                task.uri(),
                "TASK_CONFIRMED_FROM_CANDIDATE",
                actorId,
                Map.of("candidateUri", candidate.uri())
        );
        return task;
    }

    @Transactional
    public void reject(UUID candidateId, UUID actorId) {
        var candidate = artifacts.candidate(candidateId);
        artifacts.reject(candidateId, actorId);
        audit.append(candidate.uri(), "TASK_CANDIDATE_REJECTED", actorId, Map.of());
    }

    public List<AssigneeSuggestion> suggestions(UUID taskId) {
        Task task = tasks.find(taskId);
        return people.findAll().stream()
                .filter(CapabilityModels.Person::active)
                .map(person -> score(task, person))
                .sorted(Comparator.comparing(AssigneeSuggestion::score).reversed())
                .toList();
    }

    private AssigneeSuggestion score(Task task, CapabilityModels.Person person) {
        Map<String, Integer> levels = new HashMap<>();
        person.capabilities().stream()
                .filter(CapabilityModels.Capability::confirmed)
                .forEach(capability -> levels.put(capability.code(), capability.level()));
        double total = 0;
        List<String> gaps = new ArrayList<>();
        for (var requirement : task.requirements()) {
            int level = levels.getOrDefault(requirement.code(), 0);
            total += Math.min((double) level / requirement.minLevel(), 1);
            if (level < requirement.minLevel()) {
                gaps.add(requirement.label() + " " + level + "/" + requirement.minLevel());
            }
        }
        double match = task.requirements().isEmpty() ? 1 : total / task.requirements().size();
        double capacityFactor = Math.min(person.dailyCapacity().doubleValue() / 6, 1);
        double score = match * 0.8 + capacityFactor * 0.2 - gaps.size() * 0.05;
        return new AssigneeSuggestion(
                person.id(),
                person.name(),
                person.title(),
                decimal(score),
                decimal(match),
                person.dailyCapacity(),
                gaps,
                Map.of(
                        "capabilityWeight", 0.8,
                        "capacityWeight", 0.2,
                        "roleUsedAsHardFilter", false,
                        "summary", gaps.isEmpty()
                                ? "满足全部已确认能力要求"
                                : "可参与，但需要评审或能力补位"
                )
        );
    }

    private BigDecimal decimal(double value) {
        return BigDecimal.valueOf(Math.max(0, value)).setScale(4, RoundingMode.HALF_UP);
    }
}
