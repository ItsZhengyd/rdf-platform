package com.rdfplatform.planning;

import com.rdfplatform.capability.CapabilityModels;
import com.rdfplatform.capability.PeopleRepository;
import com.rdfplatform.project.ProjectAccessService;
import com.rdfplatform.semantic.OutboxService;
import com.rdfplatform.shared.AuditLog;
import com.rdfplatform.shared.PlatformException;
import com.rdfplatform.shared.WorkerClient;
import com.rdfplatform.work.TaskRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.rdfplatform.planning.PlanningModels.SchedulePlan;
import static com.rdfplatform.planning.PlanningModels.TimeBlock;

@Service
public class PlanningService {
    private final TaskRepository tasks;
    private final PeopleRepository people;
    private final WorkerClient worker;
    private final PlanRepository plans;
    private final AuditLog audit;
    private final JdbcClient jdbc;
    private final OutboxService outbox;
    private final ProjectAccessService projectAccess;

    public PlanningService(
            TaskRepository tasks,
            PeopleRepository people,
            WorkerClient worker,
            PlanRepository plans,
            AuditLog audit,
            JdbcClient jdbc,
            OutboxService outbox,
            ProjectAccessService projectAccess
    ) {
        this.tasks = tasks;
        this.people = people;
        this.worker = worker;
        this.plans = plans;
        this.audit = audit;
        this.jdbc = jdbc;
        this.outbox = outbox;
        this.projectAccess = projectAccess;
    }

    public SchedulePlan get(UUID id, UUID actorId) {
        SchedulePlan plan = plans.find(id);
        projectAccess.requireReadable(plan.projectId(), actorId);
        return plan;
    }

    @Transactional
    public SchedulePlan simulate(UUID projectId, LocalDate startDate, int horizonDays, UUID actorId) {
        projectAccess.requireReadable(projectId, actorId);
        var projectTasks = tasks.findByProject(projectId);
        if (projectTasks.isEmpty()) {
            throw new PlatformException(422, "NO_CONFIRMED_TASKS", "请先确认至少一个候选任务");
        }
        LocalDate deadline = jdbc.sql("select deadline from projects where id = :id")
                .param("id", projectId)
                .query(LocalDate.class)
                .optional()
                .orElse(null);
        var requestTasks = projectTasks.stream()
                .map(task -> new WorkerClient.ScheduleTask(
                        task.id().toString(),
                        task.title(),
                        task.effortHours().doubleValue(),
                        task.priority(),
                        deadline,
                        task.requirements()
                ))
                .toList();
        var requestPeople = people.findAll().stream()
                .filter(CapabilityModels.Person::active)
                .map(person -> new WorkerClient.SchedulePerson(
                        person.id().toString(),
                        person.name(),
                        person.dailyCapacity().doubleValue(),
                        person.capabilities().stream()
                                .map(item -> new WorkerClient.PersonCapability(
                                        item.code(), item.label(), item.level(), item.confirmed()
                                ))
                                .toList()
                ))
                .toList();
        var response = worker.schedule(new WorkerClient.ScheduleRequest(
                projectId.toString(),
                startDate,
                horizonDays,
                2,
                requestTasks,
                requestPeople
        ));
        if (response == null || !"FEASIBLE".equals(response.status())) {
            throw new PlatformException(
                    422,
                    "SCHEDULE_INFEASIBLE",
                    response == null ? "排程未返回结果" : response.explanation()
            );
        }
        SchedulePlan plan = plans.create(projectId, response);
        audit.append(
                plan.uri(),
                "SCHEDULE_PLAN_SIMULATED",
                actorId,
                Map.of("taskCount", projectTasks.size(), "blockCount", response.blocks().size())
        );
        project(plan, "SCHEDULE_PLAN_SIMULATED");
        return plan;
    }

    @Transactional
    public SchedulePlan submit(UUID id, UUID actorId) {
        SchedulePlan plan = plans.find(id);
        projectAccess.requireReadable(plan.projectId(), actorId);
        plans.submit(id, actorId);
        audit.append(plan.uri(), "SCHEDULE_PLAN_SUBMITTED", actorId, Map.of());
        project(plan, "SCHEDULE_PLAN_SUBMITTED");
        return plans.find(id);
    }

    @Transactional
    public SchedulePlan decide(UUID id, UUID actorId, boolean approved, String comment) {
        SchedulePlan plan = plans.find(id);
        projectAccess.requireReadable(plan.projectId(), actorId);
        if (!hasApprovalResponsibility(actorId, plan.projectId())) {
            throw new PlatformException(
                    403,
                    "APPROVAL_RESPONSIBILITY_REQUIRED",
                    "当前人员不是该项目的责任审批人"
            );
        }
        if (approved) {
            plans.approve(id, actorId);
        } else {
            plans.reject(id, actorId);
        }
        audit.append(
                plan.uri(),
                approved ? "SCHEDULE_PLAN_APPROVED" : "SCHEDULE_PLAN_REJECTED",
                actorId,
                Map.of("comment", comment == null ? "" : comment)
        );
        project(plan, approved ? "SCHEDULE_PLAN_APPROVED" : "SCHEDULE_PLAN_REJECTED");
        return plans.find(id);
    }

    @Transactional
    public SchedulePlan apply(UUID id, UUID actorId) {
        SchedulePlan plan = plans.find(id);
        projectAccess.requireReadable(plan.projectId(), actorId);
        if (!actorId.equals(plan.approvedBy())) {
            throw new PlatformException(403, "APPROVER_REQUIRED", "只有本次计划审批人可以应用计划");
        }
        plans.apply(id);
        audit.append(plan.uri(), "SCHEDULE_PLAN_APPLIED", actorId, Map.of());
        project(plan, "SCHEDULE_PLAN_APPLIED");
        return plans.find(id);
    }

    public List<TimeBlock> myWork(UUID personId, UUID actorId) {
        if (!personId.equals(actorId)) {
            throw new PlatformException(403, "SELF_WORK_REQUIRED", "只能查看本人的工作日历");
        }
        return plans.activeBlocks(personId);
    }

    private boolean hasApprovalResponsibility(UUID actorId, UUID projectId) {
        return people.findById(actorId).roleBindings().stream().anyMatch(binding -> {
            String role = String.valueOf(binding.get("role"));
            String scopeType = String.valueOf(binding.get("scopeType"));
            String scopeId = String.valueOf(binding.get("scopeId"));
            boolean projectManager = "PROJECT_MANAGER".equals(role)
                    && "PROJECT".equals(scopeType)
                    && projectId.toString().equals(scopeId);
            boolean workspaceApprover = "RESOURCE_APPROVER".equals(role)
                    && "WORKSPACE".equals(scopeType);
            return projectManager || workspaceApprover;
        });
    }

    private void project(SchedulePlan plan, String eventType) {
        outbox.append(plan.uri(), System.currentTimeMillis(), eventType, plan.projectId(), Map.of());
    }
}
