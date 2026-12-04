package com.missy.client.ui;

import com.missy.client.event.ClientEvents.ProjectChangedEvent;
import com.missy.client.event.ClientEvents.ScreenChangedEvent;
import com.missy.client.event.EventBus;
import com.missy.client.model.ClientModels.ProjectMember;
import com.missy.client.model.ClientModels.ProjectSummary;
import com.missy.client.model.ClientModels.ProjectTaskItem;
import com.missy.client.service.MissyApiService;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Collaborative Projects screen:
 * - Any user can create a project (becomes project LEADER) or join via code (MEMBER).
 * - Only the project LEADER can create, edit, or delete project tasks, or manage members.
 * - Both LEADER and MEMBER can claim OPEN tasks (row-locked) and complete assigned tasks.
 */
public class ProjectsPanel extends JPanel {

    private static final DateTimeFormatter DUE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final MissyApiService apiService;
    private final EventBus eventBus;
    private final NavigationController nav;

    private final JLabel roleBadgeLabel = new JLabel("Select or create a project");
    private final JLabel statusBar = new JLabel("Ready");

    private final DefaultListModel<ProjectSummary> projectsModel = new DefaultListModel<>();
    private final JList<ProjectSummary> projectsList = new JList<>(projectsModel);

    private final DefaultTableModel membersModel = new DefaultTableModel(
        new Object[] { "ID", "Member", "Project Role" }, 0
    ) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable membersTable = new JTable(membersModel);

    private final DefaultListModel<ProjectTaskItem> tasksModel = new DefaultListModel<>();
    private final JList<ProjectTaskItem> tasksList = new JList<>(tasksModel);

    private final JTextField searchField = new JTextField(14);
    private final JComboBox<String> statusFilterBox = new JComboBox<>(new String[] { "ALL", "OPEN", "IN_PROGRESS", "COMPLETED" });

    private final JButton transferLeaderBtn = UiTheme.secondaryButton("Make Leader");
    private final JButton removeMemberBtn = UiTheme.dangerButton("Remove");
    private final JButton addTaskBtn = UiTheme.primaryButton("+ Add Task");
    private final JButton editTaskBtn = UiTheme.secondaryButton("Edit");
    private final JButton deleteTaskBtn = UiTheme.dangerButton("Delete");
    private final JButton claimTaskBtn = UiTheme.primaryButton("Claim Task");
    private final JButton completeTaskBtn = UiTheme.successButton("Complete (+Pts)");

    private List<ProjectMember> currentMembers = List.of();
    private Integer selectedProjectId = null;

    public ProjectsPanel(MissyApiService apiService, EventBus eventBus, NavigationController nav) {
        this.apiService = apiService;
        this.eventBus = eventBus;
        this.nav = nav;

        setBackground(UiTheme.BG);
        setLayout(new BorderLayout(12, 12));
        setBorder(BorderFactory.createEmptyBorder(18, 22, 14, 22));

        add(buildTopBar(), BorderLayout.NORTH);
        add(buildMainSplit(), BorderLayout.CENTER);
        add(buildFooter(), BorderLayout.SOUTH);

        subscribeEvents();
        updateLeaderControls(false, false);
    }

