package com.rdfplatform;

import com.rdfplatform.capability.PeopleRepository;
import com.rdfplatform.planning.PlanRepository;
import com.rdfplatform.planning.PlanningService;
import com.rdfplatform.project.ProjectAccessService;
import com.rdfplatform.semantic.OutboxService;
import com.rdfplatform.shared.AuditLog;
import com.rdfplatform.shared.PlatformException;
import com.rdfplatform.shared.WorkerClient;
import com.rdfplatform.source.ArtifactRepository;
import com.rdfplatform.work.TaskRepository;
import com.rdfplatform.work.TaskService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProjectAuthorizationTest {
    @Mock ArtifactRepository artifacts;
    @Mock TaskRepository tasks;
    @Mock PeopleRepository people;
    @Mock AuditLog audit;
    @Mock OutboxService outbox;
    @Mock ProjectAccessService access;
    @Mock WorkerClient worker;
    @Mock PlanRepository plans;
    @Mock JdbcClient jdbc;

    private TaskService taskService;
    private PlanningService planningService;

    @BeforeEach
    void setUp() {
        taskService = new TaskService(artifacts, tasks, people, audit, outbox, access);
        planningService = new PlanningService(
                tasks, people, worker, plans, audit, jdbc, outbox, access
        );
    }

    @Test
    void candidateConfirmationStopsBeforeReadingOrMutatingWhenProjectAccessIsDenied() {
        UUID actorId = UUID.randomUUID();
        UUID candidateId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        when(artifacts.projectIdForCandidate(candidateId)).thenReturn(projectId);
        doThrow(forbidden()).when(access).requireReadable(projectId, actorId);

        assertThrows(PlatformException.class, () -> taskService.confirm(candidateId, actorId));

        verify(artifacts, never()).candidate(candidateId);
        verifyNoInteractions(tasks);
        verifyNoInteractions(outbox);
    }

    @Test
    void scheduleSimulationStopsBeforeReadingTasksOrCallingWorkerWhenAccessIsDenied() {
        UUID actorId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        doThrow(forbidden()).when(access).requireReadable(projectId, actorId);

        assertThrows(PlatformException.class, () -> planningService.simulate(
                projectId, LocalDate.now(), 30, actorId
        ));

        verify(tasks, never()).findByProject(projectId);
        verifyNoInteractions(worker);
        verifyNoInteractions(plans);
    }

    @Test
    void myWorkEndpointCannotBeUsedToReadAnotherPersonsCalendar() {
        UUID actorId = UUID.randomUUID();
        UUID otherPersonId = UUID.randomUUID();

        assertThrows(
                PlatformException.class,
                () -> planningService.myWork(otherPersonId, actorId)
        );

        verify(plans, never()).activeBlocks(otherPersonId);
    }

    private static PlatformException forbidden() {
        return new PlatformException(403, "PROJECT_ACCESS_REQUIRED", "forbidden");
    }
}
