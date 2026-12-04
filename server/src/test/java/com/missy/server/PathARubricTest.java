package com.missy.server;

import com.missy.server.config.Database;
import com.missy.server.exception.ApiException;
import com.missy.server.model.MiniTaskDto;
import com.missy.server.model.ReportModels.DetailedTaskReportRow;
import com.missy.server.model.ReportModels.ExceptionReportDto;
import com.missy.server.model.ReportModels.SummaryReportDto;
import com.missy.server.model.TaskDto;
import com.missy.server.model.UserAccount;
import com.missy.server.repo.AuditLogRepo;
import com.missy.server.repo.GachaRepo;
import com.missy.server.repo.TaskRepo;
import com.missy.server.repo.UserRepo;
import com.missy.server.security.TokenStore;
import com.missy.server.service.AdminServices;
import com.missy.server.service.AuthService;
import com.missy.server.service.GachaService;
import com.missy.server.service.ReportService;
import com.missy.server.service.TaskService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class PathARubricTest {

    private static Database database;
    private static TokenStore tokenStore;
    private static UserRepo userRepo;
    private static TaskRepo taskRepo;
    private static GachaRepo gachaRepo;
    private static AuditLogRepo auditRepo;
    private static AuthService authService;
    private static TaskService taskService;
    private static AdminServices adminService;
    private static ReportService reportService;

    private static int memberId;
    private static int adminId;

    @BeforeAll
    static void setup() throws Exception {
        database = new Database();
        database.verifySchemaAccess();
        tokenStore = new TokenStore();
        auditRepo = new AuditLogRepo(database);
        userRepo = new UserRepo(database);
        taskRepo = new TaskRepo(database);
        gachaRepo = new GachaRepo(database);

        authService = new AuthService(database, userRepo, auditRepo, tokenStore);
        authService.seedDemoAccountsIfEmpty();

        taskService = new TaskService(database, taskRepo, userRepo, auditRepo);
        adminService = new AdminServices(database, userRepo, gachaRepo, auditRepo, tokenStore);
        reportService = new ReportService(database);

        memberId = userRepo.findAuthByUsername("member").orElseThrow().account().userId();
        adminId = userRepo.findAuthByUsername("admin").orElseThrow().account().userId();
    }

    @Test
    void tc01_coreWorkflowAndSearch() throws Exception {
        String uniqueKey = "RUBRIC-SEARCH-" + System.nanoTime();
        TaskDto created = taskService.createTask(
            memberId, null, uniqueKey + " Task", "Initial description", "2026-12-20", "HIGH", 50
        );

        try {
            List<TaskDto> found = taskService.searchTasks(memberId, uniqueKey, null, "HIGH");
            assertEquals(1, found.size(), "Search should find the created task");
            assertEquals(created.taskId(), found.get(0).taskId());

            List<TaskDto> wrongPriority = taskService.searchTasks(memberId, uniqueKey, null, "LOW");
            assertTrue(wrongPriority.isEmpty(), "Priority filter should exclude non-matching priority");

            TaskDto updated = taskService.updateTask(
                memberId, created.taskId(), null, uniqueKey + " Task",
                "Updated description", "2026-12-21", "MEDIUM", "IN_PROGRESS", 30
            );
            assertEquals("Updated description", updated.description());
            assertEquals("IN_PROGRESS", updated.status());

            List<TaskDto> afterUpdate = taskService.searchTasks(memberId, uniqueKey, "IN_PROGRESS", "MEDIUM");
            assertEquals(1, afterUpdate.size());
            assertEquals("Updated description", afterUpdate.get(0).description());
        } finally {
            try {
                taskService.deleteTask(memberId, created.taskId());
            } catch (ApiException ignored) {}
        }
    }

    @Test
    void tc02_dataIntegrityUniqueConstraints() {
        ApiException dupCosmetic = assertThrows(ApiException.class, () ->
            adminService.createCosmetic(adminId, 1, "Cozy Study Beanie", "HAT", "COMMON")
        );
        assertEquals(409, dupCosmetic.getStatusCode(), "Duplicate cosmetic name must return 409");

        ApiException dupUser = assertThrows(ApiException.class, () ->
            adminService.createUser(adminId, "member", "dup_" + System.nanoTime() + "@missy.local", "pass123", "MEMBER")
        );
        assertEquals(409, dupUser.getStatusCode(), "Duplicate username must return 409");
    }

    @Test
    void tc03_and_tcSec01_authLogoutAndAdminCreateUser() throws Exception {
        ApiException badPass = assertThrows(ApiException.class, () ->
            authService.login("member", "wrong-password-123")
        );
        assertEquals(401, badPass.getStatusCode());

        Map<String, Object> loginRes = authService.login("member", "member123");
        String token = (String) loginRes.get("token");
        assertNotNull(token);
        assertTrue(tokenStore.find(token).isPresent());

        authService.logout(token);
        assertTrue(tokenStore.find(token).isEmpty(), "Logged-out token must be invalidated");

        String testUser = "tcsec_" + System.nanoTime();
        UserAccount created = adminService.createUser(
            adminId, testUser, testUser + "@missy.local", "secret123", "MEMBER"
        );
        try {
            assertEquals("MEMBER", created.roleName());
            assertTrue(created.isActive());

            adminService.setUserActive(adminId, created.userId(), false);
            ApiException inactiveLogin = assertThrows(ApiException.class, () ->
                authService.login(testUser, "secret123")
            );
            assertEquals(401, inactiveLogin.getStatusCode(), "Deactivated account login must fail with 401");
        } finally {
            try (Connection conn = database.connect();
                 PreparedStatement ps = conn.prepareStatement("DELETE FROM users WHERE user_id = ?")) {
                ps.setInt(1, created.userId());
                ps.executeUpdate();
            }
        }
    }

    @Test
    void tc08_tc09_tc10_reportsDetailedSummaryAndException() throws Exception {
        TaskDto t1 = taskService.createTask(memberId, null, "RPT June Task 1", "In range", "2099-06-10", "HIGH", 20);
        TaskDto t2 = taskService.createTask(memberId, null, "RPT June Task 2", "In range", "2099-06-15", "LOW", 10);
        TaskDto t3Out = taskService.createTask(memberId, null, "RPT July Task 3", "Out of range", "2099-07-05", "HIGH", 40);
        TaskDto t4Draft = taskService.createTask(memberId, null, "RPT Pending Task 4", "Unfinished", "2099-06-18", "HIGH", 50);

        int b4Id = -1, b5Id = -1, b6Id = -1;
        try {
            // Seed exact completion timestamps inside isolated 2099-06 / 2099-07 window
            markCompletedAt(t1.taskId(), LocalDateTime.of(2099, 6, 10, 10, 0));
            markCompletedAt(t2.taskId(), LocalDateTime.of(2099, 6, 15, 14, 0));
            markCompletedAt(t3Out.taskId(), LocalDateTime.of(2099, 7, 5, 9, 0));

            // TC-08: Detailed report with date filter
            List<DetailedTaskReportRow> juneRows = reportService.getDetailedCompletedTasks("2099-06-01", "2099-06-30", null);
            assertEquals(2, juneRows.size(), "Detailed report must return exactly the 2 June completed tasks");
            assertTrue(juneRows.stream().noneMatch(r -> r.taskId() == t3Out.taskId()));

            // TC-09: Summary accuracy (excludes unfinished PENDING task of 50 pts)
            SummaryReportDto summary = reportService.getCompletedSummary("2099-06-01", "2099-06-30");
            assertEquals(2, summary.grandTotalTasks());
            assertEquals(30, summary.grandTotalPoints(), "20 + 10 = 30 pts (excluding 50-pt PENDING task)");
            assertTrue(summary.excludedUnfinishedTasks() >= 1);

            // TC-10: Exception report threshold boundary (4, 5, 6 against threshold 5)
            long tag = System.nanoTime();
            b4Id = insertTempBanner("EX-B4-" + tag, 4);
            b5Id = insertTempBanner("EX-B5-" + tag, 5);
            b6Id = insertTempBanner("EX-B6-" + tag, 6);

            ExceptionReportDto exc = reportService.getExceptions(5);
            int finalB4 = b4Id, finalB5 = b5Id, finalB6 = b6Id;
            assertTrue(exc.lowStockBanners().stream().anyMatch(b -> b.bannerId() == finalB4));
            assertTrue(exc.lowStockBanners().stream().anyMatch(b -> b.bannerId() == finalB5));
            assertTrue(exc.lowStockBanners().stream().noneMatch(b -> b.bannerId() == finalB6));
        } finally {
            for (int id : List.of(t1.taskId(), t2.taskId(), t3Out.taskId(), t4Draft.taskId())) {
                try {
                    taskService.deleteTask(memberId, id);
                } catch (Exception ignored) {}
            }
            for (int bid : List.of(b4Id, b5Id, b6Id)) {
                if (bid > 0) {
                    try (Connection conn = database.connect();
                         PreparedStatement ps = conn.prepareStatement("DELETE FROM gacha_banners WHERE banner_id = ?")) {
                        ps.setInt(1, bid);
                        ps.executeUpdate();
                    } catch (Exception ignored) {}
                }
            }
        }
    }

    @Test
    void tc12_auditTrailRecordsActions() throws Exception {
        assertFalse(adminService.getAuditLogs(50).isEmpty(), "Audit logs should record system actions");
        var latest = adminService.getAuditLogs(50).get(0);
        assertNotNull(latest.actionType());
        assertNotNull(latest.targetEntity());
        assertNotNull(latest.createdAt());
    }

    @Test
    void miniTasksCrudAndOwnershipIsolation() throws Exception {
        TaskDto parent = taskService.createTask(
            memberId, null, "Parent MiniTask Test " + System.nanoTime(), "Checklist test", "2026-12-25", "MEDIUM", 25
        );
        try {
            MiniTaskDto first = taskService.createMiniTask(memberId, parent.taskId(), "Step 1");
            MiniTaskDto second = taskService.createMiniTask(memberId, parent.taskId(), "Step 2");

            List<MiniTaskDto> listed = taskService.listMiniTasks(memberId, parent.taskId());
            assertEquals(2, listed.size());
            assertEquals(first.miniTaskId(), listed.get(0).miniTaskId());
            assertEquals(0, listed.get(0).sortOrder());
            assertEquals(second.miniTaskId(), listed.get(1).miniTaskId());
            assertEquals(1, listed.get(1).sortOrder());
            assertFalse(listed.get(0).isDone());

            taskService.toggleMiniTask(memberId, first.miniTaskId(), true);
            List<MiniTaskDto> afterToggle = taskService.listMiniTasks(memberId, parent.taskId());
            assertTrue(afterToggle.get(0).isDone(), "First mini-task should persist isDone = true");

            assertTrue(taskService.listMiniTasks(adminId, parent.taskId()).isEmpty());
            ApiException toggleOther = assertThrows(ApiException.class, () ->
                taskService.toggleMiniTask(adminId, first.miniTaskId(), false)
            );
            assertEquals(404, toggleOther.getStatusCode());
            ApiException deleteOther = assertThrows(ApiException.class, () ->
                taskService.deleteMiniTask(adminId, second.miniTaskId())
            );
            assertEquals(404, deleteOther.getStatusCode());

            taskService.deleteMiniTask(memberId, second.miniTaskId());
            List<MiniTaskDto> afterDelete = taskService.listMiniTasks(memberId, parent.taskId());
            assertEquals(1, afterDelete.size());
            assertEquals(first.miniTaskId(), afterDelete.get(0).miniTaskId());
        } finally {
            try {
                taskService.deleteTask(memberId, parent.taskId());
            } catch (ApiException ignored) {}
        }
    }

    private void markCompletedAt(int taskId, LocalDateTime completedAt) throws Exception {
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(
                 "UPDATE tasks SET status = 'COMPLETED', completed_at = ? WHERE task_id = ?")) {
            ps.setTimestamp(1, Timestamp.valueOf(completedAt));
            ps.setInt(2, taskId);
            ps.executeUpdate();
        }
    }

    private int insertTempBanner(String name, int stock) throws Exception {
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(
                 "INSERT INTO gacha_banners (name, pull_cost, remaining_pulls, is_active) VALUES (?, 50, ?, TRUE) RETURNING banner_id")) {
            ps.setString(1, name);
            ps.setInt(2, stock);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }
}
