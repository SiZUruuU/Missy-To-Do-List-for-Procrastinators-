package com.missy.server;

import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.missy.server.config.Database;
import com.missy.server.exception.ApiException;
import com.missy.server.repo.AuditLogRepo;
import com.missy.server.repo.GachaRepo;
import com.missy.server.repo.ProjectRepo;
import com.missy.server.repo.TaskRepo;
import com.missy.server.repo.UserRepo;
import com.missy.server.security.SessionUser;
import com.missy.server.security.TokenStore;
import com.missy.server.service.AdminServices;
import com.missy.server.service.AuthService;
import com.missy.server.service.GachaService;
import com.missy.server.service.ProjectService;
import com.missy.server.service.ReportService;
import com.missy.server.service.TaskService;
import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.json.JavalinJackson;

import java.sql.SQLException;
import java.util.Map;

public class ServerMain {

    private static final String ATTR_USER = "sessionUser";
    private static final String ATTR_TOKEN = "sessionToken";

    public record RegisterReq(String username, String email, String password) {}
    public record LoginReq(String username, String password) {}
    public record TaskReq(Integer groupId, String title, String description, String deadline, String priority, String status, Integer rewardPoints) {}
    public record GroupReq(String groupName, String colorHex) {}
    public record MiniTaskReq(String title, Boolean isDone) {}
    public record StatusReq(Boolean isActive) {}
    public record StockReq(Integer remainingPulls) {}
    public record CosmeticReq(Integer bannerId, String name, String category, String rarity) {}
    public record AdminCreateUserReq(String username, String email, String password, String roleName) {}
    public record CreateProjectReq(String projectCode, String name, String description) {}
    public record JoinProjectReq(String projectCode) {}
    public record TransferLeaderReq(Integer newLeaderUserId) {}
    public record ProjectTaskReq(Integer assignedTo, String title, String description, String deadline, String priority, String status, Integer rewardPoints) {}

    public static void main(String[] args) {
        Database database = new Database();

        try {
            database.verifySchemaAccess();
            System.out.println("[MISSY SERVER] Connected to PostgreSQL (missydb) as least-privilege role.");
        } catch (SQLException e) {
            System.err.println("[MISSY SERVER] Startup aborted: " + e.getMessage());
            System.exit(1);
        }

        TokenStore tokenStore = new TokenStore();
        AuditLogRepo auditRepo = new AuditLogRepo(database);
        UserRepo userRepo = new UserRepo(database);
        TaskRepo taskRepo = new TaskRepo(database);
        GachaRepo gachaRepo = new GachaRepo(database);
        ProjectRepo projectRepo = new ProjectRepo(database);

        AuthService authService = new AuthService(database, userRepo, auditRepo, tokenStore);
        TaskService taskService = new TaskService(database, taskRepo, userRepo, auditRepo);
        GachaService gachaService = new GachaService(database, gachaRepo, userRepo, auditRepo);
        ProjectService projectService = new ProjectService(database, projectRepo, userRepo, auditRepo);
        AdminServices adminService = new AdminServices(database, userRepo, gachaRepo, auditRepo, tokenStore);
        ReportService reportService = new ReportService(database);

        try {
            authService.seedDemoAccountsIfEmpty();
        } catch (SQLException e) {
            System.err.println("[MISSY SERVER] Failed to seed demo accounts: " + e.getMessage());
            System.exit(1);
        }

        Javalin app = Javalin.create(config -> {
            config.jsonMapper(new JavalinJackson().updateMapper(mapper -> {
                mapper.registerModule(new JavaTimeModule());
                mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
            }));
        });

        // Clean JSON errors
        app.exception(ApiException.class, (e, ctx) ->
            ctx.status(e.getStatusCode()).json(Map.of("error", e.getMessage()))
        );
        app.exception(IllegalStateException.class, (e, ctx) ->
            ctx.status(500).json(Map.of("error", e.getMessage()))
        );
        app.exception(SQLException.class, (e, ctx) -> {
            e.printStackTrace();
            ctx.status(500).json(Map.of("error", "Database error: " + e.getMessage()));
        });

        // Server-enforced Auth (401) & RBAC (403) middleware
        app.before("/api/*", ctx -> {
            String path = ctx.path();
            if (path.equals("/api/health")
                || path.equals("/api/auth/login")
                || path.equals("/api/auth/register")) {
                return;
            }

            String token = extractBearerToken(ctx);
            SessionUser user = tokenStore.find(token)
                .orElseThrow(() -> ApiException.unauthorized("Missing, expired, or logged-out token"));

            ctx.attribute(ATTR_USER, user);
            ctx.attribute(ATTR_TOKEN, token);

            if (path.startsWith("/api/admin/") && !"ADMIN".equals(user.roleName())) {
                throw ApiException.forbidden("Forbidden: ADMIN role required");
            }
            if ((path.startsWith("/api/tasks")
                || path.startsWith("/api/groups")
                || path.startsWith("/api/mini-tasks")
                || path.startsWith("/api/gacha")
                || path.startsWith("/api/projects"))
                && !"MEMBER".equals(user.roleName())) {
                throw ApiException.forbidden("Forbidden: MEMBER role required (admins cannot access private user tasks)");
            }
        });

        // Public endpoints
        app.get("/api/health", ctx -> {
            database.verifySchemaAccess();
            ctx.json(Map.of("status", "ok", "database", "missydb connected"));
        });

        app.post("/api/auth/register", ctx -> {
            RegisterReq req = ctx.bodyAsClass(RegisterReq.class);
            ctx.status(201).json(authService.registerMember(req.username(), req.email(), req.password()));
        });

        app.post("/api/auth/login", ctx -> {
            LoginReq req = ctx.bodyAsClass(LoginReq.class);
            ctx.json(authService.login(req.username(), req.password()));
        });

        // Authenticated endpoints
        app.post("/api/auth/logout", ctx -> {
            authService.logout(ctx.attribute(ATTR_TOKEN));
            ctx.json(Map.of("message", "Logged out successfully"));
        });

        app.get("/api/auth/me", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            ctx.json(authService.getProfile(user.userId()));
        });