    private JPanel buildTopBar() {
        JPanel top = new JPanel(new BorderLayout(8, 8));
        top.setOpaque(false);

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        left.setOpaque(false);
        JButton backBtn = UiTheme.secondaryButton("< Back");
        backBtn.addActionListener(e -> nav.goBack());

        JPanel titleCol = new JPanel(new GridLayout(2, 1));
        titleCol.setOpaque(false);
        JLabel title = new JLabel("Collaborative Projects");
        title.setFont(UiTheme.font(Font.BOLD, 28f));
        title.setForeground(UiTheme.TEXT_PRIMARY);
        roleBadgeLabel.setFont(UiTheme.font(Font.BOLD, 15f));
        roleBadgeLabel.setForeground(UiTheme.ACCENT);
        titleCol.add(title);
        titleCol.add(roleBadgeLabel);

        left.add(backBtn);
        left.add(titleCol);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        right.setOpaque(false);
        JButton newProjectBtn = UiTheme.primaryButton("+ New Project");
        JButton joinBtn = UiTheme.successButton("Join by Code");
        JButton refreshBtn = UiTheme.secondaryButton("Refresh");

        newProjectBtn.addActionListener(e -> openCreateProjectDialog());
        joinBtn.addActionListener(e -> openJoinDialog());
        refreshBtn.addActionListener(e -> reloadProjects("Refreshed projects"));

        right.add(newProjectBtn);
        right.add(joinBtn);
        right.add(refreshBtn);

        top.add(left, BorderLayout.WEST);
        top.add(right, BorderLayout.EAST);
        return top;
    }

