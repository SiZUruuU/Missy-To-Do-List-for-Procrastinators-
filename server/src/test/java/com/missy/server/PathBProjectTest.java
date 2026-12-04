package com.missy.server;

import com.missy.server.config.Database;
import com.missy.server.exception.ApiException;
import com.missy.server.model.ProjectModels.ProjectDto;
import com.missy.server.model.ProjectModels.ProjectTaskCompletedResultDto;
import com.missy.server.model.ProjectModels.ProjectTaskDto;
import com.missy.server.repo.AuditLogRepo;
import com.missy.server.repo.ProjectRepo;
import com.missy.server.repo.UserRepo;
import com.missy.server.security.TokenStore;
import com.missy.server.service.AuthService;
import com.missy.server.service.ProjectService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

public class PathBProjectTest {

    private static Database database;
    private static UserRepo userRepo;
    private static ProjectRepo projectRepo;
    private static AuditLogRepo auditRepo;
    private static ProjectService projectService;

    private static int member1Id;
    private static int member2Id;

    @BeforeAll
    static void setup() throws Exception {
        database = new Database();
        database.verifySchemaAccess();
        TokenStore tokenStore = new TokenStore();
        auditRepo = new AuditLogRepo(database);
        userRepo = new UserRepo(database);
        projectRepo = new ProjectRepo(database);

        AuthService authService = new AuthService(database, userRepo, auditRepo, tokenStore);
        authService.seedDemoAccountsIfEmpty();

        projectService = new ProjectService(database, projectRepo, userRepo, auditRepo);

        member1Id = userRepo.findAuthByUsername("member").orElseThrow().account().userId();
        member2Id = userRepo.findAuthByUsername("member2").orElseThrow().account().userId();
    }

    @Test
    void leaderRbacJoinAndCrudSeparation() throws Exception {
        String code = "PRJ" + (System.nanoTime() % 1000000);
        ProjectDto created = projectService.createProject(member1Id, code, "CS 213 Team", "Collab board");

        try {
            assertEquals("LEADER", created.myRole());

            ProjectDto joined = projectService.joinProjectByCode(member2Id, code);
            assertEquals("MEMBER", joined.myRole());
            assertEquals(2, joined.memberCount());

            // Leader creates an OPEN project task
            ProjectTaskDto openTask = projectService.createTask(
                member1Id, created.projectId(), null, "Design ERD", "3NF diagrams", "2026-12-18", "HIGH", 50
            );
            assertEquals("OPEN", openTask.status());
            assertNull(openTask.assignedTo());

            // Non-leader MEMBER must get 403 Forbidden on task CRUD
            ApiException createDenied = assertThrows(ApiException.class, () ->
                projectService.createTask(
                    member2Id, created.projectId(), null, "Unauthorized Task", "", "2026-12-18", "LOW", 10
                )
            );
            assertEquals(403, createDenied.getStatusCode());

            ApiException deleteDenied = assertThrows(ApiException.class, () ->
                projectService.deleteTask(member2Id, created.projectId(), openTask.projectTaskId())
            );
            assertEquals(403, deleteDenied.getStatusCode());
        } finally {
            deleteProject(created.projectId());
        }
    }

