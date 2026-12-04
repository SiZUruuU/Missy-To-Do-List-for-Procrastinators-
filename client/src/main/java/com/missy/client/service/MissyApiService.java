package com.missy.client.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.missy.client.event.ClientEvents.AdminDataChangedEvent;
import com.missy.client.event.ClientEvents.AuthChangedEvent;
import com.missy.client.event.ClientEvents.GachaPulledEvent;
import com.missy.client.event.ClientEvents.ProjectChangedEvent;
import com.missy.client.event.ClientEvents.TaskCompletedEvent;
import com.missy.client.event.ClientEvents.TaskCreatedEvent;
import com.missy.client.event.ClientEvents.TaskDeletedEvent;
import com.missy.client.event.ClientEvents.TaskUpdatedEvent;
import com.missy.client.event.EventBus;
import com.missy.client.model.ClientModels.AuditLogEntry;
import com.missy.client.model.ClientModels.Cosmetic;
import com.missy.client.model.ClientModels.DetailedTaskReportRow;
import com.missy.client.model.ClientModels.ExceptionReport;
import com.missy.client.model.ClientModels.GachaBanner;
import com.missy.client.model.ClientModels.GachaPullResult;
import com.missy.client.model.ClientModels.LoginResponse;
import com.missy.client.model.ClientModels.MiniTaskItem;
import com.missy.client.model.ClientModels.OverdueTaskRow;
import com.missy.client.model.ClientModels.ProfileSummary;
import com.missy.client.model.ClientModels.ProjectMember;
import com.missy.client.model.ClientModels.ProjectSummary;
import com.missy.client.model.ClientModels.ProjectTaskCompletedResult;
import com.missy.client.model.ClientModels.ProjectTaskItem;
import com.missy.client.model.ClientModels.SummaryReport;
import com.missy.client.model.ClientModels.SystemAnalytics;
import com.missy.client.model.ClientModels.TaskCompletedResult;
import com.missy.client.model.ClientModels.TaskItem;
import com.missy.client.model.ClientModels.UserAccount;
import com.missy.client.model.ClientModels.UserCosmetic;
import com.missy.client.net.ApiClient;
import com.missy.client.net.ApiClient.ApiClientException;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * High-level client API service.
 * Call these methods off the EDT (inside SwingWorker); EventBus refresh events
 * are published on the Swing EDT ONLY AFTER the server confirms HTTP 2xx.
 */
public class MissyApiService {

    private static final Path SESSION_FILE =
        Path.of(System.getProperty("user.home"), ".missy-todo", "client-session.token");

    private final ApiClient api;
    private final EventBus eventBus;
    private volatile UserAccount currentUser;

    public MissyApiService(ApiClient api, EventBus eventBus) {
        this.api = Objects.requireNonNull(api, "ApiClient cannot be null");
        this.eventBus = Objects.requireNonNull(eventBus, "EventBus cannot be null");
    }

    public UserAccount getCurrentUser() {
        return currentUser;
    }

    public String getBaseUrl() {
        return api.getBaseUrl();
    }

    // ---- Auth ----

    public UserAccount login(String username, String password) {
        return login(username, password, true);
    }

    public UserAccount login(String username, String password, boolean rememberMe) {
        LoginResponse res = api.post(
            "/api/auth/login",
            Map.of("username", username, "password", password),
            LoginResponse.class
        );
        api.setToken(res.token());
        this.currentUser = res.user();
        if (rememberMe) {
            saveToken(res.token());
        }
        eventBus.publishOnEdt(new AuthChangedEvent(true, res.user().username(), res.user().roleName()));
        return res.user();
    }

    public UserAccount tryRestoreSession() {
        String saved = loadSavedToken();
        if (saved == null || saved.isBlank()) {
            return null;
        }
        api.setToken(saved);
        try {
            ProfileSummary profile = fetchProfile();
            this.currentUser = profile.user();
            eventBus.publishOnEdt(
                new AuthChangedEvent(true, profile.user().username(), profile.user().roleName())
            );
            return profile.user();
        } catch (ApiClientException e) {
            api.clearToken();
            this.currentUser = null;
            if (e.getStatusCode() == 401 || e.getStatusCode() == 403 || e.getStatusCode() == 404) {
                deleteSavedToken();
            }
            return null;
        }
    }

    public UserAccount register(String username, String email, String password) {
        return api.post(
            "/api/auth/register",
            Map.of("username", username, "email", email, "password", password),
            UserAccount.class
        );
    }

