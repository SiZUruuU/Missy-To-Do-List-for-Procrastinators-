package com.missy.client.ui;

import com.missy.client.event.ClientEvents.AdminDataChangedEvent;
import com.missy.client.event.ClientEvents.ScreenChangedEvent;
import com.missy.client.event.EventBus;
import com.missy.client.model.ClientModels.AuditLogEntry;
import com.missy.client.model.ClientModels.DetailedTaskReportRow;
import com.missy.client.model.ClientModels.ExceptionReport;
import com.missy.client.model.ClientModels.GachaBanner;
import com.missy.client.model.ClientModels.LowStockBannerRow;
import com.missy.client.model.ClientModels.OverdueTaskRow;
import com.missy.client.model.ClientModels.SummaryPriorityRow;
import com.missy.client.model.ClientModels.SummaryReport;
import com.missy.client.model.ClientModels.SystemAnalytics;
import com.missy.client.model.ClientModels.UserAccount;
import com.missy.client.service.MissyApiService;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * ADMIN-only dashboard. Never requests private member tasks (/api/tasks returns 403 for ADMIN).
 */
public class AdminPanel extends JPanel {

    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final MissyApiService apiService;
    private final EventBus eventBus;
    private final NavigationController nav;

    private final JLabel analyticsLabel = new JLabel("Loading system analytics...");
    private final JLabel statusLabel = new JLabel("Admin Console Ready");

    private final DefaultTableModel usersModel = new DefaultTableModel(
        new Object[] { "ID", "Username", "Email", "Role", "Active" }, 0
    ) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable usersTable = new JTable(usersModel);

    private final DefaultTableModel bannersModel = new DefaultTableModel(
        new Object[] { "ID", "Banner Name", "Pull Cost", "Remaining Stock", "Cosmetics" }, 0
    ) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable bannersTable = new JTable(bannersModel);

    private final DefaultTableModel logsModel = new DefaultTableModel(
        new Object[] { "Log ID", "Time", "Actor", "Action", "Entity", "Target ID", "Details" }, 0
    ) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable logsTable = new JTable(logsModel);

