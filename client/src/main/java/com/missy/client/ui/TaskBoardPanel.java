package com.missy.client.ui;

import com.missy.client.event.ClientEvents.GachaPulledEvent;
import com.missy.client.event.ClientEvents.ScreenChangedEvent;
import com.missy.client.event.ClientEvents.TaskCompletedEvent;
import com.missy.client.event.ClientEvents.TaskCreatedEvent;
import com.missy.client.event.ClientEvents.TaskDeletedEvent;
import com.missy.client.event.ClientEvents.TaskUpdatedEvent;
import com.missy.client.event.EventBus;
import com.missy.client.model.ClientModels.MiniTaskItem;
import com.missy.client.model.ClientModels.ProfileSummary;
import com.missy.client.model.ClientModels.TaskItem;
import com.missy.client.service.MissyApiService;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class TaskBoardPanel extends JPanel {

    private static final DateTimeFormatter DUE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final MissyApiService apiService;
    private final EventBus eventBus;
    private final NavigationController nav;

    private final JLabel profileSummaryLabel = new JLabel("Loading profile...");
    private final JLabel statusBar = new JLabel("Ready");
    private final JTextField searchField = new JTextField(16);
    private final JComboBox<String> statusFilterBox = new JComboBox<>(new String[] { "ALL", "PENDING", "IN_PROGRESS", "COMPLETED" });
    private final JComboBox<String> priorityFilterBox = new JComboBox<>(new String[] { "ALL", "HIGH", "MEDIUM", "LOW" });

    /** Vertical stack of expandable task cards (replaces the old JList). */
    private final JPanel tasksContainer = new JPanel();
    private final Map<Integer, TaskCard> cards = new LinkedHashMap<>();
    private final Set<Integer> expandedTaskIds = new HashSet<>();
    private Integer selectedTaskId = null;

    public TaskBoardPanel(MissyApiService apiService, EventBus eventBus, NavigationController nav) {
        this.apiService = apiService;
        this.eventBus = eventBus;
        this.nav = nav;

        setBackground(UiTheme.BG);
        setLayout(new BorderLayout(12, 12));
        setBorder(BorderFactory.createEmptyBorder(18, 22, 14, 22));

        add(buildTopArea(), BorderLayout.NORTH);
        add(buildListArea(), BorderLayout.CENTER);
        add(buildFooter(), BorderLayout.SOUTH);

        subscribeEvents();
    }

    private JPanel buildTopArea() {
        JPanel wrapper = new JPanel(new BorderLayout(8, 10));
        wrapper.setOpaque(false);

        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);

        JPanel leftTitle = new JPanel(new GridLayout(2, 1));
        leftTitle.setOpaque(false);
        JLabel title = new JLabel("MISSY TO-DO");
        title.setFont(UiTheme.font(Font.BOLD, 32f));
        title.setForeground(UiTheme.TEXT_PRIMARY);
        profileSummaryLabel.setFont(UiTheme.font(Font.PLAIN, 17f));
        profileSummaryLabel.setForeground(UiTheme.ACCENT);
        leftTitle.add(title);
        leftTitle.add(profileSummaryLabel);

        JPanel navButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        navButtons.setOpaque(false);
        JButton projectsBtn = UiTheme.secondaryButton("Projects");
        JButton gachaBtn = UiTheme.primaryButton("Gacha");
        JButton lockInBtn = UiTheme.secondaryButton("Lock-In");
        JButton logoutBtn = UiTheme.dangerButton("Logout");

        projectsBtn.addActionListener(e -> nav.navigateTo(States.PROJECTS));
        gachaBtn.addActionListener(e -> nav.navigateTo(States.GACHA));
        lockInBtn.addActionListener(e -> nav.navigateTo(States.LOCKIN));
        logoutBtn.addActionListener(e -> doLogout());

        navButtons.add(projectsBtn);
        navButtons.add(gachaBtn);
        navButtons.add(lockInBtn);
        navButtons.add(logoutBtn);

        header.add(leftTitle, BorderLayout.WEST);
        header.add(navButtons, BorderLayout.EAST);

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        toolbar.setOpaque(false);

        JButton addBtn = UiTheme.primaryButton("+ Add Task");
        JButton editBtn = UiTheme.secondaryButton("Edit");
        JButton completeBtn = UiTheme.successButton("Complete (+Pts)");
        JButton deleteBtn = UiTheme.dangerButton("Delete");
        JButton refreshBtn = UiTheme.secondaryButton("Refresh");

        addBtn.addActionListener(e -> openAddDialog());
        editBtn.addActionListener(e -> openEditDialog());
        completeBtn.addActionListener(e -> completeSelectedTask());
        deleteBtn.addActionListener(e -> deleteSelectedTask());
        refreshBtn.addActionListener(e -> reloadAll("Refreshed from server"));

        toolbar.add(addBtn);
        toolbar.add(editBtn);
        toolbar.add(completeBtn);
        toolbar.add(deleteBtn);
        toolbar.add(refreshBtn);

        JPanel searchBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        searchBar.setOpaque(false);
        JButton searchBtn = UiTheme.primaryButton("Search");
        JButton clearBtn = UiTheme.secondaryButton("Clear");

        searchField.setFont(UiTheme.font(Font.PLAIN, 15f));
        searchField.addActionListener(e -> reloadAll("Filtered tasks from server"));
        searchBtn.addActionListener(e -> reloadAll("Filtered tasks from server"));
        clearBtn.addActionListener(e -> {
            searchField.setText("");
            statusFilterBox.setSelectedItem("ALL");
            priorityFilterBox.setSelectedItem("ALL");
            reloadAll("Cleared search filters");
        });

        searchBar.add(new JLabel("Search:"));
        searchBar.add(searchField);
        searchBar.add(new JLabel("Status:"));
        searchBar.add(statusFilterBox);
        searchBar.add(new JLabel("Priority:"));
        searchBar.add(priorityFilterBox);
        searchBar.add(searchBtn);
        searchBar.add(clearBtn);

        JPanel controlsWrap = new JPanel(new GridLayout(2, 1, 0, 8));
        controlsWrap.setOpaque(false);
        controlsWrap.add(toolbar);
        controlsWrap.add(searchBar);

        wrapper.add(header, BorderLayout.NORTH);
        wrapper.add(controlsWrap, BorderLayout.SOUTH);
        return wrapper;
    }

    private JScrollPane buildListArea() {
        tasksContainer.setLayout(new BoxLayout(tasksContainer, BoxLayout.Y_AXIS));
        tasksContainer.setBackground(UiTheme.CARD_BG);

        JScrollPane scroll = new JScrollPane(tasksContainer);
        scroll.setBorder(BorderFactory.createLineBorder(UiTheme.BORDER, 1));
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.getViewport().setBackground(UiTheme.CARD_BG);
        return scroll;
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
        eventBus.subscribe(TaskCreatedEvent.class, e -> reloadAll("EventBus: TaskCreatedEvent (#" + e.taskId() + ")"));
        eventBus.subscribe(TaskUpdatedEvent.class, e -> reloadAll("EventBus: TaskUpdatedEvent (#" + e.taskId() + ")"));
        eventBus.subscribe(TaskCompletedEvent.class, e ->
            reloadAll("EventBus: TaskCompletedEvent (#" + e.taskId() + ", +" + e.pointsAwarded() + " pts -> " + e.newBalance() + " pts)")
        );
        eventBus.subscribe(TaskDeletedEvent.class, e -> reloadAll("EventBus: TaskDeletedEvent (#" + e.taskId() + ")"));
        eventBus.subscribe(GachaPulledEvent.class, e ->
            reloadAll("EventBus: Won '" + e.cosmeticName() + "' (" + e.rarity() + ") | Balance: " + e.newBalance() + " pts")
        );
        eventBus.subscribe(ScreenChangedEvent.class, e -> {
            if (e.current() == States.MAIN) {
                reloadAll("Connected to " + apiService.getBaseUrl() + " via HTTP");
            }
        });
    }

    private void reloadAll(String message) {
        String q = searchField.getText().trim();
        String statusFilter = (String) statusFilterBox.getSelectedItem();
        String priorityFilter = (String) priorityFilterBox.getSelectedItem();
        statusBar.setText(message);
        UiTheme.runAsync(
            () -> new Object[] { apiService.fetchProfile(), apiService.searchTasks(q, statusFilter, priorityFilter) },
            data -> {
                ProfileSummary profile = (ProfileSummary) data[0];
                @SuppressWarnings("unchecked")
                List<TaskItem> tasks = (List<TaskItem>) data[1];

                profileSummaryLabel.setText(String.format(
                    "%s (%s)   |   Points: %d   |   Streak: %d (Best: %d)   |   Cosmetics: %d",
                    profile.user().username(),
                    profile.user().roleName(),
                    profile.pointBalance(),
                    profile.currentStreak(),
                    profile.longestStreak(),
                    profile.ownedCosmeticsCount()
                ));

                rebuildTaskCards(tasks);
            },
            err -> {
                statusBar.setText("Error: " + err.getMessage());
                UiTheme.showError(this, "Sync Error", err);
            }
        );
    }

    /** Rebuilds the card stack, preserving which task is selected and which are expanded. */
    private void rebuildTaskCards(List<TaskItem> tasks) {
        Set<Integer> presentIds = new HashSet<>();
        for (TaskItem t : tasks) {
            presentIds.add(t.taskId());
        }
        expandedTaskIds.retainAll(presentIds);
        if (selectedTaskId != null && !presentIds.contains(selectedTaskId)) {
            selectedTaskId = null;
        }

        tasksContainer.removeAll();
        cards.clear();

        if (tasks.isEmpty()) {
            JLabel empty = new JLabel("No tasks found. Click '+ Add Task' to create one!");
            empty.setFont(UiTheme.font(Font.PLAIN, 16f));
            empty.setForeground(UiTheme.TEXT_MUTED);
            empty.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
            empty.setAlignmentX(Component.LEFT_ALIGNMENT);
            tasksContainer.add(empty);
        }

        for (TaskItem task : tasks) {
            TaskCard card = new TaskCard(task);
            cards.put(task.taskId(), card);
            tasksContainer.add(card);
            if (expandedTaskIds.contains(task.taskId())) {
                card.setExpanded(true);
            }
        }
        tasksContainer.add(Box.createVerticalGlue());
        tasksContainer.revalidate();
        tasksContainer.repaint();
    }

    private TaskItem getSelectedTask() {
        if (selectedTaskId == null) {
            return null;
        }
        TaskCard card = cards.get(selectedTaskId);
        return card == null ? null : card.task;
    }

    private void selectTask(int taskId) {
        Integer prev = selectedTaskId;
        selectedTaskId = taskId;
        if (prev != null && cards.containsKey(prev)) {
            cards.get(prev).refreshHeaderStyle();
        }
        if (cards.containsKey(taskId)) {
            cards.get(taskId).refreshHeaderStyle();
        }
    }

    private void openAddDialog() {
        JTextField titleField = new JTextField();
        JTextField descField = new JTextField();
        JTextField deadlineField = new JTextField(LocalDate.now().plusDays(1).toString());
        JComboBox<String> priorityBox = new JComboBox<>(new String[] { "LOW", "MEDIUM", "HIGH" });
        priorityBox.setSelectedItem("MEDIUM");

        JPanel form = new JPanel(new GridLayout(0, 1, 6, 6));
        form.add(new JLabel("Task Title:"));
        form.add(titleField);
        form.add(new JLabel("Description:"));
        form.add(descField);
        form.add(new JLabel("Deadline (YYYY-MM-DD or YYYY-MM-DDTHH:MM:SS):"));
        form.add(deadlineField);
        form.add(new JLabel("Priority (LOW=15pts, MEDIUM=25pts, HIGH=50pts):"));
        form.add(priorityBox);

        int res = JOptionPane.showConfirmDialog(this, form, "Add New Task", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (res != JOptionPane.OK_OPTION) {
            return;
        }

        String title = titleField.getText().trim();
        String desc = descField.getText().trim();
        String deadline = deadlineField.getText().trim();
        String priority = (String) priorityBox.getSelectedItem();

        statusBar.setText("Creating task via HTTP...");
        UiTheme.runAsync(
            () -> apiService.createTask(title, desc, deadline, priority),
            created -> {},
            err -> UiTheme.showError(this, "Create Task Failed", err)
        );
    }

    private void openEditDialog() {
        TaskItem selected = getSelectedTask();
        if (selected == null) {
            JOptionPane.showMessageDialog(this, "Select a task first.", "No Selection", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (selected.isCompleted()) {
            JOptionPane.showMessageDialog(this, "Completed tasks are locked to protect reward integrity.", "Task Completed", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        JTextField titleField = new JTextField(selected.title());
        JTextField descField = new JTextField(selected.description());
        JTextField deadlineField = new JTextField(selected.deadline().toLocalDate().toString());
        JComboBox<String> priorityBox = new JComboBox<>(new String[] { "LOW", "MEDIUM", "HIGH" });
        priorityBox.setSelectedItem(selected.priority());
        JComboBox<String> statusBox = new JComboBox<>(new String[] { "PENDING", "IN_PROGRESS" });
        statusBox.setSelectedItem(selected.status());

        JPanel form = new JPanel(new GridLayout(0, 1, 6, 6));
        form.add(new JLabel("Task Title:"));
        form.add(titleField);
        form.add(new JLabel("Description:"));
        form.add(descField);
        form.add(new JLabel("Deadline (YYYY-MM-DD or YYYY-MM-DDTHH:MM:SS):"));
        form.add(deadlineField);
        form.add(new JLabel("Priority:"));
        form.add(priorityBox);
        form.add(new JLabel("Status:"));
        form.add(statusBox);

        int res = JOptionPane.showConfirmDialog(this, form, "Edit Task #" + selected.taskId(), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (res != JOptionPane.OK_OPTION) {
            return;
        }

        statusBar.setText("Updating task #" + selected.taskId() + "...");
        UiTheme.runAsync(
            () -> apiService.updateTask(
                selected.taskId(),
                titleField.getText().trim(),
                descField.getText().trim(),
                deadlineField.getText().trim(),
                (String) priorityBox.getSelectedItem(),
                (String) statusBox.getSelectedItem()
            ),
            updated -> {},
            err -> UiTheme.showError(this, "Update Failed", err)
        );
    }

    private void completeSelectedTask() {
        TaskItem selected = getSelectedTask();
        if (selected == null) {
            JOptionPane.showMessageDialog(this, "Select a task first.", "No Selection", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (selected.isCompleted()) {
            JOptionPane.showMessageDialog(this, "This task is already completed!", "Already Completed", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        statusBar.setText("Completing task atomically (Transaction A)...");
        UiTheme.runAsync(
            () -> apiService.completeTask(selected.taskId()),
            res -> JOptionPane.showMessageDialog(
                this,
                "Completed '" + res.task().title() + "'!\n"
                    + "Earned: +" + res.pointsAwarded() + " pts\n"
                    + "New Balance: " + res.newPointBalance() + " pts\n"
                    + "Current Streak: " + res.currentStreak(),
                "Task Completed!",
                JOptionPane.INFORMATION_MESSAGE
            ),
            err -> UiTheme.showError(this, "Completion Failed", err)
        );
    }

    private void deleteSelectedTask() {
        TaskItem selected = getSelectedTask();
        if (selected == null) {
            JOptionPane.showMessageDialog(this, "Select a task first.", "No Selection", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        int confirm = JOptionPane.showConfirmDialog(
            this,
            "Delete task #" + selected.taskId() + " (\"" + selected.title() + "\")?",
            "Confirm Delete",
            JOptionPane.YES_NO_OPTION,
            JOptionPane.WARNING_MESSAGE
        );
        if (confirm != JOptionPane.YES_OPTION) {
            return;
        }

        statusBar.setText("Deleting task #" + selected.taskId() + "...");
        UiTheme.runAsync(
            () -> {
                apiService.deleteTask(selected.taskId());
                return null;
            },
            ignored -> {},
            err -> UiTheme.showError(this, "Delete Failed", err)
        );
    }

    private void doLogout() {
        statusBar.setText("Logging out...");
        UiTheme.runAsync(
            () -> {
                apiService.logout();
                return null;
            },
            ignored -> nav.resetTo(States.LOGIN),
            err -> nav.resetTo(States.LOGIN)
        );
    }

    /**
     * One task row: a clickable header (stripe, title, meta, badges, chevron)
     * plus a collapsible mini-task checklist that drops down underneath.
     */
    private class TaskCard extends JPanel {

        private final TaskItem task;
        private final JPanel header = new JPanel(new BorderLayout(10, 4));
        private final JLabel chevron = new JLabel(">");
        private final JLabel progressLbl = new JLabel("");
        private final JPanel body = new JPanel(new BorderLayout(6, 6));
        private final JPanel miniList = new JPanel();
        private final JTextField miniInput = new JTextField();
        private final JButton miniAddBtn = UiTheme.primaryButton("+ Add");
        private boolean expanded = false;

        TaskCard(TaskItem task) {
            this.task = task;
            setLayout(new BorderLayout());
            setAlignmentX(Component.LEFT_ALIGNMENT);
            setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, UiTheme.BORDER));

            buildHeader();
            buildBody();

            add(header, BorderLayout.NORTH);
            add(body, BorderLayout.CENTER);
            body.setVisible(false);
            refreshHeaderStyle();
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }

        private void buildHeader() {
            header.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 12));
            header.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

            String status = task.displayStatus();
            Color statusColor = switch (status) {
                case "COMPLETED" -> UiTheme.SUCCESS;
                case "OVERDUE" -> UiTheme.DANGER;
                default -> UiTheme.WARNING;
            };
            Color prioColor = switch (task.priority()) {
                case "HIGH" -> Color.decode("#9b2226");
                case "LOW" -> Color.decode("#e76f51");
                default -> Color.decode("#c99700");
            };

            JPanel stripe = new JPanel();
            stripe.setPreferredSize(new Dimension(6, 54));
            stripe.setBackground(statusColor);

            chevron.setFont(new Font(Font.DIALOG, Font.BOLD, 16));
            chevron.setForeground(UiTheme.TEXT_MUTED);
            chevron.setPreferredSize(new Dimension(18, 54));

            JPanel west = new JPanel(new BorderLayout(8, 0));
            west.setOpaque(false);
            west.add(stripe, BorderLayout.WEST);
            west.add(chevron, BorderLayout.EAST);

            JLabel titleLbl = new JLabel();
            JLabel metaLbl = new JLabel();
            titleLbl.setFont(UiTheme.font(Font.BOLD, 19f));
            metaLbl.setFont(UiTheme.font(Font.PLAIN, 14f));
            metaLbl.setForeground(UiTheme.TEXT_MUTED);

            String box = task.isCompleted() ? "[x] " : "[ ] ";
            titleLbl.setText(box + "#" + task.taskId() + "  " + task.title() + "   (+" + task.rewardPoints() + " pts)");
            titleLbl.setForeground(task.isCompleted() ? UiTheme.TEXT_MUTED : UiTheme.TEXT_PRIMARY);

            String dueText = task.deadline() == null ? "-" : task.deadline().format(DUE_FMT);
            String desc = (task.description() == null || task.description().isBlank()) ? "(no description)" : task.description();
            metaLbl.setText("Due: " + dueText + "   |   " + desc);

            JPanel center = new JPanel(new GridLayout(2, 1, 0, 2));
            center.setOpaque(false);
            center.add(titleLbl);
            center.add(metaLbl);

            JPanel badges = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 12));
            badges.setOpaque(false);
            progressLbl.setFont(UiTheme.font(Font.PLAIN, 13f));
            progressLbl.setForeground(UiTheme.TEXT_MUTED);
            JLabel priorityBadge = badge(task.priority(), prioColor);
            JLabel statusBadge = badge(status, statusColor);
            badges.add(progressLbl);
            badges.add(priorityBadge);
            badges.add(statusBadge);

            header.add(west, BorderLayout.WEST);
            header.add(center, BorderLayout.CENTER);
            header.add(badges, BorderLayout.EAST);

            header.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    selectTask(task.taskId());
                    setExpanded(!expanded);
                }
            });
        }

        private JLabel badge(String text, Color bg) {
            JLabel lbl = new JLabel(text);
            lbl.setOpaque(true);
            lbl.setBackground(bg);
            lbl.setForeground(Color.WHITE);
            lbl.setFont(UiTheme.font(Font.BOLD, 13f));
            lbl.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
            return lbl;
        }

        private void buildBody() {
            body.setBackground(UiTheme.BG);
            body.setBorder(BorderFactory.createEmptyBorder(6, 44, 10, 16));

            miniList.setLayout(new BoxLayout(miniList, BoxLayout.Y_AXIS));
            miniList.setOpaque(false);

            JPanel inputRow = new JPanel(new BorderLayout(6, 0));
            inputRow.setOpaque(false);
            miniInput.setFont(UiTheme.font(Font.PLAIN, 15f));
            miniInput.addActionListener(e -> addMiniTask());
            miniAddBtn.addActionListener(e -> addMiniTask());
            inputRow.add(miniInput, BorderLayout.CENTER);
            inputRow.add(miniAddBtn, BorderLayout.EAST);

            boolean locked = task.isCompleted();
            miniInput.setEnabled(!locked);
            miniAddBtn.setEnabled(!locked);
            inputRow.setVisible(!locked);

            body.add(miniList, BorderLayout.CENTER);
            body.add(inputRow, BorderLayout.SOUTH);
        }

        void refreshHeaderStyle() {
            boolean isSelected = selectedTaskId != null && selectedTaskId == task.taskId();
            header.setBackground(isSelected ? UiTheme.ACCENT_SOFT : UiTheme.CARD_BG);
            header.repaint();
        }

        void setExpanded(boolean expand) {
            this.expanded = expand;
            chevron.setText(expand ? "v" : ">");
            body.setVisible(expand);
            if (expand) {
                expandedTaskIds.add(task.taskId());
                loadMiniTasks();
            } else {
                expandedTaskIds.remove(task.taskId());
            }
            tasksContainer.revalidate();
            tasksContainer.repaint();
        }

        private void showMiniHint(String text) {
            miniList.removeAll();
            JLabel hint = new JLabel(text);
            hint.setFont(UiTheme.font(Font.PLAIN, 14f));
            hint.setForeground(UiTheme.TEXT_MUTED);
            hint.setAlignmentX(Component.LEFT_ALIGNMENT);
            hint.setBorder(BorderFactory.createEmptyBorder(4, 2, 4, 2));
            miniList.add(hint);
            relayout();
        }

        private void relayout() {
            miniList.revalidate();
            miniList.repaint();
            tasksContainer.revalidate();
            tasksContainer.repaint();
        }

        void loadMiniTasks() {
            if (miniList.getComponentCount() == 0) {
                showMiniHint("Loading mini-tasks...");
            }
            UiTheme.runAsync(
                () -> apiService.fetchMiniTasks(task.taskId()),
                this::renderMiniTasks,
                err -> showMiniHint("Could not load mini-tasks.")
            );
        }

        private void renderMiniTasks(List<MiniTaskItem> items) {
            if (cards.get(task.taskId()) != this) {
                return; // stale card after a list rebuild
            }
            long done = items.stream().filter(MiniTaskItem::isDone).count();
            progressLbl.setText(items.isEmpty() ? "" : done + "/" + items.size() + " mini");

            boolean locked = task.isCompleted();
            if (items.isEmpty()) {
                showMiniHint(locked ? "No mini-tasks recorded." : "No mini-tasks yet. Add one below!");
                return;
            }

            miniList.removeAll();
            for (MiniTaskItem item : items) {
                miniList.add(createMiniRow(item, locked));
            }
            relayout();
        }

        private JPanel createMiniRow(MiniTaskItem item, boolean locked) {
            JPanel row = new JPanel(new BorderLayout(6, 0)) {
                @Override
                public Dimension getMaximumSize() {
                    return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
                }
            };
            row.setOpaque(false);
            row.setAlignmentX(Component.LEFT_ALIGNMENT);
            row.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));

            JCheckBox cb = new JCheckBox(item.title(), item.isDone());
            cb.setOpaque(false);
            cb.setFont(UiTheme.font(Font.PLAIN, 15f));
            cb.setForeground(item.isDone() ? UiTheme.TEXT_MUTED : UiTheme.TEXT_PRIMARY);
            cb.setEnabled(!locked);
            cb.addActionListener(e -> toggleMiniTask(item, cb.isSelected()));

            JButton delBtn = UiTheme.dangerButton("x");
            delBtn.setMargin(new Insets(2, 8, 2, 8));
            delBtn.setVisible(!locked);
            delBtn.addActionListener(e -> deleteMiniTask(item));

            row.add(cb, BorderLayout.CENTER);
            row.add(delBtn, BorderLayout.EAST);
            return row;
        }

        private void addMiniTask() {
            if (task.isCompleted()) {
                return;
            }
            String text = miniInput.getText().trim();
            if (text.isEmpty()) {
                JOptionPane.showMessageDialog(TaskBoardPanel.this, "Enter a mini-task title first.", "Mini-Task Required", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            selectTask(task.taskId());
            miniInput.setText("");
            statusBar.setText("Adding mini-task to task #" + task.taskId() + "...");
            UiTheme.runAsync(
                () -> apiService.createMiniTask(task.taskId(), text),
                created -> {
                    statusBar.setText("Added mini-task #" + created.miniTaskId() + " to task #" + task.taskId());
                    loadMiniTasks();
                    miniInput.requestFocusInWindow();
                },
                err -> UiTheme.showError(TaskBoardPanel.this, "Add Mini-Task Failed", err)
            );
        }

        private void toggleMiniTask(MiniTaskItem item, boolean isDone) {
            statusBar.setText("Updating mini-task #" + item.miniTaskId() + "...");
            UiTheme.runAsync(
                () -> {
                    apiService.toggleMiniTask(item.miniTaskId(), isDone);
                    return null;
                },
                ignored -> {
                    statusBar.setText("Mini-task #" + item.miniTaskId() + (isDone ? " checked" : " unchecked"));
                    loadMiniTasks();
                },
                err -> {
                    UiTheme.showError(TaskBoardPanel.this, "Update Mini-Task Failed", err);
                    loadMiniTasks();
                }
            );
        }

        private void deleteMiniTask(MiniTaskItem item) {
            statusBar.setText("Deleting mini-task #" + item.miniTaskId() + "...");
            UiTheme.runAsync(
                () -> {
                    apiService.deleteMiniTask(item.miniTaskId());
                    return null;
                },
                ignored -> {
                    statusBar.setText("Deleted mini-task #" + item.miniTaskId());
                    loadMiniTasks();
                },
                err -> {
                    UiTheme.showError(TaskBoardPanel.this, "Delete Mini-Task Failed", err);
                    loadMiniTasks();
                }
            );
        }
    }
}