    public void logout() {
        try {
            if (api.getToken() != null) {
                api.post("/api/auth/logout", null, Void.class);
            }
        } finally {
            api.clearToken();
            this.currentUser = null;
            deleteSavedToken();
            eventBus.publishOnEdt(new AuthChangedEvent(false, "", ""));
        }
    }

    private void saveToken(String token) {
        try {
            if (SESSION_FILE.getParent() != null) {
                Files.createDirectories(SESSION_FILE.getParent());
            }
            Files.writeString(SESSION_FILE, token, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    private String loadSavedToken() {
        try {
            if (!Files.exists(SESSION_FILE)) {
                return null;
            }
            return Files.readString(SESSION_FILE, StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return null;
        }
    }

    private void deleteSavedToken() {
        try {
            Files.deleteIfExists(SESSION_FILE);
        } catch (IOException ignored) {
        }
    }

    public ProfileSummary fetchProfile() {
        return api.get("/api/auth/me", ProfileSummary.class);
    }

    // ---- Member Tasks ----

    public List<TaskItem> fetchTasks() {
        return api.get("/api/tasks", new TypeReference<>() {});
    }

    public List<TaskItem> searchTasks(String query, String status, String priority) {
        StringBuilder path = new StringBuilder("/api/tasks");
        String sep = "?";
        if (query != null && !query.isBlank()) {
            path.append(sep).append("q=").append(URLEncoder.encode(query.trim(), StandardCharsets.UTF_8));
            sep = "&";
        }
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status.trim())) {
            path.append(sep).append("status=").append(URLEncoder.encode(status.trim(), StandardCharsets.UTF_8));
            sep = "&";
        }
        if (priority != null && !priority.isBlank() && !"ALL".equalsIgnoreCase(priority.trim())) {
            path.append(sep).append("priority=").append(URLEncoder.encode(priority.trim(), StandardCharsets.UTF_8));
        }
        return api.get(path.toString(), new TypeReference<>() {});
    }

    public TaskItem createTask(String title, String description, String deadline, String priority) {
        Map<String, Object> body = new HashMap<>();
        body.put("title", title);
        body.put("description", description);
        body.put("deadline", deadline);
        body.put("priority", priority);

        TaskItem created = api.post("/api/tasks", body, TaskItem.class);
        eventBus.publishOnEdt(new TaskCreatedEvent(created.taskId()));
        return created;
    }

    public TaskItem updateTask(int taskId, String title, String description, String deadline, String priority, String status) {
        Map<String, Object> body = new HashMap<>();
        body.put("title", title);
        body.put("description", description);
        body.put("deadline", deadline);
        body.put("priority", priority);
        body.put("status", status);

        TaskItem updated = api.put("/api/tasks/" + taskId, body, TaskItem.class);
        eventBus.publishOnEdt(new TaskUpdatedEvent(updated.taskId()));
        return updated;
    }

    public TaskCompletedResult completeTask(int taskId) {
        TaskCompletedResult result = api.post("/api/tasks/" + taskId + "/complete", null, TaskCompletedResult.class);
        eventBus.publishOnEdt(new TaskCompletedEvent(taskId, result.pointsAwarded(), result.newPointBalance()));
        return result;
    }

    public void deleteTask(int taskId) {
        api.delete("/api/tasks/" + taskId);
        eventBus.publishOnEdt(new TaskDeletedEvent(taskId));
    }

    // ---- Mini Tasks ----

    public List<MiniTaskItem> fetchMiniTasks(int taskId) {
        return api.get("/api/tasks/" + taskId + "/mini-tasks", new TypeReference<>() {});
    }

    public MiniTaskItem createMiniTask(int taskId, String title) {
        return api.post(
            "/api/tasks/" + taskId + "/mini-tasks",
            Map.of("title", title),
            MiniTaskItem.class
        );
    }

    public void toggleMiniTask(int miniTaskId, boolean isDone) {
        api.patch("/api/mini-tasks/" + miniTaskId, Map.of("isDone", isDone), Void.class);
    }

    public void deleteMiniTask(int miniTaskId) {
        api.delete("/api/mini-tasks/" + miniTaskId);
    }

    // ---- Member Gacha ----

    public List<GachaBanner> fetchBanners() {
        return api.get("/api/gacha/banners", new TypeReference<>() {});
    }

    public GachaPullResult pullFromBanner(int bannerId) {
        GachaPullResult result = api.post("/api/gacha/banners/" + bannerId + "/pull", null, GachaPullResult.class);
        eventBus.publishOnEdt(new GachaPulledEvent(
            result.wonCosmetic().name(),
            result.wonCosmetic().rarity(),
            result.newPointBalance()
        ));
        return result;
    }

    public List<UserCosmetic> fetchInventory() {
        return api.get("/api/gacha/inventory", new TypeReference<>() {});
    }

    // ---- Admin ----

    public List<UserAccount> fetchAllUsers() {
        return api.get("/api/admin/users", new TypeReference<>() {});
    }

    public UserAccount createUserByAdmin(String username, String email, String password, String roleName) {
        UserAccount created = api.post(
            "/api/admin/users",
            Map.of("username", username, "email", email, "password", password, "roleName", roleName),
            UserAccount.class
        );
        eventBus.publishOnEdt(new AdminDataChangedEvent("Created " + created.roleName() + " user '" + created.username() + "'"));
        return created;
    }

    public void setUserActive(int userId, boolean isActive) {
        api.patch("/api/admin/users/" + userId + "/status", Map.of("isActive", isActive), Void.class);
        eventBus.publishOnEdt(new AdminDataChangedEvent("Updated user #" + userId + " active=" + isActive));
    }

    public List<GachaBanner> fetchAdminBanners() {
        return api.get("/api/admin/banners", new TypeReference<>() {});
    }

    public void updateBannerStock(int bannerId, int remainingPulls) {
        api.patch("/api/admin/banners/" + bannerId + "/stock", Map.of("remainingPulls", remainingPulls), Void.class);
        eventBus.publishOnEdt(new AdminDataChangedEvent("Restocked banner #" + bannerId + " -> " + remainingPulls));
    }

    public Cosmetic createCosmetic(int bannerId, String name, String category, String rarity) {
        Cosmetic created = api.post(
            "/api/admin/cosmetics",
            Map.of("bannerId", bannerId, "name", name, "category", category, "rarity", rarity),
            Cosmetic.class
        );
        eventBus.publishOnEdt(new AdminDataChangedEvent("Added cosmetic '" + created.name() + "'"));
        return created;
    }

    public SystemAnalytics fetchAnalytics() {
        return api.get("/api/admin/analytics", SystemAnalytics.class);
    }

    public List<AuditLogEntry> fetchAuditLogs() {
        return api.get("/api/admin/audit-logs", new TypeReference<>() {});
    }

    public List<DetailedTaskReportRow> fetchDetailedReport(String from, String to, String priority) {
        StringBuilder path = new StringBuilder("/api/admin/reports/detailed");
        String sep = "?";
        if (from != null && !from.isBlank()) {
            path.append(sep).append("from=").append(URLEncoder.encode(from.trim(), StandardCharsets.UTF_8));
            sep = "&";
        }
        if (to != null && !to.isBlank()) {
            path.append(sep).append("to=").append(URLEncoder.encode(to.trim(), StandardCharsets.UTF_8));
            sep = "&";
        }
        if (priority != null && !priority.isBlank() && !"ALL".equalsIgnoreCase(priority.trim())) {
            path.append(sep).append("priority=").append(URLEncoder.encode(priority.trim(), StandardCharsets.UTF_8));
        }
        return api.get(path.toString(), new TypeReference<>() {});
    }

    public SummaryReport fetchSummaryReport(String from, String to) {
        StringBuilder path = new StringBuilder("/api/admin/reports/summary");
        String sep = "?";
        if (from != null && !from.isBlank()) {
            path.append(sep).append("from=").append(URLEncoder.encode(from.trim(), StandardCharsets.UTF_8));
            sep = "&";
        }
        if (to != null && !to.isBlank()) {
            path.append(sep).append("to=").append(URLEncoder.encode(to.trim(), StandardCharsets.UTF_8));
        }
        return api.get(path.toString(), SummaryReport.class);
    }

    public ExceptionReport fetchExceptionReport(int threshold) {
        return api.get("/api/admin/reports/exceptions?threshold=" + threshold, ExceptionReport.class);
    }

    // ---- Collaborative Projects ----

    public List<ProjectSummary> fetchProjects() {
        return api.get("/api/projects", new TypeReference<>() {});
    }

    public ProjectSummary createProject(String projectCode, String name, String description) {
        ProjectSummary created = api.post(
            "/api/projects",
            Map.of("projectCode", projectCode, "name", name, "description", description),
            ProjectSummary.class
        );
        eventBus.publishOnEdt(new ProjectChangedEvent("Created project " + created.projectCode()));
        return created;
    }

    public ProjectSummary joinProject(String projectCode) {
        ProjectSummary joined = api.post(
            "/api/projects/join",
            Map.of("projectCode", projectCode),
            ProjectSummary.class
        );
        eventBus.publishOnEdt(new ProjectChangedEvent("Joined project " + joined.projectCode()));
        return joined;
    }

    public List<ProjectMember> fetchProjectMembers(int projectId) {
        return api.get("/api/projects/" + projectId + "/members", new TypeReference<>() {});
    }

    public void transferProjectLeader(int projectId, int newLeaderUserId) {
        api.post(
            "/api/projects/" + projectId + "/transfer-leader",
            Map.of("newLeaderUserId", newLeaderUserId),
            Void.class
        );
        eventBus.publishOnEdt(new ProjectChangedEvent("Transferred leadership in project #" + projectId));
    }

    public void removeProjectMember(int projectId, int userId) {
        api.delete("/api/projects/" + projectId + "/members/" + userId);
        eventBus.publishOnEdt(new ProjectChangedEvent("Removed member #" + userId + " from project #" + projectId));
    }

    public List<ProjectTaskItem> fetchProjectTasks(int projectId, String query, String status) {
        StringBuilder path = new StringBuilder("/api/projects/" + projectId + "/tasks");
        String sep = "?";
        if (query != null && !query.isBlank()) {
            path.append(sep).append("q=").append(URLEncoder.encode(query.trim(), StandardCharsets.UTF_8));
            sep = "&";
        }
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status.trim())) {
            path.append(sep).append("status=").append(URLEncoder.encode(status.trim(), StandardCharsets.UTF_8));
        }
        return api.get(path.toString(), new TypeReference<>() {});
    }