        // MEMBER endpoints: Tasks, Groups, Mini-Tasks
        app.get("/api/tasks", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            ctx.json(taskService.searchTasks(
                user.userId(),
                ctx.queryParam("q"),
                ctx.queryParam("status"),
                ctx.queryParam("priority")
            ));
        });

        app.post("/api/tasks", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            TaskReq req = ctx.bodyAsClass(TaskReq.class);
            ctx.status(201).json(taskService.createTask(
                user.userId(), req.groupId(), req.title(), req.description(),
                req.deadline(), req.priority(), req.rewardPoints()
            ));
        });

        app.put("/api/tasks/{id}", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            int taskId = parseId(ctx.pathParam("id"));
            TaskReq req = ctx.bodyAsClass(TaskReq.class);
            ctx.json(taskService.updateTask(
                user.userId(), taskId, req.groupId(), req.title(), req.description(),
                req.deadline(), req.priority(), req.status(), req.rewardPoints()
            ));
        });

        app.delete("/api/tasks/{id}", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            int taskId = parseId(ctx.pathParam("id"));
            taskService.deleteTask(user.userId(), taskId);
            ctx.json(Map.of("deleted", true, "taskId", taskId));
        });

        // Transaction A: Atomic Task Completion (TC-05 Commit & TC-06 Rollback)
        app.post("/api/tasks/{id}/complete", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            int taskId = parseId(ctx.pathParam("id"));
            boolean simulateFailure = "true".equalsIgnoreCase(ctx.queryParam("simulateFailure"));
            ctx.json(taskService.completeTaskAtomic(user.userId(), taskId, simulateFailure));
        });

        app.get("/api/groups", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            ctx.json(taskService.listGroups(user.userId()));
        });

        app.post("/api/groups", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            GroupReq req = ctx.bodyAsClass(GroupReq.class);
            ctx.status(201).json(taskService.createGroup(user.userId(), req.groupName(), req.colorHex()));
        });

        app.delete("/api/groups/{id}", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            int groupId = parseId(ctx.pathParam("id"));
            taskService.deleteGroup(user.userId(), groupId);
            ctx.json(Map.of("deleted", true, "groupId", groupId));
        });

        app.get("/api/tasks/{id}/mini-tasks", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            ctx.json(taskService.listMiniTasks(user.userId(), parseId(ctx.pathParam("id"))));
        });

        app.post("/api/tasks/{id}/mini-tasks", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            MiniTaskReq req = ctx.bodyAsClass(MiniTaskReq.class);
            ctx.status(201).json(taskService.createMiniTask(user.userId(), parseId(ctx.pathParam("id")), req.title()));
        });

        app.patch("/api/mini-tasks/{id}", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            MiniTaskReq req = ctx.bodyAsClass(MiniTaskReq.class);
            boolean done = req.isDone() != null && req.isDone();
            taskService.toggleMiniTask(user.userId(), parseId(ctx.pathParam("id")), done);
            ctx.json(Map.of("updated", true, "isDone", done));
        });

        app.delete("/api/mini-tasks/{id}", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            int miniTaskId = parseId(ctx.pathParam("id"));
            taskService.deleteMiniTask(user.userId(), miniTaskId);
            ctx.json(Map.of("deleted", true, "miniTaskId", miniTaskId));
        });

        // MEMBER endpoints: Limited-Stock Gacha (Transaction B)
        app.get("/api/gacha/banners", ctx -> ctx.json(gachaService.listActiveBanners()));

        app.post("/api/gacha/banners/{id}/pull", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            ctx.json(gachaService.pullFromBannerAtomic(user.userId(), parseId(ctx.pathParam("id"))));
        });

        app.get("/api/gacha/inventory", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            ctx.json(gachaService.listInventory(user.userId()));
        });

        // MEMBER endpoints: Collaborative Projects & Project-Scoped LEADER RBAC
        app.get("/api/projects", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            ctx.json(projectService.listProjects(user.userId()));
        });

        app.post("/api/projects", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            CreateProjectReq req = ctx.bodyAsClass(CreateProjectReq.class);
            ctx.status(201).json(projectService.createProject(
                user.userId(), req.projectCode(), req.name(), req.description()
            ));
        });

        app.post("/api/projects/join", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            JoinProjectReq req = ctx.bodyAsClass(JoinProjectReq.class);
            ctx.json(projectService.joinProjectByCode(user.userId(), req.projectCode()));
        });

        app.get("/api/projects/{projectId}/members", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            ctx.json(projectService.listMembers(user.userId(), parseId(ctx.pathParam("projectId"))));
        });

        app.post("/api/projects/{projectId}/transfer-leader", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            int projectId = parseId(ctx.pathParam("projectId"));
            TransferLeaderReq req = ctx.bodyAsClass(TransferLeaderReq.class);
            if (req.newLeaderUserId() == null || req.newLeaderUserId() <= 0) {
                throw ApiException.badRequest("newLeaderUserId is required");
            }
            projectService.transferLeadership(user.userId(), projectId, req.newLeaderUserId());
            ctx.json(Map.of("transferred", true, "projectId", projectId, "newLeaderUserId", req.newLeaderUserId()));
        });

        app.delete("/api/projects/{projectId}/members/{userId}", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            int projectId = parseId(ctx.pathParam("projectId"));
            int targetUserId = parseId(ctx.pathParam("userId"));
            projectService.removeMember(user.userId(), projectId, targetUserId);
            ctx.json(Map.of("removed", true, "projectId", projectId, "userId", targetUserId));
        });

        app.get("/api/projects/{projectId}/tasks", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            int projectId = parseId(ctx.pathParam("projectId"));
            ctx.json(projectService.listTasks(
                user.userId(), projectId, ctx.queryParam("q"), ctx.queryParam("status")
            ));
        });

        app.post("/api/projects/{projectId}/tasks", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            int projectId = parseId(ctx.pathParam("projectId"));
            ProjectTaskReq req = ctx.bodyAsClass(ProjectTaskReq.class);
            ctx.status(201).json(projectService.createTask(
                user.userId(), projectId, req.assignedTo(), req.title(), req.description(),
                req.deadline(), req.priority(), req.rewardPoints()
            ));
        });

        app.put("/api/projects/{projectId}/tasks/{taskId}", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            int projectId = parseId(ctx.pathParam("projectId"));
            int taskId = parseId(ctx.pathParam("taskId"));
            ProjectTaskReq req = ctx.bodyAsClass(ProjectTaskReq.class);
            ctx.json(projectService.updateTask(
                user.userId(), projectId, taskId, req.assignedTo(), req.title(), req.description(),
                req.deadline(), req.priority(), req.status(), req.rewardPoints()
            ));
        });

        app.delete("/api/projects/{projectId}/tasks/{taskId}", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            int projectId = parseId(ctx.pathParam("projectId"));
            int taskId = parseId(ctx.pathParam("taskId"));
            projectService.deleteTask(user.userId(), projectId, taskId);
            ctx.json(Map.of("deleted", true, "projectId", projectId, "projectTaskId", taskId));
        });

        app.post("/api/projects/{projectId}/tasks/{taskId}/claim", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            int projectId = parseId(ctx.pathParam("projectId"));
            int taskId = parseId(ctx.pathParam("taskId"));
            ctx.json(projectService.claimTaskAtomic(user.userId(), projectId, taskId));
        });

        app.post("/api/projects/{projectId}/tasks/{taskId}/complete", ctx -> {
            SessionUser user = ctx.attribute(ATTR_USER);
            int projectId = parseId(ctx.pathParam("projectId"));
            int taskId = parseId(ctx.pathParam("taskId"));
            ctx.json(projectService.completeTaskAtomic(user.userId(), projectId, taskId));
        });

        // ADMIN endpoints
        app.get("/api/admin/users", ctx -> ctx.json(adminService.listUsers()));

        app.post("/api/admin/users", ctx -> {
            SessionUser admin = ctx.attribute(ATTR_USER);
            AdminCreateUserReq req = ctx.bodyAsClass(AdminCreateUserReq.class);
            ctx.status(201).json(adminService.createUser(
                admin.userId(), req.username(), req.email(), req.password(), req.roleName()
            ));
        });

        app.patch("/api/admin/users/{id}/status", ctx -> {
            SessionUser admin = ctx.attribute(ATTR_USER);
            StatusReq req = ctx.bodyAsClass(StatusReq.class);
            if (req.isActive() == null) {
                throw ApiException.badRequest("isActive boolean is required");
            }
            int targetId = parseId(ctx.pathParam("id"));
            adminService.setUserActive(admin.userId(), targetId, req.isActive());
            ctx.json(Map.of("updated", true, "userId", targetId, "isActive", req.isActive()));
        });

        app.get("/api/admin/banners", ctx -> ctx.json(adminService.listAllBanners()));

        app.patch("/api/admin/banners/{id}/stock", ctx -> {
            SessionUser admin = ctx.attribute(ATTR_USER);
            StockReq req = ctx.bodyAsClass(StockReq.class);
            if (req.remainingPulls() == null) {
                throw ApiException.badRequest("remainingPulls is required");
            }
            int bannerId = parseId(ctx.pathParam("id"));
            adminService.updateBannerStock(admin.userId(), bannerId, req.remainingPulls());
            ctx.json(Map.of("updated", true, "bannerId", bannerId, "remainingPulls", req.remainingPulls()));
        });

        app.post("/api/admin/cosmetics", ctx -> {
            SessionUser admin = ctx.attribute(ATTR_USER);
            CosmeticReq req = ctx.bodyAsClass(CosmeticReq.class);
            if (req.bannerId() == null) {
                throw ApiException.badRequest("bannerId is required");
            }
            ctx.status(201).json(adminService.createCosmetic(
                admin.userId(), req.bannerId(), req.name(), req.category(), req.rarity()
            ));
        });

        app.get("/api/admin/analytics", ctx -> ctx.json(adminService.getSystemAnalytics()));

        app.get("/api/admin/audit-logs", ctx -> ctx.json(adminService.getAuditLogs(50)));

        app.get("/api/admin/reports/detailed", ctx ->
            ctx.json(reportService.getDetailedCompletedTasks(
                ctx.queryParam("from"),
                ctx.queryParam("to"),
                ctx.queryParam("priority")
            ))
        );

        app.get("/api/admin/reports/summary", ctx ->
            ctx.json(reportService.getCompletedSummary(
                ctx.queryParam("from"),
                ctx.queryParam("to")
            ))
        );

        app.get("/api/admin/reports/exceptions", ctx -> {
            String raw = ctx.queryParam("threshold");
            int threshold = 5;
            if (raw != null && !raw.isBlank()) {
                try {
                    threshold = Integer.parseInt(raw.trim());
                } catch (NumberFormatException e) {
                    throw ApiException.badRequest("threshold must be a non-negative integer");
                }
            }
            ctx.json(reportService.getExceptions(threshold));
        });

        int port = database.getServerPort();
        app.start(port);
        System.out.println("[MISSY SERVER] Running on http://localhost:" + port);
        System.out.println("[MISSY SERVER] Demo logins -> MEMBER: member/member123 | ADMIN: admin/admin123");
    }

    private static String extractBearerToken(Context ctx) {
        String header = ctx.header("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            return null;
        }
        return header.substring("Bearer ".length()).trim();
    }

    private static int parseId(String raw) {
        try {
            int id = Integer.parseInt(raw);
            if (id <= 0) {
                throw ApiException.badRequest("ID must be positive");
            }
            return id;
        } catch (NumberFormatException e) {
            throw ApiException.badRequest("Invalid numeric ID: " + raw);
        }
    }
}
