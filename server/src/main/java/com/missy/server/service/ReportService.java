package com.missy.server.service;

import com.missy.server.config.Database;
import com.missy.server.exception.ApiException;
import com.missy.server.model.ReportModels.DetailedTaskReportRow;
import com.missy.server.model.ReportModels.ExceptionReportDto;
import com.missy.server.model.ReportModels.LowStockBannerRow;
import com.missy.server.model.ReportModels.OverdueTaskRow;
import com.missy.server.model.ReportModels.SummaryPriorityRow;
import com.missy.server.model.ReportModels.SummaryReportDto;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Generates the three CS 213 SA 3 role-enforced SQL reports:
 * 1. Detailed completed tasks report (with date & priority filters, TC-08)
 * 2. Summary grouped totals report (excluding unfinished tasks, TC-09)
 * 3. Exception report (low-stock banners <= threshold & overdue tasks, TC-10)
 */
public class ReportService {

    private static final Set<String> VALID_PRIORITIES = Set.of("LOW", "MEDIUM", "HIGH");
    private final Database database;

    public ReportService(Database database) {
        this.database = database;
    }

    public List<DetailedTaskReportRow> getDetailedCompletedTasks(
        String fromDate,
        String toDate,
        String priority
    ) throws SQLException {
        LocalDateTime fromTs = parseStartDate(fromDate);
        LocalDateTime toTs = parseEndDateExclusive(toDate);
        String safePriority = normalizeOptionalPriority(priority);

        StringBuilder sql = new StringBuilder("""
            SELECT t.task_id, u.username, t.title, t.priority, t.status,
                   t.reward_points, t.deadline, t.completed_at
            FROM tasks t
            JOIN users u ON u.user_id = t.user_id
            WHERE t.status = 'COMPLETED'
            """);
        List<Object> params = new ArrayList<>();
        if (fromTs != null) {
            sql.append(" AND t.completed_at >= ?");
            params.add(Timestamp.valueOf(fromTs));
        }
        if (toTs != null) {
            sql.append(" AND t.completed_at < ?");
            params.add(Timestamp.valueOf(toTs));
        }
        if (safePriority != null) {
            sql.append(" AND t.priority = ?");
            params.add(safePriority);
        }
        sql.append(" ORDER BY t.completed_at DESC, t.task_id DESC");

        List<DetailedTaskReportRow> rows = new ArrayList<>();
        try (Connection conn = database.connect();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            bindParams(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(new DetailedTaskReportRow(
                        rs.getInt("task_id"),
                        rs.getString("username"),
                        rs.getString("title"),
                        rs.getString("priority"),
                        rs.getString("status"),
                        rs.getInt("reward_points"),
                        rs.getTimestamp("deadline").toLocalDateTime(),
                        rs.getTimestamp("completed_at").toLocalDateTime()
                    ));
                }
            }
        }
        return rows;
    }

    public SummaryReportDto getCompletedSummary(
        String fromDate,
        String toDate
    ) throws SQLException {
        LocalDateTime fromTs = parseStartDate(fromDate);
        LocalDateTime toTs = parseEndDateExclusive(toDate);

        StringBuilder sql = new StringBuilder("""
            SELECT priority,
                   COUNT(*) AS completed_count,
                   COALESCE(SUM(reward_points), 0) AS total_points
            FROM tasks
            WHERE status = 'COMPLETED'
            """);
        List<Object> params = new ArrayList<>();
        if (fromTs != null) {
            sql.append(" AND completed_at >= ?");
            params.add(Timestamp.valueOf(fromTs));
        }
        if (toTs != null) {
            sql.append(" AND completed_at < ?");
            params.add(Timestamp.valueOf(toTs));
        }
        sql.append("""
             GROUP BY priority
             ORDER BY CASE priority WHEN 'HIGH' THEN 1 WHEN 'MEDIUM' THEN 2 ELSE 3 END
            """);

        List<SummaryPriorityRow> byPriority = new ArrayList<>();
        int grandTotalTasks = 0;
        int grandTotalPoints = 0;
        int excludedUnfinished = 0;

        try (Connection conn = database.connect()) {
            try (PreparedStatement ps = conn.prepareStatement(sql.toString())) {
                bindParams(ps, params);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        int count = rs.getInt("completed_count");
                        int pts = rs.getInt("total_points");
                        byPriority.add(new SummaryPriorityRow(
                            rs.getString("priority"),
                            count,
                            pts
                        ));
                        grandTotalTasks += count;
                        grandTotalPoints += pts;
                    }
                }
            }

            try (PreparedStatement psExcl = conn.prepareStatement(
                "SELECT COUNT(*) FROM tasks WHERE status <> 'COMPLETED'");
                 ResultSet rsExcl = psExcl.executeQuery()) {
                if (rsExcl.next()) {
                    excludedUnfinished = rsExcl.getInt(1);
                }
            }
        }

        return new SummaryReportDto(byPriority, grandTotalTasks, grandTotalPoints, excludedUnfinished);
    }

    public ExceptionReportDto getExceptions(int stockThreshold) throws SQLException {
        if (stockThreshold < 0) {
            throw ApiException.badRequest("stockThreshold cannot be negative");
        }

        List<LowStockBannerRow> lowStock = new ArrayList<>();
        List<OverdueTaskRow> overdue = new ArrayList<>();

        String bannerSql = """
            SELECT banner_id, name, pull_cost, remaining_pulls, is_active
            FROM gacha_banners
            WHERE remaining_pulls <= ?
            ORDER BY remaining_pulls ASC, banner_id ASC
            """;
        String overdueSql = """
            SELECT t.task_id, u.username, t.title, t.priority, t.status, t.deadline
            FROM tasks t
            JOIN users u ON u.user_id = t.user_id
            WHERE t.status <> 'COMPLETED' AND t.deadline < CURRENT_TIMESTAMP
            ORDER BY t.deadline ASC, t.task_id ASC
            """;

        try (Connection conn = database.connect()) {
            try (PreparedStatement ps = conn.prepareStatement(bannerSql)) {
                ps.setInt(1, stockThreshold);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        lowStock.add(new LowStockBannerRow(
                            rs.getInt("banner_id"),
                            rs.getString("name"),
                            rs.getInt("pull_cost"),
                            rs.getInt("remaining_pulls"),
                            rs.getBoolean("is_active")
                        ));
                    }
                }
            }

            try (PreparedStatement ps = conn.prepareStatement(overdueSql);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    overdue.add(new OverdueTaskRow(
                        rs.getInt("task_id"),
                        rs.getString("username"),
                        rs.getString("title"),
                        rs.getString("priority"),
                        rs.getString("status"),
                        rs.getTimestamp("deadline").toLocalDateTime()
                    ));
                }
            }
        }

        return new ExceptionReportDto(stockThreshold, lowStock, overdue);
    }

    private LocalDateTime parseStartDate(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(raw.trim()).atStartOfDay();
        } catch (DateTimeParseException e) {
            throw ApiException.badRequest("Invalid 'from' date. Expected YYYY-MM-DD");
        }
    }

    private LocalDateTime parseEndDateExclusive(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(raw.trim()).plusDays(1).atStartOfDay();
        } catch (DateTimeParseException e) {
            throw ApiException.badRequest("Invalid 'to' date. Expected YYYY-MM-DD");
        }
    }

    private String normalizeOptionalPriority(String raw) {
        if (raw == null || raw.isBlank() || "ALL".equalsIgnoreCase(raw.trim())) {
            return null;
        }
        String p = raw.trim().toUpperCase();
        if (!VALID_PRIORITIES.contains(p)) {
            throw ApiException.badRequest("Priority filter must be LOW, MEDIUM, HIGH, or ALL");
        }
        return p;
    }

    private void bindParams(PreparedStatement ps, List<Object> params) throws SQLException {
        for (int i = 0; i < params.size(); i++) {
            Object p = params.get(i);
            if (p instanceof Timestamp ts) {
                ps.setTimestamp(i + 1, ts);
            } else if (p instanceof Integer n) {
                ps.setInt(i + 1, n);
            } else {
                ps.setString(i + 1, String.valueOf(p));
            }
        }
    }
}