    private final JLabel reportSummaryLabel = new JLabel("Choose a report above to generate from PostgreSQL.");
    private final DefaultTableModel reportModel = new DefaultTableModel() {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable reportTable = new JTable(reportModel);

    public AdminPanel(MissyApiService apiService, EventBus eventBus, NavigationController nav) {
        this.apiService = apiService;
        this.eventBus = eventBus;
        this.nav = nav;

        setBackground(UiTheme.BG);
        setLayout(new BorderLayout(12, 12));
        setBorder(BorderFactory.createEmptyBorder(18, 22, 14, 22));

        // Header
        JPanel top = new JPanel(new BorderLayout(8, 8));
        top.setOpaque(false);

        JPanel left = new JPanel(new GridLayout(2, 1));
        left.setOpaque(false);
        JLabel title = new JLabel("MISSY Admin Console (RBAC: ADMIN)");
        title.setFont(UiTheme.font(Font.BOLD, 28f));
        title.setForeground(UiTheme.TEXT_PRIMARY);
        analyticsLabel.setFont(UiTheme.font(Font.PLAIN, 16f));
        analyticsLabel.setForeground(UiTheme.ACCENT);
        left.add(title);
        left.add(analyticsLabel);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        right.setOpaque(false);
        JButton refreshBtn = UiTheme.secondaryButton("Refresh All");
        JButton logoutBtn = UiTheme.dangerButton("Logout");
        refreshBtn.addActionListener(e -> reloadAdmin("Refreshed admin data"));
        logoutBtn.addActionListener(e -> doLogout());
        right.add(refreshBtn);
        right.add(logoutBtn);

        top.add(left, BorderLayout.WEST);
        top.add(right, BorderLayout.EAST);
        add(top, BorderLayout.NORTH);

        // Tabs
        JTabbedPane tabs = new JTabbedPane();
        tabs.setFont(UiTheme.font(Font.BOLD, 16f));
        tabs.addTab("Users", buildUsersTab());
        tabs.addTab("Gacha Banners & Catalog", buildBannersTab());
        tabs.addTab("Audit Logs", buildLogsTab());
        tabs.addTab("Reports", buildReportsTab());
        add(tabs, BorderLayout.CENTER);

        statusLabel.setFont(UiTheme.font(Font.PLAIN, 15f));
        statusLabel.setForeground(UiTheme.TEXT_MUTED);
        add(statusLabel, BorderLayout.SOUTH);

        eventBus.subscribe(AdminDataChangedEvent.class, e -> reloadAdmin("EventBus: " + e.summary()));
        eventBus.subscribe(ScreenChangedEvent.class, e -> {
            if (e.current() == States.ADMIN) {
                reloadAdmin("Loaded Admin Console via HTTP");
            }
        });
    }

    private JPanel buildUsersTab() {
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBackground(UiTheme.CARD_BG);
        panel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        usersTable.setRowHeight(26);

        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        bar.setOpaque(false);
        JButton createUserBtn = UiTheme.successButton("+ Create User");
        JButton toggleBtn = UiTheme.primaryButton("Toggle Active / Deactivate");
        createUserBtn.addActionListener(e -> openCreateUserDialog());
        toggleBtn.addActionListener(e -> toggleSelectedUser());
        bar.add(createUserBtn);
        bar.add(toggleBtn);

        panel.add(bar, BorderLayout.NORTH);
        panel.add(new JScrollPane(usersTable), BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildBannersTab() {
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBackground(UiTheme.CARD_BG);
        panel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        bannersTable.setRowHeight(26);

        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        bar.setOpaque(false);
        JButton stockBtn = UiTheme.primaryButton("Update Banner Stock");
        JButton addCosmeticBtn = UiTheme.successButton("+ Add Cosmetic");
        stockBtn.addActionListener(e -> updateSelectedBannerStock());
        addCosmeticBtn.addActionListener(e -> addCosmeticToSelectedBanner());
        bar.add(stockBtn);
        bar.add(addCosmeticBtn);

        panel.add(bar, BorderLayout.NORTH);
        panel.add(new JScrollPane(bannersTable), BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildLogsTab() {
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBackground(UiTheme.CARD_BG);
        panel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        logsTable.setRowHeight(24);
        panel.add(new JScrollPane(logsTable), BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildReportsTab() {
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBackground(UiTheme.CARD_BG);
        panel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        reportTable.setRowHeight(25);

        JPanel controls = new JPanel(new GridLayout(2, 1, 6, 6));
        controls.setOpaque(false);

        JPanel filters = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        filters.setOpaque(false);
        JTextField fromField = new JTextField(9);
        JTextField toField = new JTextField(9);
        JComboBox<String> prioBox = new JComboBox<>(new String[] { "ALL", "HIGH", "MEDIUM", "LOW" });
        JTextField thresholdField = new JTextField("5", 4);

        filters.add(new JLabel("From (YYYY-MM-DD):"));
        filters.add(fromField);
        filters.add(new JLabel("To:"));
        filters.add(toField);
        filters.add(new JLabel("Priority:"));
        filters.add(prioBox);
        filters.add(new JLabel("Stock <=:"));
        filters.add(thresholdField);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        buttons.setOpaque(false);
        JButton detailedBtn = UiTheme.primaryButton("Detailed Report");
        JButton summaryBtn = UiTheme.successButton("Summary Report");
        JButton exceptionBtn = UiTheme.dangerButton("Exception Report");

        detailedBtn.addActionListener(e -> runDetailedReport(
            fromField.getText().trim(), toField.getText().trim(), (String) prioBox.getSelectedItem()
        ));
        summaryBtn.addActionListener(e -> runSummaryReport(
            fromField.getText().trim(), toField.getText().trim()
        ));
        exceptionBtn.addActionListener(e -> runExceptionReport(thresholdField.getText().trim()));

        buttons.add(detailedBtn);
        buttons.add(summaryBtn);
        buttons.add(exceptionBtn);

        controls.add(filters);
        controls.add(buttons);

        JPanel topWrap = new JPanel(new BorderLayout(4, 6));
        topWrap.setOpaque(false);
        reportSummaryLabel.setFont(UiTheme.font(Font.BOLD, 15f));
        reportSummaryLabel.setForeground(UiTheme.ACCENT);
        topWrap.add(controls, BorderLayout.NORTH);
        topWrap.add(reportSummaryLabel, BorderLayout.SOUTH);

        panel.add(topWrap, BorderLayout.NORTH);
        panel.add(new JScrollPane(reportTable), BorderLayout.CENTER);
        return panel;
    }

    private void runDetailedReport(String from, String to, String priority) {
        statusLabel.setText("Generating Detailed Report...");
        UiTheme.runAsync(
            () -> apiService.fetchDetailedReport(from, to, priority),
            rows -> {
                reportModel.setColumnIdentifiers(new Object[] {
                    "Task ID", "User", "Title", "Priority", "Status", "Reward Pts", "Deadline", "Completed At"
                });
                reportModel.setRowCount(0);
                int totalPts = 0;
                for (DetailedTaskReportRow r : rows) {
                    totalPts += r.rewardPoints();
                    reportModel.addRow(new Object[] {
                        r.taskId(),
                        r.username(),
                        r.title(),
                        r.priority(),
                        r.status(),
                        r.rewardPoints(),
                        r.deadline() == null ? "" : r.deadline().format(TS_FMT),
                        r.completedAt() == null ? "" : r.completedAt().format(TS_FMT)
                    });
                }
                reportSummaryLabel.setText(String.format(
                    "Detailed Report: %d completed task(s) shown | Total Reward Points: %d",
                    rows.size(), totalPts
                ));
                statusLabel.setText("Detailed Report generated");
            },
            err -> UiTheme.showError(this, "Detailed Report Error", err)
        );
    }

    private void runSummaryReport(String from, String to) {
        statusLabel.setText("Generating Summary Report...");
        UiTheme.runAsync(
            () -> apiService.fetchSummaryReport(from, to),
            summary -> {
                reportModel.setColumnIdentifiers(new Object[] {
                    "Priority", "Completed Tasks", "Total Reward Points"
                });
                reportModel.setRowCount(0);
                for (SummaryPriorityRow row : summary.byPriority()) {
                    reportModel.addRow(new Object[] {
                        row.priority(), row.completedTaskCount(), row.totalRewardPoints()
                    });
                }
                reportModel.addRow(new Object[] {
                    "GRAND TOTAL", summary.grandTotalTasks(), summary.grandTotalPoints()
                });
                reportSummaryLabel.setText(String.format(
                    "Summary Report: %d completed tasks | %d total pts (Excluded unfinished: %d)",
                    summary.grandTotalTasks(), summary.grandTotalPoints(), summary.excludedUnfinishedTasks()
                ));
                statusLabel.setText("Summary Report generated");
            },
            err -> UiTheme.showError(this, "Summary Report Error", err)
        );
    }

    private void runExceptionReport(String rawThreshold) {
        int threshold;
        try {
            threshold = Integer.parseInt(rawThreshold.isBlank() ? "5" : rawThreshold);
        } catch (NumberFormatException e) {
            JOptionPane.showMessageDialog(this, "Stock threshold must be an integer.", "Invalid Input", JOptionPane.WARNING_MESSAGE);
            return;
        }
        statusLabel.setText("Generating Exception Report...");
        UiTheme.runAsync(
            () -> apiService.fetchExceptionReport(threshold),
            report -> {
                reportModel.setColumnIdentifiers(new Object[] {
                    "Exception Type", "ID", "Item / Task", "Owner / Cost", "Metric / Status", "Detail / Deadline"
                });
                reportModel.setRowCount(0);
                for (LowStockBannerRow b : report.lowStockBanners()) {
                    reportModel.addRow(new Object[] {
                        "LOW_STOCK_BANNER", b.bannerId(), b.name(), b.pullCost() + " pts",
                        "Stock: " + b.remainingPulls(), b.isActive() ? "ACTIVE" : "INACTIVE"
                    });
                }
                for (OverdueTaskRow t : report.overdueTasks()) {
                    reportModel.addRow(new Object[] {
                        "OVERDUE_TASK", t.taskId(), t.title(), t.username(),
                        t.priority() + " / " + t.status(),
                        t.deadline() == null ? "" : t.deadline().format(TS_FMT)
                    });
                }
                reportSummaryLabel.setText(String.format(
                    "Exception Report (Stock <= %d): %d low-stock banner(s), %d overdue task(s)",
                    report.stockThreshold(), report.lowStockBanners().size(), report.overdueTasks().size()
                ));
                statusLabel.setText("Exception Report generated");
            },
            err -> UiTheme.showError(this, "Exception Report Error", err)
        );
    }

    private void reloadAdmin(String message) {
        statusLabel.setText(message);
        UiTheme.runAsync(
            () -> new Object[] {
                apiService.fetchAnalytics(),
                apiService.fetchAllUsers(),
                apiService.fetchAdminBanners(),
                apiService.fetchAuditLogs()
            },
            data -> {
                SystemAnalytics stats = (SystemAnalytics) data[0];
                @SuppressWarnings("unchecked")
                List<UserAccount> users = (List<UserAccount>) data[1];
                @SuppressWarnings("unchecked")
                List<GachaBanner> banners = (List<GachaBanner>) data[2];
                @SuppressWarnings("unchecked")
                List<AuditLogEntry> logs = (List<AuditLogEntry>) data[3];

                analyticsLabel.setText(String.format(
                    "Users: %d (%d active)   |   Tasks: %d (%d completed)   |   Gacha Pulls: %d   |   Audit Logs: %d",
                    stats.totalUsers(), stats.activeUsers(), stats.totalTasks(),
                    stats.completedTasks(), stats.totalGachaPulls(), stats.totalAuditLogs()
                ));

                usersModel.setRowCount(0);
                for (UserAccount u : users) {
                    usersModel.addRow(new Object[] { u.userId(), u.username(), u.email(), u.roleName(), u.isActive() });
                }

                bannersModel.setRowCount(0);
                for (GachaBanner b : banners) {
                    int count = b.cosmetics() == null ? 0 : b.cosmetics().size();
                    bannersModel.addRow(new Object[] { b.bannerId(), b.name(), b.pullCost(), b.remainingPulls(), count });
                }

                logsModel.setRowCount(0);
                for (AuditLogEntry l : logs) {
                    logsModel.addRow(new Object[] {
                        l.logId(),
                        l.createdAt() == null ? "" : l.createdAt().format(TS_FMT),
                        l.actorUsername() == null ? "(system)" : l.actorUsername(),
                        l.actionType(),
                        l.targetEntity(),
                        l.targetId(),
                        l.details()
                    });
                }
            },
            err -> {
                statusLabel.setText("Error: " + err.getMessage());
                UiTheme.showError(this, "Admin Load Error", err);
            }
        );
    }

    private void openCreateUserDialog() {
        JTextField usernameField = new JTextField();
        JTextField emailField = new JTextField();
        JPasswordField passwordField = new JPasswordField();
        JComboBox<String> roleBox = new JComboBox<>(new String[] { "MEMBER", "ADMIN" });

        JPanel form = new JPanel(new GridLayout(0, 1, 6, 6));
        form.add(new JLabel("Username (min 3 chars):"));
        form.add(usernameField);
        form.add(new JLabel("Email:"));
        form.add(emailField);
        form.add(new JLabel("Password (min 6 chars):"));
        form.add(passwordField);
        form.add(new JLabel("Role:"));
        form.add(roleBox);

        int res = JOptionPane.showConfirmDialog(
            this, form, "Create User Account (ADMIN)", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE
        );
        if (res != JOptionPane.OK_OPTION) {
            return;
        }

        String u = usernameField.getText().trim();
        String em = emailField.getText().trim();
        String pw = new String(passwordField.getPassword());
        String role = (String) roleBox.getSelectedItem();

        UiTheme.runAsync(
            () -> apiService.createUserByAdmin(u, em, pw, role),
            created -> {},
            err -> UiTheme.showError(this, "Create User Failed", err)
        );
    }

    private void toggleSelectedUser() {
        int row = usersTable.getSelectedRow();
        if (row < 0) {
            JOptionPane.showMessageDialog(this, "Select a user row first.", "No Selection", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        int userId = (int) usersModel.getValueAt(row, 0);
        boolean currentActive = (boolean) usersModel.getValueAt(row, 4);
        boolean nextActive = !currentActive;

        UiTheme.runAsync(
            () -> {
                apiService.setUserActive(userId, nextActive);
                return null;
            },
            ignored -> {},
            err -> UiTheme.showError(this, "Update User Failed", err)
        );
    }

    private void updateSelectedBannerStock() {
        int row = bannersTable.getSelectedRow();
        if (row < 0) {
            JOptionPane.showMessageDialog(this, "Select a banner row first.", "No Selection", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        int bannerId = (int) bannersModel.getValueAt(row, 0);
        String name = (String) bannersModel.getValueAt(row, 1);
        int currentStock = (int) bannersModel.getValueAt(row, 3);

        String input = JOptionPane.showInputDialog(this, "New remaining pulls for '" + name + "':", currentStock);
        if (input == null) {
            return;
        }
        int newStock;
        try {
            newStock = Integer.parseInt(input.trim());
        } catch (NumberFormatException e) {
            JOptionPane.showMessageDialog(this, "Enter a valid non-negative integer.", "Invalid Input", JOptionPane.WARNING_MESSAGE);
            return;
        }

        UiTheme.runAsync(
            () -> {
                apiService.updateBannerStock(bannerId, newStock);
                return null;
            },
            ignored -> {},
            err -> UiTheme.showError(this, "Restock Failed", err)
        );
    }

    private void addCosmeticToSelectedBanner() {
        int row = bannersTable.getSelectedRow();
        if (row < 0) {
            JOptionPane.showMessageDialog(this, "Select a banner row first.", "No Selection", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        int bannerId = (int) bannersModel.getValueAt(row, 0);

        JTextField nameField = new JTextField();
        JComboBox<String> catBox = new JComboBox<>(new String[] { "HAT", "OUTFIT", "ACCESSORY", "THEME", "BADGE" });
        JComboBox<String> rarBox = new JComboBox<>(new String[] { "COMMON", "RARE", "EPIC", "LEGENDARY" });

        JPanel form = new JPanel(new GridLayout(0, 1, 6, 6));
        form.add(new JLabel("Cosmetic Name:"));
        form.add(nameField);
        form.add(new JLabel("Category:"));
        form.add(catBox);
        form.add(new JLabel("Rarity:"));
        form.add(rarBox);

        int res = JOptionPane.showConfirmDialog(this, form, "Add Cosmetic to Banner #" + bannerId, JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (res != JOptionPane.OK_OPTION) {
            return;
        }

        UiTheme.runAsync(
            () -> apiService.createCosmetic(bannerId, nameField.getText().trim(), (String) catBox.getSelectedItem(), (String) rarBox.getSelectedItem()),
            created -> {},
            err -> UiTheme.showError(this, "Add Cosmetic Failed", err)
        );
    }

    private void doLogout() {
        UiTheme.runAsync(
            () -> {
                apiService.logout();
                return null;
            },
            ignored -> nav.resetTo(States.LOGIN),
            err -> nav.resetTo(States.LOGIN)
        );
    }
}