    public ProjectTaskItem createProjectTask(
        int projectId,
        Integer assignedTo,
        String title,
        String description,
        String deadline,
        String priority
    ) {
        Map<String, Object> body = new HashMap<>();
        body.put("assignedTo", assignedTo);
        body.put("title", title);
        body.put("description", description);
        body.put("deadline", deadline);
        body.put("priority", priority);

        ProjectTaskItem created = api.post("/api/projects/" + projectId + "/tasks", body, ProjectTaskItem.class);
        eventBus.publishOnEdt(new ProjectChangedEvent("Created project task #" + created.projectTaskId()));
        return created;
    }

    public ProjectTaskItem updateProjectTask(
        int projectId,
        int taskId,
        Integer assignedTo,
        String title,
        String description,
        String deadline,
        String priority,
        String status
    ) {
        Map<String, Object> body = new HashMap<>();
        body.put("assignedTo", assignedTo);
        body.put("title", title);
        body.put("description", description);
        body.put("deadline", deadline);
        body.put("priority", priority);
        body.put("status", status);

        ProjectTaskItem updated = api.put("/api/projects/" + projectId + "/tasks/" + taskId, body, ProjectTaskItem.class);
        eventBus.publishOnEdt(new ProjectChangedEvent("Updated project task #" + updated.projectTaskId()));
        return updated;
    }

    public void deleteProjectTask(int projectId, int taskId) {
        api.delete("/api/projects/" + projectId + "/tasks/" + taskId);
        eventBus.publishOnEdt(new ProjectChangedEvent("Deleted project task #" + taskId));
    }

    public ProjectTaskItem claimProjectTask(int projectId, int taskId) {
        ProjectTaskItem claimed = api.post("/api/projects/" + projectId + "/tasks/" + taskId + "/claim", null, ProjectTaskItem.class);
        eventBus.publishOnEdt(new ProjectChangedEvent("Claimed project task #" + claimed.projectTaskId()));
        return claimed;
    }

    public ProjectTaskCompletedResult completeProjectTask(int projectId, int taskId) {
        ProjectTaskCompletedResult res = api.post(
            "/api/projects/" + projectId + "/tasks/" + taskId + "/complete",
            null,
            ProjectTaskCompletedResult.class
        );
        eventBus.publishOnEdt(new TaskCompletedEvent(taskId, res.pointsAwarded(), res.newPointBalance()));
        eventBus.publishOnEdt(new ProjectChangedEvent("Completed project task #" + taskId + " (+" + res.pointsAwarded() + " pts)"));
        return res;
    }
}
