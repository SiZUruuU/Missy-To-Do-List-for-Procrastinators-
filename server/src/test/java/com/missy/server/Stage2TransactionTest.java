package com.missy.server;

import com.missy.server.config.Database;
import com.missy.server.exception.ApiException;
import com.missy.server.model.GachaModels.GachaBannerDto;
import com.missy.server.model.GachaModels.GachaPullResultDto;
import com.missy.server.model.TaskCompletedResultDto;
import com.missy.server.model.TaskDto;
import com.missy.server.repo.AuditLogRepo;
import com.missy.server.repo.GachaRepo;
import com.missy.server.repo.TaskRepo;
import com.missy.server.repo.UserRepo;
import com.missy.server.security.TokenStore;
import com.missy.server.service.AdminServices;
import com.missy.server.service.AuthService;
import com.missy.server.service.GachaService;
import com.missy.server.service.TaskService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

public class Stage2TransactionTest {

    private static Database database;
    private static UserRepo userRepo;
    private static TaskRepo taskRepo;
    private static GachaRepo gachaRepo;
    private static AuditLogRepo auditRepo;
    private static TaskService taskService;
    private static GachaService gachaService;
    private static AdminServices adminService;

    private static int member1Id;
    private static int member2Id;
    private static int adminId;

    @BeforeAll
    static void setup() throws Exception {
        database = new Database();
        database.verifySchemaAccess();
        TokenStore tokenStore = new TokenStore();
        auditRepo = new AuditLogRepo(database);
        userRepo = new UserRepo(database);
        taskRepo = new TaskRepo(database);
        gachaRepo = new GachaRepo(database);

        AuthService authService = new AuthService(database, userRepo, auditRepo, tokenStore);
        authService.seedDemoAccountsIfEmpty();

        taskService = new TaskService(database, taskRepo, userRepo, auditRepo);
        gachaService = new GachaService(database, gachaRepo, userRepo, auditRepo);
        adminService = new AdminServices(database, userRepo, gachaRepo, auditRepo, tokenStore);

        member1Id = userRepo.findAuthByUsername("member").orElseThrow().account().userId();
        member2Id = userRepo.findAuthByUsername("member2").orElseThrow().account().userId();
        adminId = userRepo.findAuthByUsername("admin").orElseThrow().account().userId();
    }

    @Test
    void tc05_and_tc06_atomicTaskCompletionCommitAndRollback() throws Exception {
        TaskDto created = taskService.createTask(
            member1Id, null, "JUnit ACID Task", "Testing rollback & commit", "2026-12-10", "HIGH", 50
        );
        int balanceBefore = userRepo.getPointBalance(member1Id);

        // TC-06: Simulated mid-transaction failure must roll back BOTH task & points
        assertThrows(IllegalStateException.class,
            () -> taskService.completeTaskAtomic(member1Id, created.taskId(), true));

        assertEquals(balanceBefore, userRepo.getPointBalance(member1Id), "Rollback must leave points unchanged");
        TaskDto afterRollback = taskService.listTasks(member1Id).stream()
            .filter(t -> t.taskId() == created.taskId()).findFirst().orElseThrow();
        assertEquals("PENDING", afterRollback.status(), "Rollback must leave task PENDING");

        // TC-05: Normal completion commits atomically
        TaskCompletedResultDto result = taskService.completeTaskAtomic(member1Id, created.taskId(), false);
        assertEquals("COMPLETED", result.task().status());
        assertEquals(balanceBefore + 50, result.newPointBalance());
        assertTrue(result.currentStreak() >= 1);

        // Duplicate completion blocked
        ApiException dup = assertThrows(ApiException.class,
            () -> taskService.completeTaskAtomic(member1Id, created.taskId(), false));
        assertEquals(409, dup.getStatusCode());
    }

    @Test
    void tc07_concurrentGachaPullOnStockOneHasExactlyOneWinner() throws Exception {
        GachaBannerDto limited = adminService.listAllBanners().stream()
            .filter(b -> b.name().contains("Limited"))
            .findFirst().orElseThrow();
        int bannerId = limited.bannerId();
        int pullCost = limited.pullCost();

        // Reset banner stock to 1 so this concurrency test is 100% repeatable
        adminService.updateBannerStock(adminId, bannerId, 1);

        ensureMinBalance(member1Id, pullCost);
        ensureMinBalance(member2Id, pullCost);

        int m1Before = userRepo.getPointBalance(member1Id);
        int m2Before = userRepo.getPointBalance(member2Id);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch startGun = new CountDownLatch(1);
        AtomicInteger winners = new AtomicInteger(0);
        AtomicInteger conflicts = new AtomicInteger(0);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> f1 = pool.submit(() -> runPull(member1Id, bannerId, ready, startGun, winners, conflicts));
            Future<Boolean> f2 = pool.submit(() -> runPull(member2Id, bannerId, ready, startGun, winners, conflicts));

            ready.await();
            startGun.countDown();

            boolean m1Won = f1.get();
            boolean m2Won = f2.get();

            assertEquals(1, winners.get(), "Exactly 1 session must win the last capsule");
            assertEquals(1, conflicts.get(), "Exactly 1 session must fail cleanly with 409 Conflict");
            assertTrue(m1Won ^ m2Won, "Exactly one of member1 or member2 must win");

            int m1After = userRepo.getPointBalance(member1Id);
            int m2After = userRepo.getPointBalance(member2Id);

            if (m1Won) {
                assertEquals(m1Before - pullCost, m1After, "Winner must spend pullCost");
                assertEquals(m2Before, m2After, "Rejected user must lose 0 points");
            } else {
                assertEquals(m2Before - pullCost, m2After, "Winner must spend pullCost");
                assertEquals(m1Before, m1After, "Rejected user must lose 0 points");
            }

            int finalStock = adminService.listAllBanners().stream()
                .filter(b -> b.bannerId() == bannerId).findFirst().orElseThrow().remainingPulls();
            assertEquals(0, finalStock, "Final banner stock must be 0 (never negative)");
        } finally {
            pool.shutdownNow();
        }
    }

    private boolean runPull(
        int userId, int bannerId,
        CountDownLatch ready, CountDownLatch startGun,
        AtomicInteger winners, AtomicInteger conflicts
    ) throws Exception {
        ready.countDown();
        startGun.await();
        try {
            GachaPullResultDto res = gachaService.pullFromBannerAtomic(userId, bannerId);
            assertEquals(0, res.remainingBannerPulls());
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

    private void ensureMinBalance(int userId, int needed) throws Exception {
        int current = userRepo.getPointBalance(userId);
        if (current < needed) {
            int topUp = needed - current + 50;
            try (Connection conn = database.connect();
                 PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO point_transactions (user_id, points_delta, reason, note)
                     VALUES (?, ?, 'ADMIN_ADJUSTMENT', 'TC-07 test top-up')
                     """)) {
                ps.setInt(1, userId);
                ps.setInt(2, topUp);
                ps.executeUpdate();
            }
        }
    }
}
