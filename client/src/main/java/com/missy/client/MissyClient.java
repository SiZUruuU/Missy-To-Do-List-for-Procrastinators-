package com.missy.client;

import com.missy.client.event.EventBus;
import com.missy.client.net.ApiClient;
import com.missy.client.service.MissyApiService;
import com.missy.client.ui.AdminPanel;
import com.missy.client.ui.GachaPanel;
import com.missy.client.ui.LockInPanel;
import com.missy.client.ui.LoginPanel;
import com.missy.client.ui.NavigationController;
import com.missy.client.ui.ProjectsPanel;
import com.missy.client.ui.ScreenManager;
import com.missy.client.ui.States;
import com.missy.client.ui.TaskBoardPanel;

import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.CardLayout;
import java.awt.Dimension;


public class MissyClient {

    public static void main(String[] args) {
        String baseUrl = System.getProperty("missy.api.url");
        if (baseUrl == null || baseUrl.isBlank()) {
            baseUrl = System.getenv("MISSY_API_URL");
        }
        if (baseUrl == null || baseUrl.isBlank()) {
            baseUrl = "https://missy-to-do-list-for-procrastinators.onrender.com";
        }
        final String apiUrl = baseUrl;
        final boolean fresh = java.util.Arrays.asList(args).contains("--fresh");

        SwingUtilities.invokeLater(() -> {
            // One shared thread-safe EventBus for the entire Swing client
            EventBus eventBus = new EventBus();
            ApiClient apiClient = new ApiClient(apiUrl);
            MissyApiService apiService = new MissyApiService(apiClient, eventBus);

            CardLayout cardLayout = new CardLayout();
            JPanel container = new JPanel(cardLayout);
            container.setPreferredSize(new Dimension(980, 680));

            ScreenManager screenManager = new ScreenManager(States.LOGIN);
            NavigationController nav = new NavigationController(screenManager, cardLayout, container, eventBus);

            LoginPanel loginPanel = new LoginPanel(apiService, nav);
            TaskBoardPanel taskBoardPanel = new TaskBoardPanel(apiService, eventBus, nav);
            ProjectsPanel projectsPanel = new ProjectsPanel(apiService, eventBus, nav);
            GachaPanel gachaPanel = new GachaPanel(apiService, eventBus, nav);
            LockInPanel lockInPanel = new LockInPanel(nav);
            AdminPanel adminPanel = new AdminPanel(apiService, eventBus, nav);

            container.add(loginPanel, States.LOGIN.name());
            container.add(taskBoardPanel, States.MAIN.name());
            container.add(projectsPanel, States.PROJECTS.name());
            container.add(gachaPanel, States.GACHA.name());
            container.add(lockInPanel, States.LOCKIN.name());
            container.add(adminPanel, States.ADMIN.name());

            cardLayout.show(container, States.LOGIN.name());

            JFrame frame = new JFrame("MISSY TO-DO — Stage 2 (Client-Server)");
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.add(container);
            frame.pack();
            frame.setLocationRelativeTo(null);
            frame.setVisible(true);

            if (!fresh) {
                loginPanel.attemptAutoLogin();
            }
        });
    }
}