    @Test
    void concurrentProjectTaskClaimHasSingleWinner() throws Exception {
        String code = "RACE" + (System.nanoTime() % 1000000);
        ProjectDto project = projectService.createProject(member1Id, code, "Race Project", "Concurrency test");

        try {
            projectService.joinProjectByCode(member2Id, code);
            ProjectTaskDto openTask = projectService.createTask(
                member1Id, project.projectId(), null, "Last Available Slot", "Race me", "2026-12-19", "MEDIUM", 25
            );

            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch startGun = new CountDownLatch(1);
            AtomicInteger winners = new AtomicInteger(0);
            AtomicInteger conflicts = new AtomicInteger(0);

            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                Future<Boolean> f1 = pool.submit(() -> runClaim(member1Id, project.projectId(), openTask.projectTaskId(), ready, startGun, winners, conflicts));
                Future<Boolean> f2 = pool.submit(() -> runClaim(member2Id, project.projectId(), openTask.projectTaskId(), ready, startGun, winners, conflicts));

                ready.await();
                startGun.countDown();

                boolean m1Won = f1.get();
                boolean m2Won = f2.get();

                assertEquals(1, winners.get(), "Exactly 1 member must claim the OPEN task");
                assertEquals(1, conflicts.get(), "Competing member must receive 409 Conflict");
                assertTrue(m1Won ^ m2Won);

                List<ProjectTaskDto> tasks = projectService.listTasks(member1Id, project.projectId(), null, null);
                assertEquals(1, tasks.size());
                assertEquals("IN_PROGRESS", tasks.get(0).status());
                assertEquals(m1Won ? member1Id : member2Id, tasks.get(0).assignedTo());
            } finally {
                pool.shutdownNow();
            }
        } finally {
            deleteProject(project.projectId());
        }
    }

    @Test
    void completeProjectTaskAwardsPointsAndTransferLeadership() throws Exception {
        String code = "XFER" + (System.nanoTime() % 1000000);
        ProjectDto project = projectService.createProject(member1Id, code, "Transfer Project", "Leader transfer");

        try {
            projectService.joinProjectByCode(member2Id, code);
            ProjectTaskDto task = projectService.createTask(
                member1Id, project.projectId(), null, "Build API", "Complete for points", "2026-12-20", "HIGH", 40
            );

            int balanceBefore = userRepo.getPointBalance(member2Id);
            projectService.claimTaskAtomic(member2Id, project.projectId(), task.projectTaskId());
            ProjectTaskCompletedResultDto completed = projectService.completeTaskAtomic(
                member2Id, project.projectId(), task.projectTaskId()
            );

            assertEquals("COMPLETED", completed.task().status());
            assertEquals(40, completed.pointsAwarded());
            assertEquals(balanceBefore + 40, completed.newPointBalance());

            // Transfer leadership from member1 -> member2
            projectService.transferLeadership(member1Id, project.projectId(), member2Id);

            // Now member2 is LEADER and can create a task
            ProjectTaskDto byNewLeader = projectService.createTask(
                member2Id, project.projectId(), null, "New Leader Task", "", "2026-12-21", "LOW", 15
            );
            assertEquals("OPEN", byNewLeader.status());

            // Old leader (now MEMBER) must get 403 on createTask
            ApiException oldLeaderDenied = assertThrows(ApiException.class, () ->
                projectService.createTask(
                    member1Id, project.projectId(), null, "Should Fail", "", "2026-12-21", "LOW", 15
                )
            );
            assertEquals(403, oldLeaderDenied.getStatusCode());

            // System-wide roles in users table remain MEMBER for both!
            assertEquals("MEMBER", userRepo.findById(member1Id).orElseThrow().roleName());
            assertEquals("MEMBER", userRepo.findById(member2Id).orElseThrow().roleName());
        } finally {
            deleteProject(project.projectId());
        }
    }

    private boolean runClaim(
        int userId, int projectId, int taskId,
        CountDownLatch ready, CountDownLatch startGun,
        AtomicInteger winners, AtomicInteger conflicts
    ) throws Exception {
        ready.countDown();
        startGun.await();
        try {
            projectService.claimTaskAtomic(userId, projectId, taskId);
            winners.incrementAndGet();
            return true;
        } catch (ApiException e) {
            if (e.getStatusCode() == 409) {
                conflicts.incrementAndGet();
                return false;
            }
            throw e;
        }
    }

    private void deleteProject(int projectId) throws Exception {
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM projects WHERE project_id = ?")) {
            ps.setInt(1, projectId);
            ps.executeUpdate();
        }
    }
}