    private JSplitPane buildMainSplit() {
        // Left: Projects list + Members panel
        JPanel leftPane = new JPanel(new BorderLayout(8, 8));
        leftPane.setOpaque(false);
        leftPane.setPreferredSize(new Dimension(300, 500));

        JPanel projBox = new JPanel(new BorderLayout(4, 4));
        projBox.setBackground(UiTheme.CARD_BG);
        projBox.setBorder(BorderFactory.createTitledBorder("My Projects"));
        projectsList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        projectsList.setFont(UiTheme.font(Font.PLAIN, 15f));
        projectsList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                onProjectSelected();
            }
        });
        projBox.add(new JScrollPane(projectsList), BorderLayout.CENTER);

        JPanel membersBox = new JPanel(new BorderLayout(4, 6));
        membersBox.setBackground(UiTheme.CARD_BG);
        membersBox.setBorder(BorderFactory.createTitledBorder("Project Members"));
        membersBox.setPreferredSize(new Dimension(300, 230));
        membersTable.setRowHeight(24);
        membersTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);

        JPanel memberBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        memberBtns.setOpaque(false);
        transferLeaderBtn.addActionListener(e -> transferLeadership());
        removeMemberBtn.addActionListener(e -> removeSelectedMember());
        memberBtns.add(transferLeaderBtn);
        memberBtns.add(removeMemberBtn);

        membersBox.add(new JScrollPane(membersTable), BorderLayout.CENTER);
        membersBox.add(memberBtns, BorderLayout.SOUTH);

        leftPane.add(projBox, BorderLayout.CENTER);
        leftPane.add(membersBox, BorderLayout.SOUTH);

        // Right: Project tasks + Leader/Member toolbars
        JPanel rightPane = new JPanel(new BorderLayout(8, 8));
        rightPane.setBackground(UiTheme.CARD_BG);
        rightPane.setBorder(BorderFactory.createTitledBorder("Project Tasks"));

        JPanel controls = new JPanel(new GridLayout(2, 1, 0, 6));
        controls.setOpaque(false);

        JPanel actionBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        actionBar.setOpaque(false);
        addTaskBtn.addActionListener(e -> openAddTaskDialog());
        editTaskBtn.addActionListener(e -> openEditTaskDialog());
        deleteTaskBtn.addActionListener(e -> deleteSelectedTask());
        claimTaskBtn.addActionListener(e -> claimSelectedTask());
        completeTaskBtn.addActionListener(e -> completeSelectedTask());

        actionBar.add(addTaskBtn);
        actionBar.add(editTaskBtn);
        actionBar.add(deleteTaskBtn);
        actionBar.add(claimTaskBtn);
        actionBar.add(completeTaskBtn);

        JPanel filterBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        filterBar.setOpaque(false);
        JButton searchBtn = UiTheme.secondaryButton("Filter");
        searchField.setFont(UiTheme.font(Font.PLAIN, 14f));
        searchField.addActionListener(e -> reloadSelectedProjectDetails());
        searchBtn.addActionListener(e -> reloadSelectedProjectDetails());

        filterBar.add(new JLabel("Search:"));
        filterBar.add(searchField);
        filterBar.add(new JLabel("Status:"));
        filterBar.add(statusFilterBox);
        filterBar.add(searchBtn);

        controls.add(actionBar);
        controls.add(filterBar);

        tasksList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tasksList.setBackground(UiTheme.CARD_BG);
        tasksList.setFixedCellHeight(74);
        tasksList.setCellRenderer(new ProjectTaskRenderer());

        rightPane.add(controls, BorderLayout.NORTH);
        rightPane.add(new JScrollPane(tasksList), BorderLayout.CENTER);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftPane, rightPane);
        split.setDividerLocation(310);
        split.setOpaque(false);
        return split;
    }

    private JPanel buildFooter() {
        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        statusBar.setFont(UiTheme.font(Font.PLAIN, 15f));
        statusBar.setForeground(UiTheme.TEXT_MUTED);
        footer.add(statusBar, BorderLayout.WEST);
        return footer;
    }

    private void subscribeEvents() {
        eventBus.subscribe(ProjectChangedEvent.class, e -> reloadProjects("EventBus: " + e.summary()));
        eventBus.subscribe(ScreenChangedEvent.class, e -> {
            if (e.current() == States.PROJECTS) {
                reloadProjects("Loaded Collaborative Projects");
            }
        });
    }

    private void reloadProjects(String message) {
        statusBar.setText(message);
        UiTheme.runAsync(
            apiService::fetchProjects,
            projects -> {
                ProjectSummary prev = projectsList.getSelectedValue();
                Integer prevId = prev != null ? prev.projectId() : selectedProjectId;

                projectsModel.clear();
                int idxToSelect = projects.isEmpty() ? -1 : 0;
                for (int i = 0; i < projects.size(); i++) {
                    projectsModel.addElement(projects.get(i));
                    if (prevId != null && projects.get(i).projectId() == prevId) {
                        idxToSelect = i;
                    }
                }

                if (idxToSelect >= 0) {
                    projectsList.setSelectedIndex(idxToSelect);
                    onProjectSelected();
                } else {
                    selectedProjectId = null;
                    membersModel.setRowCount(0);
                    tasksModel.clear();
                    roleBadgeLabel.setText("No projects yet — create one or join with a project code");
                    updateLeaderControls(false, false);
                }
            },
            err -> UiTheme.showError(this, "Projects Load Error", err)
        );
    }

    private void onProjectSelected() {
        ProjectSummary selected = projectsList.getSelectedValue();
        if (selected == null) {
            return;
        }
        selectedProjectId = selected.projectId();
        boolean isLeader = "LEADER".equalsIgnoreCase(selected.myRole());
        roleBadgeLabel.setText(String.format(
            "Project: %s [%s]   |   Your Role: %s   |   Members: %d",
            selected.name(), selected.projectCode(), selected.myRole(), selected.memberCount()
        ));
        updateLeaderControls(true, isLeader);
        reloadSelectedProjectDetails();
    }

    private void reloadSelectedProjectDetails() {
        ProjectSummary selected = projectsList.getSelectedValue();
        if (selected == null) {
            return;
        }
        int pid = selected.projectId();
        String q = searchField.getText().trim();
        String st = (String) statusFilterBox.getSelectedItem();

        UiTheme.runAsync(
            () -> new Object[] {
                apiService.fetchProjectMembers(pid),
                apiService.fetchProjectTasks(pid, q, st)
            },
            data -> {
                @SuppressWarnings("unchecked")
                List<ProjectMember> members = (List<ProjectMember>) data[0];
                @SuppressWarnings("unchecked")
                List<ProjectTaskItem> tasks = (List<ProjectTaskItem>) data[1];

                currentMembers = members;
                membersModel.setRowCount(0);
                for (ProjectMember m : members) {
                    membersModel.addRow(new Object[] { m.userId(), m.username(), m.projectRole() });
                }

                ProjectTaskItem prevTask = tasksList.getSelectedValue();
                int prevTaskId = prevTask == null ? -1 : prevTask.projectTaskId();
                tasksModel.clear();
                int reselectIdx = -1;
                for (int i = 0; i < tasks.size(); i++) {
                    tasksModel.addElement(tasks.get(i));
                    if (tasks.get(i).projectTaskId() == prevTaskId) {
                        reselectIdx = i;
                    }
                }
                if (reselectIdx >= 0) {
                    tasksList.setSelectedIndex(reselectIdx);
                }
            },
            err -> UiTheme.showError(this, "Project Details Error", err)
        );
    }

    private void updateLeaderControls(boolean hasProject, boolean isLeader) {
        transferLeaderBtn.setEnabled(hasProject && isLeader);
        removeMemberBtn.setEnabled(hasProject && isLeader);
        addTaskBtn.setEnabled(hasProject && isLeader);
        editTaskBtn.setEnabled(hasProject && isLeader);
        deleteTaskBtn.setEnabled(hasProject && isLeader);
        claimTaskBtn.setEnabled(hasProject);
        completeTaskBtn.setEnabled(hasProject);
    }

    private void openCreateProjectDialog() {
        JTextField codeField = new JTextField();
        JTextField nameField = new JTextField();
        JTextField descField = new JTextField();

        JPanel form = new JPanel(new GridLayout(0, 1, 6, 6));
        form.add(new JLabel("Project Code (3-20 chars, e.g. CS213-A):"));
        form.add(codeField);
        form.add(new JLabel("Project Name:"));
        form.add(nameField);
        form.add(new JLabel("Description:"));
        form.add(descField);

        int res = JOptionPane.showConfirmDialog(this, form, "Create Collaborative Project (You = LEADER)", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (res != JOptionPane.OK_OPTION) {
            return;
        }

        UiTheme.runAsync(
            () -> apiService.createProject(codeField.getText().trim(), nameField.getText().trim(), descField.getText().trim()),
            created -> selectedProjectId = created.projectId(),
            err -> UiTheme.showError(this, "Create Project Failed", err)
        );
    }

    private void openJoinDialog() {
        String code = JOptionPane.showInputDialog(this, "Enter Project Code to join as MEMBER:");
        if (code == null || code.isBlank()) {
            return;
        }
        UiTheme.runAsync(
            () -> apiService.joinProject(code.trim()),
            joined -> selectedProjectId = joined.projectId(),
            err -> UiTheme.showError(this, "Join Project Failed", err)
        );
    }

    private void transferLeadership() {
        ProjectSummary proj = projectsList.getSelectedValue();
        int row = membersTable.getSelectedRow();
        if (proj == null || row < 0) {
            JOptionPane.showMessageDialog(this, "Select a member row first.", "No Selection", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        int targetUserId = (int) membersModel.getValueAt(row, 0);
        String targetName = (String) membersModel.getValueAt(row, 1);

        int confirm = JOptionPane.showConfirmDialog(
            this,
            "Transfer LEADER role to '" + targetName + "'? You will become a MEMBER.",
            "Confirm Leadership Transfer",
            JOptionPane.YES_NO_OPTION
        );
        if (confirm != JOptionPane.YES_OPTION) {
            return;
        }

        UiTheme.runAsync(
            () -> {
                apiService.transferProjectLeader(proj.projectId(), targetUserId);
                return null;
            },
            ignored -> {},
            err -> UiTheme.showError(this, "Transfer Failed", err)
        );
    }

    private void removeSelectedMember() {
        ProjectSummary proj = projectsList.getSelectedValue();
        int row = membersTable.getSelectedRow();
        if (proj == null || row < 0) {
            JOptionPane.showMessageDialog(this, "Select a member row first.", "No Selection", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        int targetUserId = (int) membersModel.getValueAt(row, 0);
        String targetName = (String) membersModel.getValueAt(row, 1);

        int confirm = JOptionPane.showConfirmDialog(
            this,
            "Remove '" + targetName + "' from " + proj.name() + "?",
            "Confirm Remove Member",
            JOptionPane.YES_NO_OPTION,
            JOptionPane.WARNING_MESSAGE
        );
        if (confirm != JOptionPane.YES_OPTION) {
            return;
        }

        UiTheme.runAsync(
            () -> {
                apiService.removeProjectMember(proj.projectId(), targetUserId);
                return null;
            },
            ignored -> {},
            err -> UiTheme.showError(this, "Remove Member Failed", err)
        );
    }

    private void openAddTaskDialog() {
        ProjectSummary proj = projectsList.getSelectedValue();
        if (proj == null) {
            return;
        }

        JTextField titleField = new JTextField();
        JTextField descField = new JTextField();
        JTextField deadlineField = new JTextField(LocalDate.now().plusDays(2).toString());
        JComboBox<String> priorityBox = new JComboBox<>(new String[] { "LOW", "MEDIUM", "HIGH" });
        priorityBox.setSelectedItem("MEDIUM");

        JComboBox<MemberOption> assigneeBox = new JComboBox<>();
        assigneeBox.addItem(new MemberOption(null, "(Unassigned — OPEN for anyone to claim)"));
        for (ProjectMember m : currentMembers) {
            assigneeBox.addItem(new MemberOption(m.userId(), m.username() + " (" + m.projectRole() + ")"));
        }

        JPanel form = new JPanel(new GridLayout(0, 1, 6, 6));
        form.add(new JLabel("Task Title:"));
        form.add(titleField);
        form.add(new JLabel("Description:"));
        form.add(descField);
        form.add(new JLabel("Deadline (YYYY-MM-DD):"));
        form.add(deadlineField);
        form.add(new JLabel("Priority:"));
        form.add(priorityBox);
        form.add(new JLabel("Assign To:"));
        form.add(assigneeBox);

        int res = JOptionPane.showConfirmDialog(this, form, "Add Project Task (LEADER)", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (res != JOptionPane.OK_OPTION) {
            return;
        }

        MemberOption chosen = (MemberOption) assigneeBox.getSelectedItem();
        Integer assigneeId = chosen == null ? null : chosen.userId();

        UiTheme.runAsync(
            () -> apiService.createProjectTask(
                proj.projectId(),
                assigneeId,
                titleField.getText().trim(),
                descField.getText().trim(),
                deadlineField.getText().trim(),
                (String) priorityBox.getSelectedItem()
            ),
            created -> {},
            err -> UiTheme.showError(this, "Add Project Task Failed", err)
        );
    }

    private void openEditTaskDialog() {
        ProjectSummary proj = projectsList.getSelectedValue();
        ProjectTaskItem task = tasksList.getSelectedValue();
        if (proj == null || task == null) {
            JOptionPane.showMessageDialog(this, "Select a project task first.", "No Selection", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (task.isCompleted()) {
            JOptionPane.showMessageDialog(this, "Completed project tasks are locked.", "Completed", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        JTextField titleField = new JTextField(task.title());
        JTextField descField = new JTextField(task.description());
        JTextField deadlineField = new JTextField(task.deadline().toLocalDate().toString());
        JComboBox<String> priorityBox = new JComboBox<>(new String[] { "LOW", "MEDIUM", "HIGH" });
        priorityBox.setSelectedItem(task.priority());
        JComboBox<String> statusBox = new JComboBox<>(new String[] { "OPEN", "IN_PROGRESS" });
        statusBox.setSelectedItem(task.status());

        JComboBox<MemberOption> assigneeBox = new JComboBox<>();
        MemberOption unassigned = new MemberOption(null, "(Unassigned — OPEN)");
        assigneeBox.addItem(unassigned);
        MemberOption currentOpt = unassigned;
        for (ProjectMember m : currentMembers) {
            MemberOption opt = new MemberOption(m.userId(), m.username() + " (" + m.projectRole() + ")");
            assigneeBox.addItem(opt);
            if (task.assignedTo() != null && task.assignedTo().equals(m.userId())) {
                currentOpt = opt;
            }
        }
        assigneeBox.setSelectedItem(currentOpt);

        JPanel form = new JPanel(new GridLayout(0, 1, 6, 6));
        form.add(new JLabel("Task Title:"));
        form.add(titleField);
        form.add(new JLabel("Description:"));
        form.add(descField);
        form.add(new JLabel("Deadline (YYYY-MM-DD):"));
        form.add(deadlineField);
        form.add(new JLabel("Priority:"));
        form.add(priorityBox);
        form.add(new JLabel("Status:"));
        form.add(statusBox);
        form.add(new JLabel("Assign To:"));
        form.add(assigneeBox);

        int res = JOptionPane.showConfirmDialog(this, form, "Edit Project Task #" + task.projectTaskId(), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (res != JOptionPane.OK_OPTION) {
            return;
        }

        MemberOption chosen = (MemberOption) assigneeBox.getSelectedItem();
        Integer assigneeId = chosen == null ? null : chosen.userId();

        UiTheme.runAsync(
            () -> apiService.updateProjectTask(
                proj.projectId(),
                task.projectTaskId(),
                assigneeId,
                titleField.getText().trim(),
                descField.getText().trim(),
                deadlineField.getText().trim(),
                (String) priorityBox.getSelectedItem(),
                (String) statusBox.getSelectedItem()
            ),
            updated -> {},
            err -> UiTheme.showError(this, "Edit Project Task Failed", err)
        );
    }

    private void deleteSelectedTask() {
        ProjectSummary proj = projectsList.getSelectedValue();
        ProjectTaskItem task = tasksList.getSelectedValue();
        if (proj == null || task == null) {
            JOptionPane.showMessageDialog(this, "Select a project task first.", "No Selection", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        int confirm = JOptionPane.showConfirmDialog(
            this,
            "Delete project task #" + task.projectTaskId() + " (\"" + task.title() + "\")?",
            "Confirm Delete",
            JOptionPane.YES_NO_OPTION,
            JOptionPane.WARNING_MESSAGE
        );
        if (confirm != JOptionPane.YES_OPTION) {
            return;
        }

        UiTheme.runAsync(
            () -> {
                apiService.deleteProjectTask(proj.projectId(), task.projectTaskId());
                return null;
            },
            ignored -> {},
            err -> UiTheme.showError(this, "Delete Project Task Failed", err)
        );
    }

    private void claimSelectedTask() {
        ProjectSummary proj = projectsList.getSelectedValue();
        ProjectTaskItem task = tasksList.getSelectedValue();
        if (proj == null || task == null) {
            JOptionPane.showMessageDialog(this, "Select an OPEN task to claim.", "No Selection", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        UiTheme.runAsync(
            () -> apiService.claimProjectTask(proj.projectId(), task.projectTaskId()),
            claimed -> JOptionPane.showMessageDialog(
                this,
                "Claimed '" + claimed.title() + "'! It is now assigned to you.",
                "Task Claimed",
                JOptionPane.INFORMATION_MESSAGE
            ),
            err -> UiTheme.showError(this, "Claim Failed", err)
        );
    }

    private void completeSelectedTask() {
        ProjectSummary proj = projectsList.getSelectedValue();
        ProjectTaskItem task = tasksList.getSelectedValue();
        if (proj == null || task == null) {
            JOptionPane.showMessageDialog(this, "Select a task to complete.", "No Selection", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        UiTheme.runAsync(
            () -> apiService.completeProjectTask(proj.projectId(), task.projectTaskId()),
            res -> JOptionPane.showMessageDialog(
                this,
                "Completed '" + res.task().title() + "'!\n"
                    + "Awarded: +" + res.pointsAwarded() + " pts\n"
                    + "Assignee Balance: " + res.newPointBalance() + " pts",
                "Project Task Completed",
                JOptionPane.INFORMATION_MESSAGE
            ),
            err -> UiTheme.showError(this, "Complete Failed", err)
        );
    }

    private record MemberOption(Integer userId, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private static class ProjectTaskRenderer extends JPanel implements ListCellRenderer<ProjectTaskItem> {

        private final JLabel titleLbl = new JLabel();
        private final JLabel metaLbl = new JLabel();
        private final JLabel priorityBadge = new JLabel();
        private final JLabel statusBadge = new JLabel();
        private final JPanel stripe = new JPanel();

        ProjectTaskRenderer() {
            setLayout(new BorderLayout(10, 4));
            setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, UiTheme.BORDER),
                BorderFactory.createEmptyBorder(8, 10, 8, 12)
            ));

            stripe.setPreferredSize(new Dimension(6, 52));

            JPanel center = new JPanel(new GridLayout(2, 1, 0, 2));
            center.setOpaque(false);
            titleLbl.setFont(UiTheme.font(Font.BOLD, 17f));
            metaLbl.setFont(UiTheme.font(Font.PLAIN, 13f));
            metaLbl.setForeground(UiTheme.TEXT_MUTED);
            center.add(titleLbl);
            center.add(metaLbl);

            JPanel badges = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 12));
            badges.setOpaque(false);
            styleBadge(priorityBadge);
            styleBadge(statusBadge);
            badges.add(priorityBadge);
            badges.add(statusBadge);

            add(stripe, BorderLayout.WEST);
            add(center, BorderLayout.CENTER);
            add(badges, BorderLayout.EAST);
        }

        private void styleBadge(JLabel lbl) {
            lbl.setOpaque(true);
            lbl.setForeground(Color.WHITE);
            lbl.setFont(UiTheme.font(Font.BOLD, 12f));
            lbl.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        }

        @Override
        public Component getListCellRendererComponent(
            JList<? extends ProjectTaskItem> list,
            ProjectTaskItem item,
            int index,
            boolean isSelected,
            boolean cellHasFocus
        ) {
            setBackground(isSelected ? UiTheme.ACCENT_SOFT : UiTheme.CARD_BG);

            String status = item.displayStatus();
            Color statusColor = switch (status) {
                case "COMPLETED" -> UiTheme.SUCCESS;
                case "OVERDUE" -> UiTheme.DANGER;
                case "IN_PROGRESS" -> UiTheme.ACCENT;
                default -> UiTheme.WARNING;
            };
            Color prioColor = switch (item.priority()) {
                case "HIGH" -> Color.decode("#9b2226");
                case "LOW" -> Color.decode("#e76f51");
                default -> Color.decode("#c99700");
            };

            stripe.setBackground(statusColor);
            String assignee = item.assignedToUsername() == null ? "UNCLAIMED" : "@" + item.assignedToUsername();
            titleLbl.setText("#" + item.projectTaskId() + "  " + item.title() + "  (+" + item.rewardPoints() + " pts)  [" + assignee + "]");
            titleLbl.setForeground(item.isCompleted() ? UiTheme.TEXT_MUTED : UiTheme.TEXT_PRIMARY);

            String due = item.deadline() == null ? "-" : item.deadline().format(DUE_FMT);
            String desc = (item.description() == null || item.description().isBlank()) ? "(no description)" : item.description();
            metaLbl.setText("Due: " + due + "   |   " + desc);

            priorityBadge.setText(item.priority());
            priorityBadge.setBackground(prioColor);
            statusBadge.setText(status);
            statusBadge.setBackground(statusColor);
            return this;
        }
    }
}
